package ricket.bedtimeban.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ricket.bedtimeban.common.config.MutableWarningSoundConfigBuilder;
import ricket.bedtimeban.common.config.WarningSoundConfig;
import ricket.bedtimeban.common.localization.BedtimeTranslator;
import ricket.bedtimeban.common.persistence.BedtimeStateStore;
import ricket.bedtimeban.core.model.PlayerLocaleRecord;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.persistence.BedtimeStateCodec;
import ricket.bedtimeban.core.service.BedtimeDomainService;

class BanEnforcementServiceTest {
  @TempDir Path tempDir;

  @Test
  void startupPurgesBeforeFirstTickAndDropsMissedSchedulesWithoutBanning() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(userId, null, Instant.parse("2026-06-19T22:29:00Z"), "Bedtime", 3));
    UUID missedId = UUID.randomUUID();
    Instant now = Instant.parse("2026-06-19T22:30:00Z");
    repository.putScheduledBan(
        new ScheduledBanRecord(missedId, now.minusSeconds(28800), now, "Bedtime", 0));
    FakeAccess access = new FakeAccess();
    BanEnforcementService service = serviceAt(repository, warningSoundConfig(), now.toString());
    service.start(access);
    assertEquals(List.of(now), access.cleanups);
    service.tick(access, new FakeLogger());

    assertTrue(access.banned.isEmpty());
    assertTrue(repository.getScheduledBans().isEmpty());
    assertEquals(List.of(now), access.cleanups);
  }

  @Test
  void offlineBanUsesSavedNameAndExpiresBeforeAnOlderOrphanWithoutRepeatedScans() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    Instant now = Instant.parse("2026-06-19T22:30:00Z");
    Instant end = now.plusSeconds(120);
    Instant orphanEnd = now.plusSeconds(240);
    repository.putLocale(new PlayerLocaleRecord(userId, "en_us", "Sleeper"));
    repository.putScheduledBan(
        new ScheduledBanRecord(userId, now.minusSeconds(3600), end, "Bedtime", 3));
    FakeAccess access = new FakeAccess();
    access.playerName = Optional.empty();
    access.nextExpiry = orphanEnd;
    TestClock clock = new TestClock(now);
    BanEnforcementService service = serviceWithClock(repository, warningSoundConfig(), clock);
    FakeLogger logger = new FakeLogger();

    service.start(access);
    service.tick(access, logger);
    assertEquals("Sleeper", access.bannedName);
    assertNull(repository.getScheduledBan(userId).start());
    clock.now = now.plusSeconds(60);
    service.tick(access, logger);
    assertEquals(List.of(now), access.cleanups);
    assertEquals(List.of(userId), access.banned);

    clock.now = end;
    service.tick(access, logger);
    assertFalse(repository.hasScheduledBan(userId));
    assertEquals(List.of(now, end), access.cleanups);
    clock.now = orphanEnd;
    access.nextExpiry = Instant.MAX;
    service.tick(access, logger);
    clock.now = orphanEnd.plusSeconds(60);
    service.tick(access, logger);
    assertEquals(List.of(now, end, orphanEnd), access.cleanups);
    assertTrue(logger.errors.isEmpty());
  }

  @Test
  void restartAfterManualPardonDoesNotReapplyActiveSchedule() throws Exception {
    BedtimeRepository repository = repository();
    UUID userId = UUID.randomUUID();
    Instant now = Instant.parse("2026-06-19T22:30:00Z");
    repository.putScheduledBan(
        new ScheduledBanRecord(userId, null, now.plusSeconds(3600), "Bedtime", 3));
    FakeAccess access = new FakeAccess();
    BanEnforcementService service = serviceAt(repository, warningSoundConfig(), now.toString());

    service.start(access);
    service.tick(access, new FakeLogger());
    assertTrue(access.banned.isEmpty());
    assertTrue(repository.hasScheduledBan(userId));
  }

  @Test
  void successfulBanClearsStart() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:29:00Z"),
            Instant.parse("2026-06-20T06:29:00Z"),
            "Bedtime",
            0));
    FakeAccess access = new FakeAccess();
    BanEnforcementService service =
        new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(
                repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:30:00Z"), ZoneOffset.UTC));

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
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:29:00Z"),
            Instant.parse("2026-06-20T06:29:00Z"),
            "Bedtime",
            0));
    FakeAccess access = new FakeAccess();
    access.banResult = false;
    BanEnforcementService service =
        new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(
                repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:30:00Z"), ZoneOffset.UTC));

    service.tick(access, new FakeLogger());

    assertEquals(Instant.parse("2026-06-19T22:29:00Z"), repository.getScheduledBan(userId).start());
  }

  @Test
  void onlineWarningSendsMessageAndIncrementsCounter() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1));
    FakeAccess access = new FakeAccess();
    access.onlineUsers.add(userId);
    MutableWarningSoundConfigBuilder builder = new MutableWarningSoundConfigBuilder();
    WarningSoundConfig config = WarningSoundConfig.define(builder);
    builder.setString("warningSounds.fiveMinutes.sound", "minecraft:entity.player.levelup");
    builder.setDouble("warningSounds.fiveMinutes.volume", 0.25D);
    builder.setDouble("warningSounds.fiveMinutes.pitch", 1.5D);
    BanEnforcementService service =
        new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(
                repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            config,
            Clock.fixed(Instant.parse("2026-06-19T22:36:00Z"), ZoneOffset.UTC));

    service.tick(access, new FakeLogger());

    assertEquals(List.of("5 minutes until bedtime!"), access.messages);
    assertEquals(
        List.of(new SoundRequest("minecraft:entity.player.levelup", 0.25F, 1.5F)), access.sounds);
    assertEquals(2, repository.getScheduledBan(userId).warningsSent());
  }

  @Test
  void offlineWarningStillIncrementsCounter() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1));
    FakeAccess access = new FakeAccess();
    BanEnforcementService service =
        new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(
                repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:36:00Z"), ZoneOffset.UTC));

    service.tick(access, new FakeLogger());

    assertTrue(access.messages.isEmpty());
    assertTrue(access.sounds.isEmpty());
    assertEquals(2, repository.getScheduledBan(userId).warningsSent());
  }

  @Test
  void shortLeadTimeOnlySendsOneMinuteWarning() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:30:00Z"),
            Instant.parse("2026-06-20T06:30:00Z"),
            "Bedtime",
            2));
    FakeAccess access = new FakeAccess();
    access.onlineUsers.add(userId);
    BanEnforcementService service =
        new BanEnforcementService(
            repository,
            new BedtimeDomainService(Clock.systemUTC()),
            new BedtimeMessagingService(
                repository, new BedtimeDomainService(Clock.systemUTC()), new BedtimeTranslator()),
            warningSoundConfig(),
            Clock.fixed(Instant.parse("2026-06-19T22:29:30Z"), ZoneOffset.UTC));

    service.tick(access, new FakeLogger());

    assertEquals(List.of("1 minute until bedtime!"), access.messages);
    assertEquals(
        List.of(new SoundRequest("minecraft:block.note_block.pling", 1.0F, 1.0F)), access.sounds);
    assertEquals(3, repository.getScheduledBan(userId).warningsSent());
  }

  @Test
  void fifteenMinuteWarningUsesItsConfiguredSound() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:45:00Z"),
            Instant.parse("2026-06-20T06:45:00Z"),
            "Bedtime",
            0));
    FakeAccess access = new FakeAccess();
    access.onlineUsers.add(userId);
    BanEnforcementService service =
        serviceAt(repository, warningSoundConfig(), "2026-06-19T22:30:30Z");

    service.tick(access, new FakeLogger());

    assertEquals(List.of("15 minutes until bedtime!"), access.messages);
    assertEquals(
        List.of(new SoundRequest("minecraft:block.note_block.chime", 0.7F, 1.189207F)),
        access.sounds);
    assertEquals(1, repository.getScheduledBan(userId).warningsSent());
  }

  @Test
  void emptySoundDisablesPlaybackWithoutSuppressingWarning() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1));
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
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1));
    FakeAccess access = new FakeAccess();
    access.onlineUsers.add(userId);
    access.soundResult = SoundPlaybackResult.UNKNOWN_SOUND;
    FakeLogger logger = new FakeLogger();
    BanEnforcementService service =
        serviceAt(repository, warningSoundConfig(), "2026-06-19T22:36:00Z");

    service.tick(access, logger);

    assertEquals(1, logger.warnings.size());
    assertTrue(logger.warnings.get(0).contains("minecraft:block.note_block.chime"));
    assertEquals(2, repository.getScheduledBan(userId).warningsSent());
  }

  @Test
  void unavailablePlayerDoesNotProduceInvalidSoundWarning() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1));
    FakeAccess access = new FakeAccess();
    access.onlineUsers.add(userId);
    access.soundResult = SoundPlaybackResult.PLAYER_UNAVAILABLE;
    FakeLogger logger = new FakeLogger();
    BanEnforcementService service =
        serviceAt(repository, warningSoundConfig(), "2026-06-19T22:36:00Z");

    service.tick(access, logger);

    assertTrue(logger.warnings.isEmpty());
    assertTrue(logger.errors.isEmpty());
    assertEquals(2, repository.getScheduledBan(userId).warningsSent());
  }

  @Test
  void playbackFailureIsLoggedWithoutPreventingWarningConsumption() throws Exception {
    UUID userId = UUID.randomUUID();
    BedtimeRepository repository = repository();
    repository.putScheduledBan(
        new ScheduledBanRecord(
            userId,
            Instant.parse("2026-06-19T22:40:00Z"),
            Instant.parse("2026-06-20T06:40:00Z"),
            "Bedtime",
            1));
    FakeAccess access = new FakeAccess();
    access.onlineUsers.add(userId);
    access.throwDuringPlayback = true;
    FakeLogger logger = new FakeLogger();
    BanEnforcementService service =
        serviceAt(repository, warningSoundConfig(), "2026-06-19T22:36:00Z");

    service.tick(access, logger);

    assertEquals(1, logger.errors.size());
    assertEquals(2, repository.getScheduledBan(userId).warningsSent());
  }

  private BedtimeRepository repository() throws Exception {
    BedtimeRepository repository =
        new BedtimeRepository(new BedtimeStateStore(new BedtimeStateCodec()));
    repository.attachStore(tempDir.resolve(UUID.randomUUID() + ".json"));
    return repository;
  }

  private static WarningSoundConfig warningSoundConfig() {
    return WarningSoundConfig.define(new MutableWarningSoundConfigBuilder());
  }

  private static BanEnforcementService serviceAt(
      BedtimeRepository repository, WarningSoundConfig warningSoundConfig, String instant) {
    return serviceWithClock(
        repository, warningSoundConfig, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
  }

  private static BanEnforcementService serviceWithClock(
      BedtimeRepository repository, WarningSoundConfig warningSoundConfig, Clock clock) {
    BedtimeDomainService domainService = new BedtimeDomainService(Clock.systemUTC());
    return new BanEnforcementService(
        repository,
        domainService,
        new BedtimeMessagingService(repository, domainService, new BedtimeTranslator()),
        warningSoundConfig,
        clock);
  }

  private static final class TestClock extends Clock {
    private Instant now;

    TestClock(Instant now) {
      this.now = now;
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }
  }

  private static final class FakeAccess implements BedtimeServerAccess {
    private final List<UUID> banned = new ArrayList<>();
    private final List<Instant> cleanups = new ArrayList<>();
    private Instant nextExpiry = Instant.MAX;
    private Optional<String> playerName = Optional.of("Player");
    private String bannedName;
    private final List<UUID> onlineUsers = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();
    private final List<SoundRequest> sounds = new ArrayList<>();
    private SoundPlaybackResult soundResult = SoundPlaybackResult.PLAYED;
    private boolean throwDuringPlayback;
    private boolean banResult = true;
    private String banReason;
    private String disconnectMessage;

    @Override
    public boolean ban(
        UUID playerUuid,
        String playerName,
        Instant start,
        Instant end,
        String reason,
        String disconnectMessage) {
      if (banResult) {
        banned.add(playerUuid);
        bannedName = playerName;
        banReason = reason;
        this.disconnectMessage = disconnectMessage;
      }
      return banResult;
    }

    @Override
    public Instant removeExpiredBedtimeBans(Instant now) {
      cleanups.add(now);
      return nextExpiry;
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
    public SoundPlaybackResult playSound(
        UUID playerUuid, String soundName, float volume, float pitch) {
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
      return playerName;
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

  private record SoundRequest(String soundName, float volume, float pitch) {}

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
