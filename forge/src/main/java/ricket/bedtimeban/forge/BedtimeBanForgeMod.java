package ricket.bedtimeban.forge;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import ricket.bedtimeban.common.BedtimeBanCommon;
import ricket.bedtimeban.common.config.WarningSoundConfig;

@Mod(BedtimeBanForgeMod.MOD_ID)
public final class BedtimeBanForgeMod {
    public static final String MOD_ID = "bedtimeban";

    public BedtimeBanForgeMod() {
        ForgeWarningSoundConfig config = new ForgeWarningSoundConfig();
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, config.spec(), WarningSoundConfig.FILE_NAME);
        BedtimeBanCommon common = new BedtimeBanCommon(config.values());
        ForgeServerEvents events = new ForgeServerEvents(common);
        MinecraftForge.EVENT_BUS.register(events);
    }
}
