package ricket.bedtimeban.mixin;

import com.mojang.authlib.GameProfile;
import java.net.SocketAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ricket.bedtimeban.minecraft.BedtimeBans;

@Mixin(PlayerList.class)
abstract class PlayerListMixin {
  // Forge 1.20.1 uses SRG names in production. NeoForge 1.21.1 uses Mojang names.
  @Inject(
      method = {"canPlayerLogin", "m_6418_"},
      at = {
        @At(
            value = "INVOKE",
            target =
                "Lnet/minecraft/server/players/UserBanListEntry;getReason()Ljava/lang/String;"),
        @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/players/UserBanListEntry;m_10962_()Ljava/lang/String;")
      },
      remap = false,
      cancellable = true)
  private void bedtimeban$checkExpiredBan(
      SocketAddress address, GameProfile profile, CallbackInfoReturnable<Component> callback) {
    // get() just purged the ban. Repeat vanilla's checks so the other login rules still apply.
    PlayerList players = (PlayerList) (Object) this;
    if (!players.getBans().isBanned(profile)) {
      BedtimeBans.save(players.getBans());
      callback.setReturnValue(players.canPlayerLogin(address, profile));
    }
  }
}
