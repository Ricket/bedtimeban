package ricket.bedtimeban.neoforge;

import com.mojang.logging.LogUtils;
import java.nio.file.Path;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import ricket.bedtimeban.common.BedtimeBanCommon;
import ricket.bedtimeban.common.service.BedtimeBanLogger;

public final class NeoForgeServerEvents {
  private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
  private static final BedtimeBanLogger BEDTIME_LOGGER =
      new BedtimeBanLogger() {
        @Override
        public void warn(String message) {
          LOGGER.warn(message);
        }

        @Override
        public void error(String message) {
          LOGGER.error(message);
        }
      };

  private final BedtimeBanCommon common;
  private final BedtimeCommandRegistrar commandRegistrar;

  public NeoForgeServerEvents(BedtimeBanCommon common) {
    this.common = common;
    this.commandRegistrar =
        new BedtimeCommandRegistrar(
            common.repository(),
            common.domainService(),
            common.messagingService(),
            common.banDurationService());
  }

  @SubscribeEvent
  public void onServerAboutToStart(ServerAboutToStartEvent event) {
    Path stateFile =
        event
            .getServer()
            .getServerDirectory()
            .resolve("serverconfig")
            .resolve("bedtimeban-state.json");
    common.initialize(stateFile, new ServerBanAccess(event.getServer()));
  }

  @SubscribeEvent
  public void onRegisterCommands(RegisterCommandsEvent event) {
    commandRegistrar.register(event.getDispatcher());
  }

  @SubscribeEvent
  public void onServerTick(ServerTickEvent.Post event) {
    common.tick(new ServerBanAccess(event.getServer()), BEDTIME_LOGGER);
  }

  @SubscribeEvent
  public void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
    if (event.getEntity() instanceof ServerPlayer player) {
      common.onPlayerLogin(new ServerBanAccess(player.level().getServer()), player.getUUID());
    }
  }
}
