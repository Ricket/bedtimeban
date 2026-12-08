package ricket.bedtimeban.common.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import ricket.bedtimeban.common.persistence.BedtimeStateStore;
import ricket.bedtimeban.core.model.BanDurationPolicy;
import ricket.bedtimeban.core.model.PlayerBanDurationRecord;
import ricket.bedtimeban.core.model.PlayerLocaleRecord;
import ricket.bedtimeban.core.model.PlayerTimezoneRecord;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.persistence.BedtimeState;

public final class BedtimeRepository {
  private final BedtimeStateStore store;
  private final Map<UUID, PlayerTimezoneRecord> timezones = new ConcurrentHashMap<>();
  private final Map<UUID, PlayerLocaleRecord> locales = new ConcurrentHashMap<>();
  private final Map<UUID, PlayerBanDurationRecord> banDurations = new ConcurrentHashMap<>();
  private final Map<UUID, ScheduledBanRecord> scheduledBans = new ConcurrentHashMap<>();

  public BedtimeRepository(BedtimeStateStore store) {
    this.store = store;
  }

  public synchronized void attachStore(Path stateFile) throws IOException {
    store.setStateFile(stateFile);
    BedtimeState state = store.load();
    timezones.clear();
    timezones.putAll(state.timezones());
    locales.clear();
    locales.putAll(state.locales());
    banDurations.clear();
    banDurations.putAll(state.banDurations());
    scheduledBans.clear();
    scheduledBans.putAll(state.scheduledBans());
  }

  public PlayerTimezoneRecord getTimezone(UUID playerUuid) {
    return timezones.get(playerUuid);
  }

  public synchronized void putTimezone(PlayerTimezoneRecord timezoneRecord) throws IOException {
    timezones.put(timezoneRecord.playerUuid(), timezoneRecord);
    save();
  }

  public PlayerLocaleRecord getLocale(UUID playerUuid) {
    return locales.get(playerUuid);
  }

  public PlayerBanDurationRecord getBanDuration(UUID playerUuid) {
    return banDurations.get(playerUuid);
  }

  public int getBanDurationHours(UUID playerUuid) {
    PlayerBanDurationRecord record = getBanDuration(playerUuid);
    return record == null ? BanDurationPolicy.DEFAULT_HOURS : record.hours();
  }

  public synchronized void putBanDuration(
      PlayerBanDurationRecord durationRecord, Optional<ScheduledBanRecord> updatedScheduledBan)
      throws IOException {
    banDurations.put(durationRecord.playerUuid(), durationRecord);
    updatedScheduledBan.ifPresent(record -> scheduledBans.put(record.playerUuid(), record));
    save();
  }

  public synchronized void putLocale(PlayerLocaleRecord localeRecord) throws IOException {
    locales.put(localeRecord.playerUuid(), localeRecord);
    save();
  }

  public Optional<UUID> findKnownPlayerUuidByName(String name) {
    if (name == null || name.isBlank()) {
      return Optional.empty();
    }

    String target = name.trim();
    return locales.values().stream()
        .filter(
            record ->
                record.lastKnownName() != null && record.lastKnownName().equalsIgnoreCase(target))
        .map(PlayerLocaleRecord::playerUuid)
        .findFirst();
  }

  public boolean isKnownPlayerUuid(UUID playerUuid) {
    return locales.containsKey(playerUuid)
        || timezones.containsKey(playerUuid)
        || banDurations.containsKey(playerUuid)
        || scheduledBans.containsKey(playerUuid);
  }

  public Set<String> getKnownPlayerNames() {
    Set<String> names = new LinkedHashSet<>();
    for (PlayerLocaleRecord record : locales.values()) {
      if (record.lastKnownName() != null && !record.lastKnownName().isBlank()) {
        names.add(record.lastKnownName());
      }
    }
    return Set.copyOf(names);
  }

  public ScheduledBanRecord getScheduledBan(UUID playerUuid) {
    return scheduledBans.get(playerUuid);
  }

  public boolean hasScheduledBan(UUID playerUuid) {
    return scheduledBans.containsKey(playerUuid);
  }

  public synchronized void putScheduledBan(ScheduledBanRecord scheduledBanRecord)
      throws IOException {
    scheduledBans.put(scheduledBanRecord.playerUuid(), scheduledBanRecord);
    save();
  }

  public synchronized boolean removeScheduledBan(UUID playerUuid) throws IOException {
    ScheduledBanRecord removed = scheduledBans.remove(playerUuid);
    if (removed == null) {
      return false;
    }
    save();
    return true;
  }

  public Map<UUID, ScheduledBanRecord> getScheduledBans() {
    return Map.copyOf(scheduledBans);
  }

  public synchronized BedtimeState snapshot() {
    return new BedtimeState(timezones, locales, banDurations, scheduledBans);
  }

  private void save() throws IOException {
    store.save(snapshot());
  }
}
