package ricket.bedtimeban.common.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ricket.bedtimeban.common.persistence.BedtimeStateStore;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.persistence.BedtimeStateCodec;

class BanDurationServiceTest {
  @TempDir Path tempDir;

  @Test
  void storesDurationWithoutTimezoneAndMakesPlayerKnown() throws Exception {
    TestContext context = context("duration-only.json");
    UUID userId = UUID.randomUUID();

    context.service.setHours(userId, 4);

    assertEquals(4, context.service.getHours(userId));
    assertNull(context.repository.getTimezone(userId));
    assertTrue(context.repository.isKnownPlayerUuid(userId));
  }

  @Test
  void rejectsDurationsOutsideAllowedRange() throws Exception {
    TestContext context = context("invalid.json");
    UUID userId = UUID.randomUUID();

    assertThrows(IllegalArgumentException.class, () -> context.service.setHours(userId, 3));
    assertThrows(IllegalArgumentException.class, () -> context.service.setHours(userId, 13));
    assertEquals(8, context.service.getHours(userId));
  }

  @Test
  void recalculatesPendingBanEndAndPersistsBothChanges() throws Exception {
    TestContext context = context("pending.json");
    UUID userId = UUID.randomUUID();
    Instant start = Instant.parse("2026-06-19T22:30:00Z");
    context.repository.putScheduledBan(
        new ScheduledBanRecord(userId, start, Instant.parse("2026-06-20T06:30:00Z"), "Bedtime", 0));

    context.service.setHours(userId, 12);

    assertEquals(
        Instant.parse("2026-06-20T10:30:00Z"), context.repository.getScheduledBan(userId).end());
    BedtimeRepository reloaded =
        new BedtimeRepository(new BedtimeStateStore(new BedtimeStateCodec()));
    reloaded.attachStore(tempDir.resolve("pending.json"));
    assertEquals(12, reloaded.getBanDurationHours(userId));
    assertEquals(Instant.parse("2026-06-20T10:30:00Z"), reloaded.getScheduledBan(userId).end());
  }

  @Test
  void leavesActiveBanEndUnchangedWhileSavingFuturePreference() throws Exception {
    TestContext context = context("active.json");
    UUID userId = UUID.randomUUID();
    Instant existingEnd = Instant.parse("2026-06-20T06:30:00Z");
    context.repository.putScheduledBan(
        new ScheduledBanRecord(userId, null, existingEnd, "Bedtime", 3));

    context.service.setHours(userId, 4);

    assertEquals(4, context.service.getHours(userId));
    assertEquals(existingEnd, context.repository.getScheduledBan(userId).end());
  }

  private TestContext context(String fileName) throws Exception {
    BedtimeRepository repository =
        new BedtimeRepository(new BedtimeStateStore(new BedtimeStateCodec()));
    repository.attachStore(tempDir.resolve(fileName));
    return new TestContext(repository, new BanDurationService(repository));
  }

  private record TestContext(BedtimeRepository repository, BanDurationService service) {}
}
