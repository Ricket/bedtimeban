package ricket.bedtimeban.core.model;

import java.util.UUID;

public record PlayerBanDurationRecord(UUID playerUuid, int hours) {
  public PlayerBanDurationRecord {
    if (playerUuid == null) {
      throw new IllegalArgumentException("Player UUID is required");
    }
    BanDurationPolicy.requireValid(hours);
  }
}
