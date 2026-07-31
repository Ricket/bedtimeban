package ricket.bedtimeban.neoforge;

import net.neoforged.neoforge.common.ModConfigSpec;
import ricket.bedtimeban.common.config.WarningSoundConfig;

import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

public final class NeoForgeWarningSoundConfig {
    private final ModConfigSpec spec;
    private final WarningSoundConfig values;

    public NeoForgeWarningSoundConfig() {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        values = WarningSoundConfig.define(new BuilderAdapter(builder));
        spec = builder.build();
    }

    public ModConfigSpec spec() {
        return spec;
    }

    public WarningSoundConfig values() {
        return values;
    }

    private record BuilderAdapter(ModConfigSpec.Builder builder) implements WarningSoundConfig.Builder {
        @Override
        public Supplier<String> defineString(String path, String defaultValue, String... comments) {
            ModConfigSpec.ConfigValue<String> value = builder.comment(comments).define(path, defaultValue);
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
            ModConfigSpec.DoubleValue value = builder.comment(comments).defineInRange(path, defaultValue, minimum, maximum);
            return value::get;
        }
    }
}
