package ricket.bedtimeban.common.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BedtimeServerAccess {
    boolean ban(UUID playerUuid, Instant start, Instant end, String reason, String disconnectMessage);

    void unban(UUID playerUuid);

    boolean isPlayerOnline(UUID playerUuid);

    void sendSystemMessage(UUID playerUuid, String message);

    /**
     * Plays a registered vanilla sound for one player without requiring a client-side mod.
     * Invalid or unavailable sound names are reported through the return value rather than thrown.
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
