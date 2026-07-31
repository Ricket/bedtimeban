package ricket.bedtimeban.common.config;

import org.junit.jupiter.api.Test;
import ricket.bedtimeban.core.model.BanWarningThreshold;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarningSoundConfigTest {
    @Test
    void definesSharedSchemaAndDefaults() {
        MutableWarningSoundConfigBuilder builder = new MutableWarningSoundConfigBuilder();
        WarningSoundConfig config = WarningSoundConfig.define(builder);

        assertEquals(Set.of(
            "warningSounds.fifteenMinutes.sound",
            "warningSounds.fifteenMinutes.volume",
            "warningSounds.fifteenMinutes.pitch",
            "warningSounds.fiveMinutes.sound",
            "warningSounds.fiveMinutes.volume",
            "warningSounds.fiveMinutes.pitch",
            "warningSounds.oneMinute.sound",
            "warningSounds.oneMinute.volume",
            "warningSounds.oneMinute.pitch"
        ), builder.definitions().keySet());
        assertEquals(
            new WarningSoundSettings("minecraft:block.note_block.chime", 0.7F, 1.189207F),
            config.settingsFor(BanWarningThreshold.FIFTEEN_MINUTES)
        );
        assertEquals(
            new WarningSoundSettings("minecraft:block.note_block.chime", 0.7F, 1.189207F),
            config.settingsFor(BanWarningThreshold.FIVE_MINUTES)
        );
        assertEquals(
            new WarningSoundSettings("minecraft:block.note_block.pling", 1.0F, 1.0F),
            config.settingsFor(BanWarningThreshold.ONE_MINUTE)
        );

        MutableWarningSoundConfigBuilder.Definition volume = builder.definitions().get("warningSounds.fifteenMinutes.volume");
        assertEquals(0.0D, volume.minimum());
        assertEquals((double) Float.MAX_VALUE, volume.maximum());
        MutableWarningSoundConfigBuilder.Definition pitch = builder.definitions().get("warningSounds.fifteenMinutes.pitch");
        assertEquals(0.0D, pitch.minimum());
        assertEquals(2.0D, pitch.maximum());
        assertArrayEquals(new String[] {
            "Vanilla sound event ID played with the 15-minute warning.",
            "Set this to an empty string (\"\") to disable the sound.",
            "Malformed or unavailable sound IDs are logged and skipped."
        }, builder.definitions().get("warningSounds.fifteenMinutes.sound").comments());
    }

    @Test
    void readsReloadedValuesAndKeepsThresholdsIndependent() {
        MutableWarningSoundConfigBuilder builder = new MutableWarningSoundConfigBuilder();
        WarningSoundConfig config = WarningSoundConfig.define(builder);

        builder.setString("warningSounds.fiveMinutes.sound", "minecraft:entity.player.levelup");
        builder.setDouble("warningSounds.fiveMinutes.volume", 0.25D);
        builder.setDouble("warningSounds.fiveMinutes.pitch", 1.5D);

        assertEquals(
            new WarningSoundSettings("minecraft:entity.player.levelup", 0.25F, 1.5F),
            config.settingsFor(BanWarningThreshold.FIVE_MINUTES)
        );
        assertEquals("minecraft:block.note_block.chime", config.settingsFor(BanWarningThreshold.FIFTEEN_MINUTES).soundName());
    }

    @Test
    void onlyAnExactlyEmptyNameDisablesSound() {
        assertFalse(new WarningSoundSettings("", 1.0F, 1.0F).enabled());
        assertTrue(new WarningSoundSettings(" ", 1.0F, 1.0F).enabled());
    }
}
