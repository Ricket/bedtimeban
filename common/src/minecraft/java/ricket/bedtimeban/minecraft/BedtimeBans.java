package ricket.bedtimeban.minecraft;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import net.minecraft.server.players.UserBanList;
import net.minecraft.server.players.UserBanListEntry;
import ricket.bedtimeban.core.model.ScheduledBanRecord;

/** Operations on the dedicated server's live ban list, always on the server thread. */
public final class BedtimeBans {
  private static final String SOURCE = "BedtimeBan";

  private BedtimeBans() {}

  static boolean addIfAbsent(
      UserBanList bans, UUID playerUuid, String name, Instant start, Instant end, String reason) {
    var user = BanProfile.of(playerUuid, name);
    // isBanned is a cheap membership test. Only get checks whether that entry is still active.
    if (bans.isBanned(user) && bans.get(user) != null) {
      return false;
    }
    bans.add(new UserBanListEntry(user, Date.from(start), SOURCE, Date.from(end), reason));
    return true;
  }

  static void cancel(UserBanList bans, ScheduledBanRecord schedule, String name) {
    if (schedule == null || schedule.start() != null || schedule.end() == null) {
      return;
    }
    // Minecraft keys bans by UUID, even when the profile cache has forgotten this player.
    var user = BanProfile.of(schedule.playerUuid(), name);
    UserBanListEntry entry = bans.get(user);
    if (entry != null
        && isBedtimeBan(entry)
        && schedule.end().equals(entry.getExpires().toInstant())) {
      bans.remove(user);
    }
  }

  private static boolean isBedtimeBan(UserBanListEntry entry) {
    return SOURCE.equals(entry.getSource()) && entry.getExpires() != null;
  }

  /** Purge expired bedtime bans, including old entries with no corresponding schedule. */
  static Instant removeExpired(UserBanList bans, Instant now) {
    Instant next = Instant.MAX;
    boolean changed = false;
    // getEntries is the live values view on all supported versions. Like vanilla's removeExpired,
    // remove in one pass, then persist the whole batch in a single write.
    var entries = bans.getEntries().iterator();
    while (entries.hasNext()) {
      UserBanListEntry entry = entries.next();
      if (!isBedtimeBan(entry)) {
        continue;
      }
      Instant end = entry.getExpires().toInstant();
      if (!end.isAfter(now)) {
        entries.remove();
        changed = true;
      } else if (end.isBefore(next)) {
        next = end;
      }
    }
    if (changed) {
      save(bans);
    }
    return next;
  }

  public static void save(UserBanList bans) {
    try {
      bans.save();
    } catch (IOException e) {
      LogUtils.getLogger().warn("Could not save expired player ban cleanup", e);
    }
  }
}
