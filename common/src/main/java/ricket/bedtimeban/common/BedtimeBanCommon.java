package ricket.bedtimeban.common;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import ricket.bedtimeban.common.config.WarningSoundConfig;
import ricket.bedtimeban.common.localization.BedtimeTranslator;
import ricket.bedtimeban.common.persistence.BedtimeStateStore;
import ricket.bedtimeban.common.service.BanDurationService;
import ricket.bedtimeban.common.service.BanEnforcementService;
import ricket.bedtimeban.common.service.BedtimeBanLogger;
import ricket.bedtimeban.common.service.BedtimeMessagingService;
import ricket.bedtimeban.common.service.BedtimeRepository;
import ricket.bedtimeban.common.service.BedtimeServerAccess;
import ricket.bedtimeban.common.service.LoginReminderService;
import ricket.bedtimeban.core.persistence.BedtimeStateCodec;
import ricket.bedtimeban.core.service.BedtimeDomainService;

public final class BedtimeBanCommon {
  private final BedtimeDomainService domainService;
  private final BedtimeRepository repository;
  private final BedtimeMessagingService messagingService;
  private final BanDurationService banDurationService;
  private final BanEnforcementService enforcementService;
  private final LoginReminderService loginReminderService;

  public BedtimeBanCommon(WarningSoundConfig warningSoundConfig) {
    domainService = new BedtimeDomainService(Clock.systemUTC());
    repository = new BedtimeRepository(new BedtimeStateStore(new BedtimeStateCodec()));
    messagingService =
        new BedtimeMessagingService(repository, domainService, new BedtimeTranslator());
    banDurationService = new BanDurationService(repository);
    enforcementService =
        new BanEnforcementService(
            repository, domainService, messagingService, warningSoundConfig, Clock.systemUTC());
    loginReminderService = new LoginReminderService(messagingService);
  }

  public BedtimeRepository repository() {
    return repository;
  }

  public BedtimeDomainService domainService() {
    return domainService;
  }

  public BedtimeMessagingService messagingService() {
    return messagingService;
  }

  public BanDurationService banDurationService() {
    return banDurationService;
  }

  public void initialize(Path stateFile, BedtimeServerAccess access) {
    try {
      repository.attachStore(stateFile);
    } catch (IOException e) {
      throw new IllegalStateException("Failed to initialize Bedtime Ban state store", e);
    }
    enforcementService.start(access);
  }

  public void tick(BedtimeServerAccess access, BedtimeBanLogger logger) {
    enforcementService.tick(access, logger);
  }

  public void onPlayerLogin(BedtimeServerAccess access, UUID playerUuid) {
    String locale = access.getPlayerLocale(playerUuid).orElse(null);
    String playerName = access.getPlayerName(playerUuid).orElse(null);
    if (locale != null || playerName != null) {
      try {
        messagingService.rememberPlayerMetadata(playerUuid, locale, playerName);
      } catch (IOException e) {
        throw new IllegalStateException("Failed to store player metadata", e);
      }
    }
    loginReminderService.sendReminderIfNeeded(access, playerUuid);
  }
}
