package ricket.bedtimeban.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ricket.bedtimeban.common.localization.BedtimeTranslator;
import ricket.bedtimeban.common.persistence.BedtimeStateStore;
import ricket.bedtimeban.core.persistence.BedtimeStateCodec;
import ricket.bedtimeban.core.service.BedtimeDomainService;

class BedtimeMessagingServiceTest {
  @TempDir Path tempDir;

  @Test
  void rendersSetSuccessForToday() {
    TestContext context = messagingServiceAt("2026-06-20T18:00:00Z");
    ZonedDateTime bedtime =
        ZonedDateTime.of(2026, 6, 20, 23, 0, 0, 0, ZoneId.of("America/Chicago"));

    String message = context.messagingService.renderSetSuccess(bedtime, 4, "en_us");
    String expected =
        context.translator.render(
            "en_us",
            "bedtimeban.command.set.success.today",
            context.domainService.formatConfirmationTime(bedtime, Locale.US),
            4);

    assertEquals(expected, message);
  }

  @Test
  void rendersSetSuccessForTomorrow() {
    TestContext context = messagingServiceAt("2026-06-20T03:00:00Z");
    ZonedDateTime bedtime = ZonedDateTime.of(2026, 6, 21, 1, 0, 0, 0, ZoneId.of("America/Chicago"));

    String message = context.messagingService.renderSetSuccess(bedtime, 12, "en_us");
    String expected =
        context.translator.render(
            "en_us",
            "bedtimeban.command.set.success.tomorrow",
            context.domainService.formatConfirmationTime(bedtime, Locale.US),
            12);

    assertEquals(expected, message);
  }

  @Test
  void rendersSameTimeForTomorrowInAlternateLocale() {
    TestContext context = messagingServiceAt("2026-06-20T03:00:00Z");
    ZonedDateTime bedtime = ZonedDateTime.of(2026, 6, 21, 1, 0, 0, 0, ZoneId.of("America/Chicago"));

    String message = context.messagingService.renderSetSameTime(bedtime, 8, "fr_fr");
    String expected =
        context.translator.render(
            "fr_fr",
            "bedtimeban.command.set.same_time.tomorrow",
            context.domainService.formatConfirmationTime(bedtime, Locale.FRANCE),
            8);

    assertEquals(expected, message);
  }

  @Test
  void rendersDurationMessages() {
    TestContext context = messagingServiceAt("2026-06-20T18:00:00Z");

    assertEquals(
        "Your ban duration is 8 hours.",
        context.messagingService.render("en_us", "bedtimeban.command.duration.get.success", 8));
    assertEquals(
        "Updated your ban duration to 4 hours.",
        context.messagingService.render("en_us", "bedtimeban.command.duration.set.success", 4));
    assertEquals(
        "Updated Ricket's ban duration to 12 hours.",
        context.messagingService.render(
            "en_us", "bedtimeban.command.admin.duration.success", "Ricket", 12));
  }

  @Test
  void remembersPlayerMetadataWithoutOverwritingMissingFields() throws Exception {
    BedtimeRepository repository =
        new BedtimeRepository(new BedtimeStateStore(new BedtimeStateCodec()));
    repository.attachStore(tempDir.resolve("bedtimeban-state.json"));
    BedtimeDomainService domainService = new BedtimeDomainService(Clock.systemUTC());
    BedtimeTranslator translator = new BedtimeTranslator();
    BedtimeMessagingService messagingService =
        new BedtimeMessagingService(repository, domainService, translator);
    java.util.UUID playerUuid = java.util.UUID.randomUUID();

    repository.putLocale(
        new ricket.bedtimeban.core.model.PlayerLocaleRecord(playerUuid, "en_us", "Ricket"));
    messagingService.rememberPlayerMetadata(playerUuid, null, null);

    assertEquals("en_us", repository.getLocale(playerUuid).locale());
    assertEquals("Ricket", repository.getLocale(playerUuid).lastKnownName());
  }

  private TestContext messagingServiceAt(String now) {
    Clock clock = Clock.fixed(Instant.parse(now), ZoneOffset.UTC);
    BedtimeRepository repository = new BedtimeRepository(null);
    BedtimeDomainService domainService = new BedtimeDomainService(clock);
    BedtimeTranslator translator = new BedtimeTranslator();
    BedtimeMessagingService messagingService =
        new BedtimeMessagingService(repository, domainService, translator);
    return new TestContext(messagingService, domainService, translator);
  }

  private record TestContext(
      BedtimeMessagingService messagingService,
      BedtimeDomainService domainService,
      BedtimeTranslator translator) {}
}
