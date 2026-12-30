package ricket.bedtimeban.mixin;

import java.net.SocketAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ricket.bedtimeban.minecraft.BedtimeBans;

@Mixin(PlayerList.class)
abstract class PlayerListMixin {
  // A paused server still processes logins, and an entry can expire during the tick itself.
  // If get() just purged it, repeat vanilla's checks (including whitelist, IP bans and capacity).
  @Inject(
      method = "canPlayerLogin",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/server/players/UserBanListEntry;getReasonMessage()Lnet/minecraft/network/chat/Component;"),
      cancellable = true)
  private void bedtimeban$checkExpiredBan(
      SocketAddress address, NameAndId profile, CallbackInfoReturnable<Component> callback) {
    PlayerList players = (PlayerList) (Object) this;
    if (!players.getBans().isBanned(profile)) {
      BedtimeBans.save(players.getBans());
      callback.setReturnValue(players.canPlayerLogin(address, profile));
    }
  }
}
