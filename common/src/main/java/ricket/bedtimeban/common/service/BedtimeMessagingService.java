package ricket.bedtimeban.common.service;

import java.io.IOException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import ricket.bedtimeban.common.localization.BedtimeTranslator;
import ricket.bedtimeban.common.localization.LocalizedMessage;
import ricket.bedtimeban.core.model.BanWarningThreshold;
import ricket.bedtimeban.core.model.PlayerLocaleRecord;
import ricket.bedtimeban.core.model.PlayerTimezoneRecord;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.service.BedtimeDomainService;

public final class BedtimeMessagingService {
  private final BedtimeRepository repository;
  private final BedtimeDomainService domainService;
  private final BedtimeTranslator translator;

  public BedtimeMessagingService(
      BedtimeRepository repository,
      BedtimeDomainService domainService,
      BedtimeTranslator translator) {
    this.repository = repository;
    this.domainService = domainService;
    this.translator = translator;
  }

  public void rememberPlayerMetadata(UUID playerUuid, String localeCode, String playerName)
      throws IOException {
    PlayerLocaleRecord existing = repository.getLocale(playerUuid);
    String normalizedLocale =
        localeCode == null || localeCode.isBlank()
            ? existing == null ? BedtimeTranslator.DEFAULT_LOCALE : existing.locale()
            : translator.normalizeLocale(localeCode);
    String normalizedName =
        playerName == null || playerName.isBlank()
            ? existing == null ? null : existing.lastKnownName()
            : playerName;

    if (existing != null
        && java.util.Objects.equals(existing.locale(), normalizedLocale)
        && java.util.Objects.equals(existing.lastKnownName(), normalizedName)) {
      return;
    }
    repository.putLocale(new PlayerLocaleRecord(playerUuid, normalizedLocale, normalizedName));
  }

  public String resolveLocale(UUID playerUuid, String currentLocale) {
    if (currentLocale != null && !currentLocale.isBlank()) {
      return translator.normalizeLocale(currentLocale);
    }

    PlayerLocaleRecord existing = repository.getLocale(playerUuid);
    if (existing != null && existing.locale() != null && !existing.locale().isBlank()) {
      return translator.normalizeLocale(existing.locale());
    }

    return BedtimeTranslator.DEFAULT_LOCALE;
  }

  public String render(String localeCode, String key, Object... args) {
    return translator.render(localeCode, key, args);
  }

  public String render(String localeCode, LocalizedMessage message) {
    return translator.render(localeCode, message);
  }

  public Optional<String> makeReminderMessage(UUID playerUuid, String currentLocale) {
    ScheduledBanRecord record = repository.getScheduledBan(playerUuid);
    PlayerTimezoneRecord timezone = repository.getTimezone(playerUuid);
    if (record == null || record.start() == null || timezone == null) {
      return Optional.empty();
    }

    String localeCode = resolveLocale(playerUuid, currentLocale);
    String reminderTime =
        domainService.formatReminder(
            record.start(), timezone.zoneId(), translator.toJavaLocale(localeCode));
    return Optional.of(render(localeCode, "bedtimeban.command.root.reminder", reminderTime));
  }

  public String warningMessage(
      UUID playerUuid, String currentLocale, BanWarningThreshold threshold) {
    String localeCode = resolveLocale(playerUuid, currentLocale);
    return render(localeCode, warningKey(threshold));
  }

  public String disconnectMessage(UUID playerUuid, String currentLocale) {
    return render(resolveLocale(playerUuid, currentLocale), "bedtimeban.disconnect.good_night");
  }

  public String banReason(UUID playerUuid, String currentLocale) {
    return render(resolveLocale(playerUuid, currentLocale), "bedtimeban.ban.reason");
  }

  public String formatTimezoneDisplay(ZoneId zoneId, String localeCode) {
    Locale locale = translator.toJavaLocale(localeCode);
    return zoneId.getDisplayName(TextStyle.FULL, locale) + " (" + zoneId.getId() + ")";
  }

  public String renderSetSuccess(ZonedDateTime bedtime, int durationHours, String localeCode) {
    return renderSetMessage(bedtime, durationHours, localeCode, "bedtimeban.command.set.success");
  }

  public String renderSetSameTime(ZonedDateTime bedtime, int durationHours, String localeCode) {
    return renderSetMessage(bedtime, durationHours, localeCode, "bedtimeban.command.set.same_time");
  }

  public String renderAdminSetSuccess(
      String targetName, ZonedDateTime bedtime, int durationHours, String localeCode) {
    return renderTargetedSetMessage(
        targetName, bedtime, durationHours, localeCode, "bedtimeban.command.admin.set.success");
  }

  public String renderAdminSetSameTime(
      String targetName, ZonedDateTime bedtime, int durationHours, String localeCode) {
    return renderTargetedSetMessage(
        targetName, bedtime, durationHours, localeCode, "bedtimeban.command.admin.set.same_time");
  }

  public BedtimeTranslator translator() {
    return translator;
  }

  private String warningKey(BanWarningThreshold threshold) {
    return switch (threshold) {
      case FIFTEEN_MINUTES -> "bedtimeban.warning.fifteen_minutes";
      case FIVE_MINUTES -> "bedtimeban.warning.five_minutes";
      case ONE_MINUTE -> "bedtimeban.warning.one_minute";
    };
  }

  private String renderSetMessage(
      ZonedDateTime bedtime, int durationHours, String localeCode, String baseKey) {
    Locale locale = translator.toJavaLocale(localeCode);
    String formattedTime = domainService.formatConfirmationTime(bedtime, locale);
    String key =
        switch (domainService.confirmationRelativeDay(bedtime)) {
          case TODAY -> baseKey + ".today";
          case TOMORROW -> baseKey + ".tomorrow";
        };
    return render(localeCode, key, formattedTime, durationHours);
  }

  private String renderTargetedSetMessage(
      String targetName,
      ZonedDateTime bedtime,
      int durationHours,
      String localeCode,
      String baseKey) {
    Locale locale = translator.toJavaLocale(localeCode);
    String formattedTime = domainService.formatConfirmationTime(bedtime, locale);
    String key =
        switch (domainService.confirmationRelativeDay(bedtime)) {
          case TODAY -> baseKey + ".today";
          case TOMORROW -> baseKey + ".tomorrow";
        };
    return render(localeCode, key, targetName, formattedTime, durationHours);
  }
}
