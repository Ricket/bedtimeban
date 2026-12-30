package ricket.bedtimeban.minecraft;

import java.time.Instant;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import ricket.bedtimeban.common.service.BedtimeServerAccess;
import ricket.bedtimeban.core.model.ScheduledBanRecord;

public abstract class MinecraftBanAccess implements BedtimeServerAccess {
  protected final MinecraftServer server;

  protected MinecraftBanAccess(MinecraftServer server) {
    this.server = server;
  }

  @Override
  public boolean ban(
      UUID playerUuid,
      String name,
      Instant start,
      Instant end,
      String reason,
      String disconnectMessage) {
    PlayerList players = server.getPlayerList();
    if (!BedtimeBans.addIfAbsent(players.getBans(), playerUuid, name, start, end, reason)) {
      return false;
    }
    ServerPlayer player = players.getPlayer(playerUuid);
    if (player != null) {
      player.connection.disconnect(Component.literal(disconnectMessage));
    }
    return true;
  }

  @Override
  public Instant removeExpiredBedtimeBans(Instant now) {
    return BedtimeBans.removeExpired(server.getPlayerList().getBans(), now);
  }

  public void cancelBedtimeBan(ScheduledBanRecord schedule, String name) {
    BedtimeBans.cancel(server.getPlayerList().getBans(), schedule, name);
  }
}
