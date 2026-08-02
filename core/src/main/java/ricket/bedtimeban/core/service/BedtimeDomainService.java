package ricket.bedtimeban.core.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import ricket.bedtimeban.core.model.BanDurationPolicy;
import ricket.bedtimeban.core.model.BanWarningThreshold;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.time.BedtimeFormatting;
import ricket.bedtimeban.core.time.BedtimeScheduleCalculator;
import ricket.bedtimeban.core.time.BedtimeTimeParser;

public final class BedtimeDomainService {
  private final Clock clock;
  private final BedtimeScheduleCalculator scheduleCalculator;

  public BedtimeDomainService(Clock clock) {
    this.clock = clock;
    this.scheduleCalculator = new BedtimeScheduleCalculator(clock);
  }

  public Optional<ZoneId> parseZoneId(String zoneId) {
    try {
      return Optional.of(ZoneId.of(zoneId));
    } catch (Exception ignored) {
      return Optional.empty();
    }
  }

  public Optional<LocalTime> parseBedtime(String bedtime) {
    return BedtimeTimeParser.parse(bedtime);
  }

  public ScheduledBanRecord scheduleBan(UUID playerUuid, ZoneId zoneId, LocalTime bedtime) {
    return scheduleBan(playerUuid, zoneId, bedtime, BanDurationPolicy.DEFAULT_HOURS);
  }

  public ScheduledBanRecord scheduleBan(
      UUID playerUuid, ZoneId zoneId, LocalTime bedtime, int durationHours) {
    ZonedDateTime scheduled = scheduleCalculator.calculate(bedtime, zoneId);
    return scheduleBan(playerUuid, scheduled, durationHours);
  }

  public ScheduleBedtimeResult scheduleOrUpdateBan(
      UUID playerUuid, ZoneId zoneId, LocalTime bedtime, ScheduledBanRecord existing) {
    return scheduleOrUpdateBan(
        playerUuid, zoneId, bedtime, BanDurationPolicy.DEFAULT_HOURS, existing);
  }

  public ScheduleBedtimeResult scheduleOrUpdateBan(
      UUID playerUuid,
      ZoneId zoneId,
      LocalTime bedtime,
      int durationHours,
      ScheduledBanRecord existing) {
    return scheduleOrUpdateBan(playerUuid, zoneId, bedtime, durationHours, existing, false);
  }

  public ScheduleBedtimeResult scheduleOrAdminUpdateBan(
      UUID playerUuid, ZoneId zoneId, LocalTime bedtime, ScheduledBanRecord existing) {
    return scheduleOrAdminUpdateBan(
        playerUuid, zoneId, bedtime, BanDurationPolicy.DEFAULT_HOURS, existing);
  }

  public ScheduleBedtimeResult scheduleOrAdminUpdateBan(
      UUID playerUuid,
      ZoneId zoneId,
      LocalTime bedtime,
      int durationHours,
      ScheduledBanRecord existing) {
    return scheduleOrUpdateBan(playerUuid, zoneId, bedtime, durationHours, existing, true);
  }

  private ScheduleBedtimeResult scheduleOrUpdateBan(
      UUID playerUuid,
      ZoneId zoneId,
      LocalTime bedtime,
      int durationHours,
      ScheduledBanRecord existing,
      boolean adminOverride) {
    BanDurationPolicy.requireValid(durationHours);
    ZonedDateTime scheduled = scheduleCalculator.calculate(bedtime, zoneId);
    Instant scheduledInstant = scheduled.toInstant();
    if (existing == null) {
      return new ScheduleBedtimeResult(
          ScheduleBedtimeStatus.CREATED,
          scheduleBan(playerUuid, scheduled, durationHours),
          scheduled);
    }

    if (existing.start() == null) {
      return new ScheduleBedtimeResult(ScheduleBedtimeStatus.REJECTED_ACTIVE, existing, null);
    }

    int comparison = scheduledInstant.compareTo(existing.start());
    if (comparison == 0) {
      return new ScheduleBedtimeResult(ScheduleBedtimeStatus.UNCHANGED, existing, scheduled);
    }

    if (!scheduledInstant.isAfter(Instant.now(clock))) {
      return new ScheduleBedtimeResult(ScheduleBedtimeStatus.REJECTED_PAST, existing, null);
    }

    if (comparison > 0 && !adminOverride) {
      return new ScheduleBedtimeResult(
          ScheduleBedtimeStatus.REJECTED_LATER_FOR_PLAYER, existing, null);
    }

    return new ScheduleBedtimeResult(
        adminOverride
            ? ScheduleBedtimeStatus.UPDATED_BY_ADMIN
            : ScheduleBedtimeStatus.UPDATED_EARLIER,
        scheduleBan(playerUuid, scheduled, durationHours),
        scheduled);
  }

