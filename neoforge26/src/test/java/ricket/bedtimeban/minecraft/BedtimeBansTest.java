package ricket.bedtimeban.minecraft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;
import net.minecraft.server.notifications.EmptyNotificationService;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.UserBanList;
import net.minecraft.server.players.UserBanListEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ricket.bedtimeban.core.model.ScheduledBanRecord;

class BedtimeBansTest {
  @TempDir Path tempDir;
  private final NameAndId player = new NameAndId(UUID.randomUUID(), "Sleeper");
  private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
  private final Instant end = now.plus(6, ChronoUnit.HOURS);

  @Test
  void startupRepairsTheFirstLoginEvenWithoutScheduleOrProfileCache() throws IOException {
    UserBanList bans = load();
    bans.add(entry(player, "BedtimeBan", now.minusSeconds(3600)));

    // Vanilla loads stale entries, then canPlayerLogin dereferences the result of get.
    UserBanList before = load();
    assertTrue(before.isBanned(player));
    assertNull(before.get(player));
    // Vanilla's lazy removal didn't save the file.
    UserBanList restarted = load();
    assertTrue(restarted.isBanned(player));
    assertEquals(Instant.MAX, BedtimeBans.removeExpired(restarted, now));
    assertFalse(restarted.isBanned(player));
    assertFalse(load().isBanned(player));
  }

  @Test
  void offlineExpirySurvivesRestartAndDoesNotSweepUnrelatedBans() throws IOException {
    UserBanList bans = load();
    NameAndId adminBan = new NameAndId(UUID.randomUUID(), "Other");
    NameAndId permanent = new NameAndId(UUID.randomUUID(), "Permanent");
    NameAndId later = new NameAndId(UUID.randomUUID(), "Later");
    bans.add(entry(adminBan, "Console", now.minusSeconds(10)));
    bans.add(entry(permanent, "BedtimeBan", null));
    bans.add(entry(later, "BedtimeBan", end.plusSeconds(1)));
    assertTrue(add(bans));

    UserBanList restarted = load();
    assertEquals(end, BedtimeBans.removeExpired(restarted, end.minusMillis(1)));
    assertTrue(restarted.isBanned(player));
    assertEquals(end.plusSeconds(1), BedtimeBans.removeExpired(restarted, end));
    UserBanList after = load();
    assertFalse(after.isBanned(player));
    assertTrue(after.isBanned(adminBan));
    assertTrue(after.isBanned(permanent));
    assertTrue(after.isBanned(later));
  }

  @Test
  void nextBedtimeReplacesStaleEntryWithoutInterveningLogin() throws IOException {
    UserBanList bans = load();
    bans.add(entry(player, "BedtimeBan", now.minus(1, ChronoUnit.DAYS)));
    assertTrue(add(bans));
    assertEquals(Date.from(end), load().get(player).getExpires());
    assertFalse(add(bans));
  }

  @Test
  void cancellationOnlyRemovesTheAppliedBedtime() throws IOException {
    UserBanList bans = load();
    assertTrue(add(bans));
    ScheduledBanRecord applied = new ScheduledBanRecord(player.id(), null, end, "Bedtime", 3);
    BedtimeBans.cancel(bans, null, player.name());
    BedtimeBans.cancel(bans, applied.withStart(now), player.name());
    BedtimeBans.cancel(bans, applied.withEnd(end.plusSeconds(1)), player.name());
    assertTrue(bans.isBanned(player));
    BedtimeBans.cancel(bans, applied, "Renamed");
    assertFalse(load().isBanned(player));
  }

  @Test
  void adminReplacementSurvivesCancelExpiryAndAttemptedReban() throws IOException {
    UserBanList bans = load();
    assertTrue(add(bans));
    ScheduledBanRecord applied = new ScheduledBanRecord(player.id(), null, end, "Bedtime", 3);
    bans.add(entry(player, "Console", end));
    BedtimeBans.cancel(bans, applied, player.name());
    assertFalse(add(bans));
    assertEquals("Console", load().get(player).getSource());
    bans.add(entry(player, "Console", null));
    BedtimeBans.removeExpired(bans, end.plusSeconds(1));
    BedtimeBans.cancel(bans, applied, player.name());
    assertFalse(add(bans));
    assertNull(load().get(player).getExpires());
  }

  private boolean add(UserBanList bans) {
    return BedtimeBans.addIfAbsent(bans, player.id(), player.name(), now, end, "Bedtime");
  }

  private UserBanListEntry entry(NameAndId user, String source, Instant expiry) {
    return new UserBanListEntry(
        user,
        Date.from(now.minus(2, ChronoUnit.DAYS)),
        source,
        expiry == null ? null : Date.from(expiry),
        "Bed time!");
  }

  private UserBanList load() throws IOException {
    UserBanList bans =
        new UserBanList(
            tempDir.resolve("banned-players.json").toFile(), new EmptyNotificationService());
    bans.load();
    return bans;
  }
}
