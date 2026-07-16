package ricket.bedtimeban.core.model;

import java.util.UUID;

public record PlayerLocaleRecord(UUID playerUuid, String locale, String lastKnownName) {
}
