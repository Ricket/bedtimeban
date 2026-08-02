package ricket.bedtimeban.common.service;

import java.io.IOException;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import ricket.bedtimeban.core.model.PlayerBanDurationRecord;
import ricket.bedtimeban.core.model.ScheduledBanRecord;

public final class BanDurationService {
  private final BedtimeRepository repository;

  public BanDurationService(BedtimeRepository repository) {
    this.repository = repository;
  }

  public int getHours(UUID playerUuid) {
    return repository.getBanDurationHours(playerUuid);
  }

  public void setHours(UUID playerUuid, int hours) throws IOException {
    PlayerBanDurationRecord durationRecord = new PlayerBanDurationRecord(playerUuid, hours);
    PlayerBanDurationRecord existingDuration = repository.getBanDuration(playerUuid);
    ScheduledBanRecord existingBan = repository.getScheduledBan(playerUuid);
    Optional<ScheduledBanRecord> updatedBan = Optional.empty();

    if (existingBan != null && existingBan.start() != null) {
      ScheduledBanRecord recalculated =
          existingBan.withEnd(existingBan.start().plus(hours, ChronoUnit.HOURS));
      if (!recalculated.equals(existingBan)) {
        updatedBan = Optional.of(recalculated);
      }
    }

    if (durationRecord.equals(existingDuration) && updatedBan.isEmpty()) {
      return;
    }
    repository.putBanDuration(durationRecord, updatedBan);
  }
}
