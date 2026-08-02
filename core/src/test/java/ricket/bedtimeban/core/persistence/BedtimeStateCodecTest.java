package ricket.bedtimeban.core.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ricket.bedtimeban.core.model.PlayerBanDurationRecord;
import ricket.bedtimeban.core.model.PlayerLocaleRecord;
import ricket.bedtimeban.core.model.PlayerTimezoneRecord;
import ricket.bedtimeban.core.model.ScheduledBanRecord;

class BedtimeStateCodecTest {
  @Test
  void roundTripsState() {
    UUID userId = UUID.randomUUID();
    BedtimeStateCodec codec = new BedtimeStateCodec();
    BedtimeState state =
        new BedtimeState(
            Map.of(userId, new PlayerTimezoneRecord(userId, ZoneId.of("America/Chicago"))),
            Map.of(userId, new PlayerLocaleRecord(userId, "en_us", "Ricket")),
            Map.of(userId, new PlayerBanDurationRecord(userId, 12)),
            Map.of(
                userId,
                new ScheduledBanRecord(
                    userId,
                    Instant.parse("2026-06-19T22:30:00Z"),
                    Instant.parse("2026-06-20T06:30:00Z"),
                    "Bedtime",
                    1)));

    BedtimeState decoded = codec.decode(codec.encode(state));

    assertEquals(state, decoded);
  }

  @Test
  void decodesLegacyStateWithoutBanDurations() {
    BedtimeStateCodec codec = new BedtimeStateCodec();

    BedtimeState decoded =
        codec.decode(
            """
                {
                  "timezones": [
                    {"playerUuid": "11111111-1111-1111-1111-111111111111", "zoneId": "UTC"}
                  ],
                  "scheduledBans": []
                }
                """);

    assertTrue(decoded.banDurations().isEmpty());
    assertEquals(1, decoded.timezones().size());
  }

  @Test
  void skipsMalformedBanDurations() {
    BedtimeStateCodec codec = new BedtimeStateCodec();
    UUID validUuid = UUID.fromString("11111111-1111-1111-1111-111111111111");

    BedtimeState decoded =
        codec.decode(
            """
                {
                  "banDurations": [
                    {"playerUuid": "11111111-1111-1111-1111-111111111111", "hours": 4},
                    {"playerUuid": "22222222-2222-2222-2222-222222222222", "hours": 3},
                    {"playerUuid": "33333333-3333-3333-3333-333333333333", "hours": 4.5},
                    {"playerUuid": "44444444-4444-4444-4444-444444444444", "hours": "8"},
                    {"playerUuid": "broken", "hours": 8}
                  ]
                }
                """);

    assertEquals(
        Map.of(validUuid, new PlayerBanDurationRecord(validUuid, 4)), decoded.banDurations());
  }

  @Test
  void skipsMalformedEntries() {
    BedtimeStateCodec codec = new BedtimeStateCodec();
    String json =
        """
            {
              "timezones": [
                {"playerUuid": "11111111-1111-1111-1111-111111111111", "zoneId": "UTC"},
                {"playerUuid": "22222222-2222-2222-2222-222222222222", "zoneId": "Nope/Bad"}
              ],
              "scheduledBans": [
                {"playerUuid": "11111111-1111-1111-1111-111111111111", "start": "2026-06-19T22:30:00Z", "end": "2026-06-20T06:30:00Z", "reason": "Bedtime", "warningsSent": 0},
                {"playerUuid": "broken", "start": "2026-06-19T22:30:00Z", "end": "2026-06-20T06:30:00Z", "reason": "Bedtime", "warningsSent": 0}
              ]
            }
            """;

    BedtimeState decoded = codec.decode(json);

    assertEquals(1, decoded.timezones().size());
    assertEquals(1, decoded.scheduledBans().size());
    assertTrue(
        decoded.timezones().containsKey(UUID.fromString("11111111-1111-1111-1111-111111111111")));
  }

  @Test
  void decodesLegacyLocaleEntriesWithoutPlayerName() {
    BedtimeStateCodec codec = new BedtimeStateCodec();
    String json =
        """
            {
              "locales": [
                {"playerUuid": "11111111-1111-1111-1111-111111111111", "locale": "en_us"}
              ]
            }
            """;

    BedtimeState decoded = codec.decode(json);

    assertEquals(
        "en_us",
        decoded.locales().get(UUID.fromString("11111111-1111-1111-1111-111111111111")).locale());
    assertEquals(
        null,
        decoded
            .locales()
            .get(UUID.fromString("11111111-1111-1111-1111-111111111111"))
            .lastKnownName());
  }
}
