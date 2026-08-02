package ricket.bedtimeban.neoforge;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import ricket.bedtimeban.common.BedtimeBanCommon;
import ricket.bedtimeban.common.config.WarningSoundConfig;

@Mod(BedtimeBanNeoForgeMod.MOD_ID)
public final class BedtimeBanNeoForgeMod {
    public static final String MOD_ID = "bedtimeban";

    public BedtimeBanNeoForgeMod(ModContainer container) {
        NeoForgeWarningSoundConfig config = new NeoForgeWarningSoundConfig();
        container.registerConfig(ModConfig.Type.SERVER, config.spec(), WarningSoundConfig.FILE_NAME);
        BedtimeBanCommon common = new BedtimeBanCommon(config.values());
        NeoForgeServerEvents events = new NeoForgeServerEvents(common);
        NeoForge.EVENT_BUS.register(events);
    }
}
