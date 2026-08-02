package ricket.bedtimeban.forge;

import net.minecraftforge.common.ForgeConfigSpec;
import ricket.bedtimeban.common.config.WarningSoundConfig;

import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

public final class ForgeWarningSoundConfig {
    private final ForgeConfigSpec spec;
    private final WarningSoundConfig values;

    public ForgeWarningSoundConfig() {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        values = WarningSoundConfig.define(new BuilderAdapter(builder));
        spec = builder.build();
    }

    public ForgeConfigSpec spec() {
        return spec;
    }

    public WarningSoundConfig values() {
        return values;
    }

    private record BuilderAdapter(ForgeConfigSpec.Builder builder) implements WarningSoundConfig.Builder {
        @Override
        public Supplier<String> defineString(String path, String defaultValue, String... comments) {
            ForgeConfigSpec.ConfigValue<String> value = builder.comment(comments).define(path, defaultValue);
            return value::get;
        }

        @Override
        public DoubleSupplier defineDouble(
            String path,
            double defaultValue,
            double minimum,
            double maximum,
            String... comments
        ) {
            ForgeConfigSpec.DoubleValue value = builder.comment(comments).defineInRange(path, defaultValue, minimum, maximum);
            return value::get;
        }
    }
}
