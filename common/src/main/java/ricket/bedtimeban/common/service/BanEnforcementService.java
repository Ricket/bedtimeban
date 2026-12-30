package ricket.bedtimeban.common.service;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import ricket.bedtimeban.common.config.WarningSoundConfig;
import ricket.bedtimeban.common.config.WarningSoundSettings;
import ricket.bedtimeban.core.model.BanWarningThreshold;
import ricket.bedtimeban.core.model.PlayerLocaleRecord;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.service.BedtimeDomainService;

public final class BanEnforcementService {
  private static final Duration CHECK_INTERVAL = Duration.ofMinutes(1);

  private final BedtimeRepository repository;
  private final BedtimeDomainService domainService;
  private final BedtimeMessagingService messagingService;
  private final WarningSoundConfig warningSoundConfig;
  private final Clock clock;
  private Instant lastRun;
  private Instant nextExpiry = Instant.MAX;

  public BanEnforcementService(
      BedtimeRepository repository,
      BedtimeDomainService domainService,
      BedtimeMessagingService messagingService,
      WarningSoundConfig warningSoundConfig,
      Clock clock) {
    this.repository = repository;
    this.domainService = domainService;
    this.messagingService = messagingService;
    this.warningSoundConfig = warningSoundConfig;
    this.clock = clock;
  }

  public void start(BedtimeServerAccess serverAccess) {
    lastRun = null;
    nextExpiry = serverAccess.removeExpiredBedtimeBans(clock.instant());
  }

  public void tick(BedtimeServerAccess serverAccess, BedtimeBanLogger logger) {
    Instant now = Instant.now(clock);
    if (lastRun != null && now.isBefore(lastRun.plus(CHECK_INTERVAL))) {
      return;
    }
    lastRun = now;

    if (!now.isBefore(nextExpiry)) {
      nextExpiry = serverAccess.removeExpiredBedtimeBans(now);
    }

    for (Map.Entry<UUID, ScheduledBanRecord> entry : repository.getScheduledBans().entrySet()) {
      UUID playerUuid = entry.getKey();
      String playerName = serverAccess.uuidToDisplayName(playerUuid);
      try {
        processEntry(serverAccess, logger, now, entry.getValue());
      } catch (Exception e) {
        logger.error(
            "Error processing scheduled ban data for " + playerName + ": " + e.getMessage());
      }
    }
  }

  private void processEntry(
      BedtimeServerAccess serverAccess,
      BedtimeBanLogger logger,
      Instant now,
      ScheduledBanRecord record)
      throws IOException {
    if (record.end() != null && !now.isBefore(record.end())) {
      // The live ban may have been pardoned, replaced, or never applied.
      repository.removeScheduledBan(record.playerUuid());
      return;
    }

    if (record.start() != null && now.isAfter(record.start())) {
      String currentLocale = serverAccess.getPlayerLocale(record.playerUuid()).orElse(null);
      String playerName =
          serverAccess
              .getPlayerName(record.playerUuid())
              .or(
                  () ->
                      Optional.ofNullable(repository.getLocale(record.playerUuid()))
                          .map(PlayerLocaleRecord::lastKnownName))
              .orElseThrow(
                  () -> new IllegalStateException("No known name for " + record.playerUuid()));
      if (serverAccess.ban(
          record.playerUuid(),
          playerName,
          record.start(),
          record.end(),
          messagingService.banReason(record.playerUuid(), currentLocale),
          messagingService.disconnectMessage(record.playerUuid(), currentLocale))) {
        if (record.end().isBefore(nextExpiry)) {
          nextExpiry = record.end();
        }
        repository.putScheduledBan(record.withStart(null));
      }
      return;
    }

    Optional<BedtimeDomainService.PendingWarning> nextWarning =
        domainService.nextWarningThreshold(record, now);
    if (record.start() == null || nextWarning.isEmpty()) {
      return;
    }

    BedtimeDomainService.PendingWarning pendingWarning = nextWarning.get();
    BanWarningThreshold warning = pendingWarning.threshold();
    Instant warningInstant = record.start().minus(warning.toDuration());
    if (now.isAfter(warningInstant)) {
      if (serverAccess.isPlayerOnline(record.playerUuid())) {
        String currentLocale = serverAccess.getPlayerLocale(record.playerUuid()).orElse(null);
        serverAccess.sendSystemMessage(
            record.playerUuid(),
            messagingService.warningMessage(record.playerUuid(), currentLocale, warning));
        playWarningSound(serverAccess, logger, record.playerUuid(), warning);
      }
      repository.putScheduledBan(
          record.withWarningsSent(pendingWarning.warningsSentAfterProcessing()));
    }
  }

  private void playWarningSound(
      BedtimeServerAccess serverAccess,
      BedtimeBanLogger logger,
      UUID playerUuid,
      BanWarningThreshold warning) {
    try {
      WarningSoundSettings settings = warningSoundConfig.settingsFor(warning);
      if (!settings.enabled()) {
        return;
      }

      SoundPlaybackResult result =
          serverAccess.playSound(
              playerUuid, settings.soundName(), settings.volume(), settings.pitch());
      if (result == SoundPlaybackResult.UNKNOWN_SOUND) {
        logger.warn(
            "Configured warning sound '"
                + settings.soundName()
                + "' for "
                + warning.toUserString()
                + " is not registered; skipping sound.");
      }
    } catch (Exception e) {
      logger.error(
          "Error playing warning sound for " + warning.toUserString() + ": " + e.getMessage());
    }
  }
}
