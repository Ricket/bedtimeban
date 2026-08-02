package ricket.bedtimeban.neoforge;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserBanList;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.server.players.UserWhiteList;
import ricket.bedtimeban.common.service.BedtimeServerAccess;
import ricket.bedtimeban.common.service.SoundPlaybackResult;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class ServerBanAccess implements BedtimeServerAccess {
    private final MinecraftServer server;

    public ServerBanAccess(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public boolean ban(UUID playerUuid, Instant start, Instant end, String reason, String disconnectMessage) {
        GameProfile gameProfile = getGameProfile(playerUuid);
        PlayerList playerList = server.getPlayerList();
        UserBanList bans = playerList.getBans();
        if (bans.isBanned(gameProfile)) {
            return false;
        }

        UserBanListEntry entry = new UserBanListEntry(gameProfile, Date.from(start), "BedtimeBan", Date.from(end), reason);
        bans.add(entry);

        ServerPlayer player = playerList.getPlayer(playerUuid);
        if (player != null) {
            player.connection.disconnect(Component.literal(disconnectMessage));
        }
        return true;
    }

    @Override
    public void unban(UUID playerUuid) {
        GameProfile gameProfile = getGameProfile(playerUuid);
        UserBanList bans = server.getPlayerList().getBans();
        if (bans.isBanned(gameProfile)) {
            bans.remove(gameProfile);
        }
    }

    @Override
    public boolean isPlayerOnline(UUID playerUuid) {
        return server.getPlayerList().getPlayer(playerUuid) != null;
    }

    @Override
    public void sendSystemMessage(UUID playerUuid, String message) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
        if (player != null) {
            player.sendSystemMessage(Component.literal(message));
        }
    }

    @Override
    public SoundPlaybackResult playSound(UUID playerUuid, String soundName, float volume, float pitch) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
        if (player == null) {
            return SoundPlaybackResult.PLAYER_UNAVAILABLE;
        }

        ResourceLocation soundId = ResourceLocation.tryParse(soundName);
        if (soundId == null) {
            return SoundPlaybackResult.UNKNOWN_SOUND;
        }
        Optional<SoundEvent> sound = BuiltInRegistries.SOUND_EVENT.getOptional(soundId);
        if (sound.isEmpty()) {
            return SoundPlaybackResult.UNKNOWN_SOUND;
        }

        player.playNotifySound(sound.get(), SoundSource.MASTER, volume, pitch);
        return SoundPlaybackResult.PLAYED;
    }

    @Override
    public String uuidToDisplayName(UUID playerUuid) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
        return player == null ? playerUuid.toString() : player.getName().getString();
    }

    @Override
    public Optional<UUID> resolvePlayerUuid(String usernameOrUuid) {
        try {
            return Optional.of(UUID.fromString(usernameOrUuid));
        } catch (IllegalArgumentException ignored) {
        }

        ServerPlayer onlinePlayer = server.getPlayerList().getPlayerByName(usernameOrUuid);
        if (onlinePlayer != null) {
            return Optional.of(onlinePlayer.getUUID());
        }

        return Objects.requireNonNull(server.getProfileCache()).get(usernameOrUuid).map(GameProfile::getId);
    }

    @Override
    public Optional<UUID> resolveOnlinePlayerUuid(String username) {
        ServerPlayer onlinePlayer = server.getPlayerList().getPlayerByName(username);
        return onlinePlayer == null ? Optional.empty() : Optional.of(onlinePlayer.getUUID());
    }

    @Override
    public Optional<String> getPlayerLocale(UUID playerUuid) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
        return player == null ? Optional.empty() : Optional.of(player.getLanguage());
    }

    @Override
    public Optional<String> getPlayerName(UUID playerUuid) {
        ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
        if (player != null) {
            return Optional.of(player.getGameProfile().getName());
        }
        return Objects.requireNonNull(server.getProfileCache()).get(playerUuid).map(GameProfile::getName);
    }

    @Override
    public List<String> getOnlinePlayerNames() {
        return server.getPlayerList().getPlayers().stream()
            .map(player -> player.getGameProfile().getName())
            .toList();
    }

    @Override
    public List<String> getWhitelistedPlayerNames() {
        UserWhiteList whitelist = server.getPlayerList().getWhiteList();
        return List.of(whitelist.getUserList());
    }

    private GameProfile getGameProfile(UUID playerUuid) {
        return Objects.requireNonNull(server.getProfileCache()).get(playerUuid)
            .orElseThrow(() -> new IllegalStateException("Could not find GameProfile for player " + playerUuid));
    }
}
