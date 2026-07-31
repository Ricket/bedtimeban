package ricket.bedtimeban.common.service;

import ricket.bedtimeban.common.localization.BedtimeTranslator;
import ricket.bedtimeban.common.config.MutableWarningSoundConfigBuilder;
import ricket.bedtimeban.common.config.WarningSoundConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ricket.bedtimeban.common.persistence.BedtimeStateStore;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.persistence.BedtimeStateCodec;
import ricket.bedtimeban.core.service.BedtimeDomainService;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BanEnforcementServiceTest {
    @TempDir
    Path tempDir;

    @Test
    void unbansAndDeletesAfterEnd() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(userId, null, Instant.parse("2026-06-19T22:29:00Z"), "Bedtime", 3));
        FakeAccess access = new FakeAccess();
        BanEnforcementService service = new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:30:00Z"), ZoneOffset.UTC)
        );

        service.tick(access, new FakeLogger());

        assertTrue(access.unbanned.contains(userId));
        assertFalse(repository.hasScheduledBan(userId));
    }

    @Test
    void successfulBanClearsStart() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(userId, Instant.parse("2026-06-19T22:29:00Z"), Instant.parse("2026-06-20T06:29:00Z"), "Bedtime", 0));
        FakeAccess access = new FakeAccess();
        BanEnforcementService service = new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:30:00Z"), ZoneOffset.UTC)
        );

        service.tick(access, new FakeLogger());

        assertTrue(access.banned.contains(userId));
        assertEquals("Bedtime", access.banReason);
        assertEquals("Good night!", access.disconnectMessage);
        assertNull(repository.getScheduledBan(userId).start());
    }

    @Test
    void alreadyBannedLeavesStartIntact() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(userId, Instant.parse("2026-06-19T22:29:00Z"), Instant.parse("2026-06-20T06:29:00Z"), "Bedtime", 0));
        FakeAccess access = new FakeAccess();
        access.banResult = false;
        BanEnforcementService service = new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:30:00Z"), ZoneOffset.UTC)
        );

        service.tick(access, new FakeLogger());

        assertEquals(Instant.parse("2026-06-19T22:29:00Z"), repository.getScheduledBan(userId).start());
    }

    @Test
    void onlineWarningSendsMessageAndIncrementsCounter() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(userId, Instant.parse("2026-06-19T22:40:00Z"), Instant.parse("2026-06-20T06:40:00Z"), "Bedtime", 1));
        FakeAccess access = new FakeAccess();
        access.onlineUsers.add(userId);
        MutableWarningSoundConfigBuilder builder = new MutableWarningSoundConfigBuilder();
        WarningSoundConfig config = WarningSoundConfig.define(builder);
        builder.setString("warningSounds.fiveMinutes.sound", "minecraft:entity.player.levelup");
        builder.setDouble("warningSounds.fiveMinutes.volume", 0.25D);
        builder.setDouble("warningSounds.fiveMinutes.pitch", 1.5D);
        BanEnforcementService service = new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            config,
            Clock.fixed(Instant.parse("2026-06-19T22:36:00Z"), ZoneOffset.UTC)
        );

        service.tick(access, new FakeLogger());

        assertEquals(List.of("5 minutes until bedtime!"), access.messages);
        assertEquals(List.of(new SoundRequest("minecraft:entity.player.levelup", 0.25F, 1.5F)), access.sounds);
        assertEquals(2, repository.getScheduledBan(userId).warningsSent());
    }

    @Test
    void offlineWarningStillIncrementsCounter() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(userId, Instant.parse("2026-06-19T22:40:00Z"), Instant.parse("2026-06-20T06:40:00Z"), "Bedtime", 1));
        FakeAccess access = new FakeAccess();
        BanEnforcementService service = new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:36:00Z"), ZoneOffset.UTC)
        );

        service.tick(access, new FakeLogger());

        assertTrue(access.messages.isEmpty());
        assertTrue(access.sounds.isEmpty());
        assertEquals(2, repository.getScheduledBan(userId).warningsSent());
    }

    @Test
    void shortLeadTimeOnlySendsOneMinuteWarning() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(userId, Instant.parse("2026-06-19T22:30:00Z"), Instant.parse("2026-06-20T06:30:00Z"), "Bedtime", 2));
        FakeAccess access = new FakeAccess();
        access.onlineUsers.add(userId);
        BanEnforcementService service = new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:29:30Z"), ZoneOffset.UTC)
        );

        service.tick(access, new FakeLogger());

        assertEquals(List.of("1 minute until bedtime!"), access.messages);
        assertEquals(List.of(new SoundRequest("minecraft:block.note_block.pling", 1.0F, 1.0F)), access.sounds);
        assertEquals(3, repository.getScheduledBan(userId).warningsSent());
    }

    @Test
    void fifteenMinuteWarningUsesItsConfiguredSound() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:45:00Z"),
            Instant.parse("2026-06-20T06:45:00Z"),
            "Bedtime",
            0
        ));
        FakeAccess access = new FakeAccess();
        access.onlineUsers.add(userId);
        BanEnforcementService service = serviceAt(repository, warningSoundConfig(), "2026-06-19T22:30:30Z");

        service.tick(access, new FakeLogger());

        assertEquals(List.of("15 minutes until bedtime!"), access.messages);
        assertEquals(List.of(new SoundRequest("minecraft:block.note_block.chime", 0.7F, 1.189207F)), access.sounds);
        assertEquals(1, repository.getScheduledBan(userId).warningsSent());
    }

    @Test
    void emptySoundDisablesPlaybackWithoutSuppressingWarning() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1
        ));
        MutableWarningSoundConfigBuilder builder = new MutableWarningSoundConfigBuilder();
        WarningSoundConfig config = WarningSoundConfig.define(builder);
        builder.setString("warningSounds.fiveMinutes.sound", "");
        FakeAccess access = new FakeAccess();
        access.onlineUsers.add(userId);
        BanEnforcementService service = serviceAt(repository, config, "2026-06-19T22:36:00Z");

        service.tick(access, new FakeLogger());

        assertEquals(List.of("5 minutes until bedtime!"), access.messages);
        assertTrue(access.sounds.isEmpty());
        assertEquals(2, repository.getScheduledBan(userId).warningsSent());
    }

    @Test
    void unknownSoundIsLoggedWithoutPreventingWarningConsumption() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1
        ));
        FakeAccess access = new FakeAccess();
        access.onlineUsers.add(userId);
        access.soundResult = SoundPlaybackResult.UNKNOWN_SOUND;
        FakeLogger logger = new FakeLogger();
        BanEnforcementService service = serviceAt(repository, warningSoundConfig(), "2026-06-19T22:36:00Z");

        service.tick(access, logger);

        assertEquals(1, logger.warnings.size());
        assertTrue(logger.warnings.get(0).contains("minecraft:block.note_block.chime"));
        assertEquals(2, repository.getScheduledBan(userId).warningsSent());
    }

    @Test
    void unavailablePlayerDoesNotProduceInvalidSoundWarning() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1
        ));
        FakeAccess access = new FakeAccess();
        access.onlineUsers.add(userId);
        access.soundResult = SoundPlaybackResult.PLAYER_UNAVAILABLE;
        FakeLogger logger = new FakeLogger();
        BanEnforcementService service = serviceAt(repository, warningSoundConfig(), "2026-06-19T22:36:00Z");

        service.tick(access, logger);

        assertTrue(logger.warnings.isEmpty());
        assertTrue(logger.errors.isEmpty());
        assertEquals(2, repository.getScheduledBan(userId).warningsSent());
    }

    @Test
    void playbackFailureIsLoggedWithoutPreventingWarningConsumption() throws Exception {
        UUID userId = UUID.randomUUID();
        BedtimeRepository repository = repository();
        repository.putScheduledBan(new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1
        ));
        FakeAccess access = new FakeAccess();
        access.onlineUsers.add(userId);
        access.throwDuringPlayback = true;
        FakeLogger logger = new FakeLogger();
        BanEnforcementService service = serviceAt(repository, warningSoundConfig(), "2026-06-19T22:36:00Z");

        service.tick(access, logger);

        assertEquals(1, logger.errors.size());
        assertEquals(2, repository.getScheduledBan(userId).warningsSent());
    }

    private BedtimeRepository repository() throws Exception {
        BedtimeRepository repository = new BedtimeRepository(new BedtimeStateStore(new BedtimeStateCodec()));
        repository.attachStore(tempDir.resolve(UUID.randomUUID() + ".json"));
        return repository;
    }

    private static WarningSoundConfig warningSoundConfig() {
        return WarningSoundConfig.define(new MutableWarningSoundConfigBuilder());
    }

    private static BanEnforcementService serviceAt(
        BedtimeRepository repository,
        WarningSoundConfig warningSoundConfig,
        String instant
    ) {
        BedtimeDomainService domainService = new BedtimeDomainService(Clock.systemUTC());
        return new BanEnforcementService(
            repository,
            domainService,
            new BedtimeMessagingService(repository, domainService, new BedtimeTranslator()),
            warningSoundConfig,
            Clock.fixed(Instant.parse(instant), ZoneOffset.UTC)
        );
    }

    private static final class FakeAccess implements BedtimeServerAccess {
        private final List<UUID> banned = new ArrayList<>();
        private final List<UUID> unbanned = new ArrayList<>();
        private final List<UUID> onlineUsers = new ArrayList<>();
        private final List<String> messages = new ArrayList<>();
        private final List<SoundRequest> sounds = new ArrayList<>();
        private SoundPlaybackResult soundResult = SoundPlaybackResult.PLAYED;
        private boolean throwDuringPlayback;
        private boolean banResult = true;
        private String banReason;
        private String disconnectMessage;

        @Override
        public boolean ban(UUID playerUuid, Instant start, Instant end, String reason, String disconnectMessage) {
            if (banResult) {
                banned.add(playerUuid);
                banReason = reason;
                this.disconnectMessage = disconnectMessage;
            }
            return banResult;
        }

        @Override
        public void unban(UUID playerUuid) {
            unbanned.add(playerUuid);
        }

        @Override
        public boolean isPlayerOnline(UUID playerUuid) {
            return onlineUsers.contains(playerUuid);
        }

        @Override
        public void sendSystemMessage(UUID playerUuid, String message) {
            messages.add(message);
        }

        @Override
        public SoundPlaybackResult playSound(UUID playerUuid, String soundName, float volume, float pitch) {
            if (throwDuringPlayback) {
                throw new IllegalStateException("sound failure");
            }
            sounds.add(new SoundRequest(soundName, volume, pitch));
            return soundResult;
        }

        @Override
        public String uuidToDisplayName(UUID playerUuid) {
            return playerUuid.toString();
        }

        @Override
        public Optional<UUID> resolvePlayerUuid(String usernameOrUuid) {
            return Optional.empty();
        }

        @Override
        public Optional<String> getPlayerLocale(UUID playerUuid) {
            return Optional.of("en_us");
        }

        @Override
        public Optional<String> getPlayerName(UUID playerUuid) {
            return Optional.of("Player");
        }

        @Override
        public List<String> getOnlinePlayerNames() {
            return List.of();
        }

        @Override
        public List<String> getWhitelistedPlayerNames() {
            return List.of();
        }

        @Override
        public Optional<UUID> resolveOnlinePlayerUuid(String username) {
            return Optional.empty();
        }
    }

    private record SoundRequest(String soundName, float volume, float pitch) {
    }

    private static final class FakeLogger implements BedtimeBanLogger {
        private final List<String> warnings = new ArrayList<>();
        private final List<String> errors = new ArrayList<>();

        @Override
        public void warn(String message) {
            warnings.add(message);
        }

        @Override
        public void error(String message) {
            errors.add(message);
        }
    }
}