  public Optional<PendingWarning> nextWarningThreshold(ScheduledBanRecord record, Instant now) {
    if (record == null || record.start() == null) {
      return Optional.empty();
    }
    BanWarningThreshold[] thresholds = BanWarningThreshold.values();
    if (record.warningsSent() < 0 || record.warningsSent() >= thresholds.length) {
      return Optional.empty();
    }

    Duration remaining = Duration.between(now, record.start());
    int selectedIndex = -1;
    for (int index = record.warningsSent(); index < thresholds.length; index++) {
      if (remaining.compareTo(thresholds[index].toDuration()) <= 0) {
        selectedIndex = index;
      }
    }

    if (selectedIndex < 0) {
      return Optional.empty();
    }

    return Optional.of(new PendingWarning(thresholds[selectedIndex], selectedIndex + 1));
  }

  public String formatReminder(Instant start, ZoneId zoneId, java.util.Locale locale) {
    return BedtimeFormatting.formatReminder(start, zoneId, locale);
  }

  public String formatConfirmationTime(ZonedDateTime bedtime, java.util.Locale locale) {
    return BedtimeFormatting.formatConfirmationTime(bedtime, locale);
  }

  public BedtimeRelativeDay confirmationRelativeDay(ZonedDateTime bedtime) {
    LocalDate today = Instant.now(clock).atZone(bedtime.getZone()).toLocalDate();
    return bedtime.toLocalDate().isEqual(today)
        ? BedtimeRelativeDay.TODAY
        : BedtimeRelativeDay.TOMORROW;
  }

  public ZonedDateTime calculateScheduledDateTime(ZoneId zoneId, LocalTime bedtime) {
    return scheduleCalculator.calculate(bedtime, zoneId);
  }

  private ScheduledBanRecord scheduleBan(
      UUID playerUuid, ZonedDateTime scheduled, int durationHours) {
    BanDurationPolicy.requireValid(durationHours);
    Instant start = scheduled.toInstant();
    Instant end = start.plus(durationHours, ChronoUnit.HOURS);
    Duration initialLeadTime = Duration.between(Instant.now(clock), start);
    int skippedWarnings = skippedWarningCount(initialLeadTime);
    return new ScheduledBanRecord(playerUuid, start, end, "Bedtime", skippedWarnings);
  }

  private int skippedWarningCount(Duration leadTime) {
    BanWarningThreshold[] thresholds = BanWarningThreshold.values();
    int skipped = 0;
    for (BanWarningThreshold threshold : thresholds) {
      if (leadTime.compareTo(threshold.toDuration()) < 0) {
        skipped++;
      }
    }
    return skipped;
  }

  public record PendingWarning(BanWarningThreshold threshold, int warningsSentAfterProcessing) {}

  public record ScheduleBedtimeResult(
      ScheduleBedtimeStatus status, ScheduledBanRecord record, ZonedDateTime scheduled) {}

  public enum ScheduleBedtimeStatus {
    CREATED,
    UPDATED_EARLIER,
    UPDATED_BY_ADMIN,
    UNCHANGED,
    REJECTED_LATER_FOR_PLAYER,
    REJECTED_PAST,
    REJECTED_ACTIVE
  }

  public enum BedtimeRelativeDay {
    TODAY,
    TOMORROW
  }
}
