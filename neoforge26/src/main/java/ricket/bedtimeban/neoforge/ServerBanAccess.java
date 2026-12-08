package ricket.bedtimeban.neoforge;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserBanList;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.sounds.SoundSource;
import ricket.bedtimeban.common.service.BedtimeServerAccess;
import ricket.bedtimeban.common.service.SoundPlaybackResult;

public final class ServerBanAccess implements BedtimeServerAccess {
  private final MinecraftServer server;

  public ServerBanAccess(MinecraftServer server) {
    this.server = server;
  }

  static boolean hasOwnerPermission(CommandSourceStack source) {
    return source.permissions().hasPermission(Permissions.COMMANDS_OWNER);
  }

  @Override
  public boolean ban(
      UUID playerUuid, Instant start, Instant end, String reason, String disconnectMessage) {
    NameAndId profile = getGameProfile(playerUuid);
    PlayerList playerList = server.getPlayerList();
    UserBanList bans = playerList.getBans();
    if (bans.isBanned(profile)) {
      return false;
    }

    UserBanListEntry entry =
        new UserBanListEntry(profile, Date.from(start), "BedtimeBan", Date.from(end), reason);
    bans.add(entry);

    ServerPlayer player = playerList.getPlayer(playerUuid);
    if (player != null) {
      player.connection.disconnect(Component.literal(disconnectMessage));
    }
    return true;
  }

  @Override
  public void unban(UUID playerUuid) {
    NameAndId profile = getGameProfile(playerUuid);
    UserBanList bans = server.getPlayerList().getBans();
    if (bans.isBanned(profile)) {
      bans.remove(profile);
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
  public SoundPlaybackResult playSound(
      UUID playerUuid, String soundName, float volume, float pitch) {
    ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
    if (player == null) {
      return SoundPlaybackResult.PLAYER_UNAVAILABLE;
    }

    Identifier soundId = Identifier.tryParse(soundName);
    if (soundId == null) {
      return SoundPlaybackResult.UNKNOWN_SOUND;
    }
    var sound = BuiltInRegistries.SOUND_EVENT.get(soundId);
    if (sound.isEmpty()) {
      return SoundPlaybackResult.UNKNOWN_SOUND;
    }

    player.connection.send(
        new ClientboundSoundPacket(
            sound.get(),
            SoundSource.MASTER,
            player.getX(),
            player.getY(),
            player.getZ(),
            volume,
            pitch,
            player.getRandom().nextLong()));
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

    return server.services().nameToIdCache().get(usernameOrUuid).map(NameAndId::id);
  }

  @Override
  public Optional<UUID> resolveOnlinePlayerUuid(String username) {
    ServerPlayer onlinePlayer = server.getPlayerList().getPlayerByName(username);
    return onlinePlayer == null ? Optional.empty() : Optional.of(onlinePlayer.getUUID());
  }

  @Override
  public Optional<String> getPlayerLocale(UUID playerUuid) {
    ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
    return player == null ? Optional.empty() : Optional.of(player.clientInformation().language());
  }

  @Override
  public Optional<String> getPlayerName(UUID playerUuid) {
    ServerPlayer player = server.getPlayerList().getPlayer(playerUuid);
    if (player != null) {
      return Optional.of(player.nameAndId().name());
    }
    return server.services().nameToIdCache().get(playerUuid).map(NameAndId::name);
  }

  @Override
  public List<String> getOnlinePlayerNames() {
    return server.getPlayerList().getPlayers().stream()
        .map(player -> player.nameAndId().name())
        .toList();
  }

  @Override
  public List<String> getWhitelistedPlayerNames() {
    return List.of(server.getPlayerList().getWhiteListNames());
  }

  private NameAndId getGameProfile(UUID playerUuid) {
    return server
        .services()
        .nameToIdCache()
        .get(playerUuid)
        .orElseThrow(
            () -> new IllegalStateException("Could not find GameProfile for player " + playerUuid));
  }
}
