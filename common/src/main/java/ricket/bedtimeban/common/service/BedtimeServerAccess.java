package ricket.bedtimeban.common.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BedtimeServerAccess {
  boolean ban(
      UUID playerUuid,
      String playerName,
      Instant start,
      Instant end,
      String reason,
      String disconnectMessage);

  /** Returns the earliest remaining bedtime expiry, or Instant.MAX if there are none. */
  Instant removeExpiredBedtimeBans(Instant now);

  boolean isPlayerOnline(UUID playerUuid);

  void sendSystemMessage(UUID playerUuid, String message);

  /**
   * Plays a registered vanilla sound for one player without requiring a client-side mod. Invalid or
   * unavailable sound names are reported through the return value rather than thrown.
   */
  SoundPlaybackResult playSound(UUID playerUuid, String soundName, float volume, float pitch);

  String uuidToDisplayName(UUID playerUuid);

  Optional<UUID> resolvePlayerUuid(String usernameOrUuid);

  Optional<UUID> resolveOnlinePlayerUuid(String username);

  Optional<String> getPlayerLocale(UUID playerUuid);

  Optional<String> getPlayerName(UUID playerUuid);

  List<String> getOnlinePlayerNames();

  List<String> getWhitelistedPlayerNames();
}
