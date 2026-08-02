package ricket.bedtimeban.common.config;

import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import ricket.bedtimeban.core.model.BanWarningThreshold;

public final class WarningSoundConfig {
  public static final String FILE_NAME = "bedtimeban-server.toml";

  private static final String CHIME_SOUND = "minecraft:block.note_block.chime";
  private static final String PLING_SOUND = "minecraft:block.note_block.pling";
  private static final double CHIME_VOLUME = 0.7D;
  private static final double CHIME_PITCH = 1.189207D;
  private static final double PLING_VOLUME = 1.0D;
  private static final double PLING_PITCH = 1.0D;
  private static final double MIN_VOLUME = 0.0D;
  private static final double MAX_VOLUME = Float.MAX_VALUE;
  private static final double MIN_PITCH = 0.0D;
  private static final double MAX_PITCH = 2.0D;

  private final ConfiguredSound fifteenMinutes;
  private final ConfiguredSound fiveMinutes;
  private final ConfiguredSound oneMinute;

  private WarningSoundConfig(
      ConfiguredSound fifteenMinutes, ConfiguredSound fiveMinutes, ConfiguredSound oneMinute) {
    this.fifteenMinutes = fifteenMinutes;
    this.fiveMinutes = fiveMinutes;
    this.oneMinute = oneMinute;
  }

  public static WarningSoundConfig define(Builder builder) {
    return new WarningSoundConfig(
        defineSound(
            builder,
            "warningSounds.fifteenMinutes",
            "15-minute",
            CHIME_SOUND,
            CHIME_VOLUME,
            CHIME_PITCH),
        defineSound(
            builder,
            "warningSounds.fiveMinutes",
            "5-minute",
            CHIME_SOUND,
            CHIME_VOLUME,
            CHIME_PITCH),
        defineSound(
            builder,
            "warningSounds.oneMinute",
            "1-minute",
            PLING_SOUND,
            PLING_VOLUME,
            PLING_PITCH));
  }

  public WarningSoundSettings settingsFor(BanWarningThreshold threshold) {
    return switch (threshold) {
      case FIFTEEN_MINUTES -> fifteenMinutes.current();
      case FIVE_MINUTES -> fiveMinutes.current();
      case ONE_MINUTE -> oneMinute.current();
    };
  }

  private static ConfiguredSound defineSound(
      Builder builder,
      String path,
      String thresholdDescription,
      String defaultSound,
      double defaultVolume,
      double defaultPitch) {
    Supplier<String> sound =
        builder.defineString(
            path + ".sound",
            defaultSound,
            "Vanilla sound event ID played with the " + thresholdDescription + " warning.",
            "Set this to an empty string (\"\") to disable the sound.",
            "Malformed or unavailable sound IDs are logged and skipped.");
    DoubleSupplier volume =
        builder.defineDouble(
            path + ".volume",
            defaultVolume,
            MIN_VOLUME,
            MAX_VOLUME,
            "Volume used for the " + thresholdDescription + " warning sound.");
    DoubleSupplier pitch =
        builder.defineDouble(
            path + ".pitch",
            defaultPitch,
            MIN_PITCH,
            MAX_PITCH,
            "Pitch used for the " + thresholdDescription + " warning sound.");
    return new ConfiguredSound(sound, volume, pitch);
  }

  public interface Builder {
    Supplier<String> defineString(String path, String defaultValue, String... comments);

    DoubleSupplier defineDouble(
        String path, double defaultValue, double minimum, double maximum, String... comments);
  }

  private record ConfiguredSound(
      Supplier<String> sound, DoubleSupplier volume, DoubleSupplier pitch) {
    private WarningSoundSettings current() {
      return new WarningSoundSettings(
          sound.get(), (float) volume.getAsDouble(), (float) pitch.getAsDouble());
    }
  }
}
