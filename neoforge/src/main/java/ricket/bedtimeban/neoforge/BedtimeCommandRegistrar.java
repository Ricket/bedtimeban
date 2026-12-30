package ricket.bedtimeban.neoforge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.lang.reflect.Field;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ricket.bedtimeban.common.service.BanDurationService;
import ricket.bedtimeban.common.service.BedtimeMessagingService;
import ricket.bedtimeban.common.service.BedtimeRepository;
import ricket.bedtimeban.core.model.BanDurationPolicy;
import ricket.bedtimeban.core.model.PlayerTimezoneRecord;
import ricket.bedtimeban.core.model.ScheduledBanRecord;
import ricket.bedtimeban.core.service.BedtimeDomainService;

public final class BedtimeCommandRegistrar {
  private static final Field COMMAND_SOURCE_FIELD = findCommandSourceField();

  private final BedtimeRepository repository;
  private final BedtimeDomainService domainService;
  private final BedtimeMessagingService messagingService;
  private final BanDurationService banDurationService;

  public BedtimeCommandRegistrar(
      BedtimeRepository repository,
      BedtimeDomainService domainService,
      BedtimeMessagingService messagingService,
      BanDurationService banDurationService) {
    this.repository = repository;
    this.domainService = domainService;
    this.messagingService = messagingService;
    this.banDurationService = banDurationService;
  }

  public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
    dispatcher.register(
        Commands.literal("bedtime")
            .executes(ctx -> executeRoot(ctx.getSource()))
            .then(
                Commands.literal("timezone")
                    .executes(ctx -> executeTimezoneGet(ctx.getSource()))
                    .then(
                        playerGreedyArgument("tz")
                            .requires(this::isRealPlayerSource)
                            .executes(
                                ctx ->
                                    executeTimezoneSetSelf(
                                        ctx.getSource(), StringArgumentType.getString(ctx, "tz"))))
                    .then(
                        adminPlayerArgument()
                            .requires(this::isServerAdminSource)
                            .suggests(this::suggestKnownPlayers)
                            .then(
                                Commands.argument("tz", StringArgumentType.greedyString())
                                    .executes(
                                        ctx ->
                                            executeTimezoneSetTarget(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "tz"))))))
            .then(
                Commands.literal("duration")
                    .executes(ctx -> executeDurationGet(ctx.getSource()))
                    .then(
                        Commands.argument(
                                "hours",
                                IntegerArgumentType.integer(
                                    BanDurationPolicy.MIN_HOURS, BanDurationPolicy.MAX_HOURS))
                            .requires(this::isRealPlayerSource)
                            .executes(
                                ctx ->
                                    executeDurationSetSelf(
                                        ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "hours"))))
                    .then(
                        adminPlayerArgument()
                            .requires(this::isServerAdminSource)
                            .suggests(this::suggestKnownPlayers)
                            .then(
                                Commands.argument(
                                        "hours",
                                        IntegerArgumentType.integer(
                                            BanDurationPolicy.MIN_HOURS,
                                            BanDurationPolicy.MAX_HOURS))
                                    .executes(
                                        ctx ->
                                            executeDurationSetTarget(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "hours"))))))
            .then(
                Commands.literal("set")
                    .then(
                        playerGreedyArgument("time")
                            .requires(this::isRealPlayerSource)
                            .executes(
                                ctx ->
                                    executeSetSelf(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "time"))))
                    .then(
                        adminPlayerArgument()
                            .requires(this::isServerAdminSource)
                            .suggests(this::suggestKnownPlayers)
                            .then(
                                Commands.argument("time", StringArgumentType.greedyString())
                                    .executes(
                                        ctx ->
                                            executeSetTarget(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "time"))))))
            .then(
                Commands.literal("cancel")
                    .requires(this::isServerAdminSource)
                    .then(
                        adminPlayerArgument()
                            .suggests(this::suggestKnownPlayers)
                            .executes(
                                ctx ->
                                    executeTargetCancel(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"))))));
  }

  private int executeRoot(CommandSourceStack source) {
    try {
      ServerPlayer player = getPlayer(source);
      if (player == null) {
        return 1;
      }
      String locale = player.clientInformation().language();
      Optional<String> reminder = messagingService.makeReminderMessage(player.getUUID(), locale);
      source.sendSystemMessage(
          Component.literal(
              reminder.orElseGet(
                  () -> messagingService.render(locale, "bedtimeban.command.root.none"))));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime", e);
    }
  }

  private int executeTimezoneGet(CommandSourceStack source) {
    try {
      ServerPlayer player = getPlayer(source);
      if (player == null) {
        return 1;
      }
      String locale = player.clientInformation().language();
      PlayerTimezoneRecord timezone = repository.getTimezone(player.getUUID());
      if (timezone == null) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.timezone.get.none")));
      } else {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale,
                    "bedtimeban.command.timezone.get.success",
                    messagingService.formatTimezoneDisplay(timezone.zoneId(), locale))));
      }
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime timezone", e);
    }
  }

  private int executeTimezoneSetSelf(CommandSourceStack source, String userInputTimezone) {
    try {
      ServerPlayer player = getPlayer(source);
      if (player == null) {
        return 1;
      }
      String locale = player.clientInformation().language();
      if (repository.hasScheduledBan(player.getUUID())) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.timezone.set.blocked")));
        return 1;
      }

      Optional<ZoneId> timezone = domainService.parseZoneId(userInputTimezone);
      if (timezone.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.timezone.set.invalid")));
        return 1;
      }

      repository.putTimezone(new PlayerTimezoneRecord(player.getUUID(), timezone.get()));
      source.sendSystemMessage(
          Component.literal(
              messagingService.render(
                  locale,
                  "bedtimeban.command.timezone.set.success",
                  messagingService.formatTimezoneDisplay(timezone.get(), locale))));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime timezone <tz>", e);
    }
  }

  private int executeTimezoneSetTarget(
      CommandSourceStack source, String userInputTarget, String userInputTimezone) {
    try {
      String locale = sourceLocale(source);
      Optional<UUID> targetUuid = resolveKnownTargetUuid(source, userInputTarget);
      if (targetUuid.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.target.unknown", userInputTarget)));
        return 1;
      }

      if (repository.hasScheduledBan(targetUuid.get())) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale,
                    "bedtimeban.command.admin.timezone.blocked",
                    targetDisplayName(source, targetUuid.get(), userInputTarget))));
        return 1;
      }

      Optional<ZoneId> timezone = domainService.parseZoneId(userInputTimezone);
      if (timezone.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.admin.timezone.invalid")));
        return 1;
      }

      repository.putTimezone(new PlayerTimezoneRecord(targetUuid.get(), timezone.get()));
      source.sendSystemMessage(
          Component.literal(
              messagingService.render(
                  locale,
                  "bedtimeban.command.admin.timezone.success",
                  targetDisplayName(source, targetUuid.get(), userInputTarget),
                  messagingService.formatTimezoneDisplay(timezone.get(), locale))));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime timezone <player> <tz>", e);
    }
  }

  private int executeSetSelf(CommandSourceStack source, String userInputTime) {
    try {
      ServerPlayer player = getPlayer(source);
      if (player == null) {
        return 1;
      }
      String locale = player.clientInformation().language();
      Optional<LocalTime> bedtime = domainService.parseBedtime(userInputTime);
      if (bedtime.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.set.invalid_time")));
        return 1;
      }

      PlayerTimezoneRecord timezone = repository.getTimezone(player.getUUID());
      if (timezone == null) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.set.no_timezone")));
        return 1;
      }

      ScheduledBanRecord existing = repository.getScheduledBan(player.getUUID());
      int durationHours = banDurationService.getHours(player.getUUID());
      BedtimeDomainService.ScheduleBedtimeResult result =
          domainService.scheduleOrUpdateBan(
              player.getUUID(), timezone.zoneId(), bedtime.get(), durationHours, existing);

      if (result.status() == BedtimeDomainService.ScheduleBedtimeStatus.REJECTED_LATER_FOR_PLAYER
          || result.status() == BedtimeDomainService.ScheduleBedtimeStatus.REJECTED_ACTIVE) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.set.already_set")));
        return 1;
      }

      if (result.status() == BedtimeDomainService.ScheduleBedtimeStatus.REJECTED_PAST) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.set.already_set")));
        return 1;
      }

      if (result.status() == BedtimeDomainService.ScheduleBedtimeStatus.UNCHANGED) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.renderSetSameTime(result.scheduled(), durationHours, locale)));
        return 0;
      }

      repository.putScheduledBan(result.record());
      source.sendSystemMessage(
          Component.literal(
              messagingService.renderSetSuccess(result.scheduled(), durationHours, locale)));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime set <time>", e);
    }
  }

  private int executeSetTarget(
      CommandSourceStack source, String userInputTarget, String userInputTime) {
    try {
      String locale = sourceLocale(source);
      Optional<LocalTime> bedtime = domainService.parseBedtime(userInputTime);
      if (bedtime.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(locale, "bedtimeban.command.admin.set.invalid_time")));
        return 1;
      }

      Optional<UUID> targetUuid = resolveKnownTargetUuid(source, userInputTarget);
      if (targetUuid.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.target.unknown", userInputTarget)));
        return 1;
      }

      String targetName = targetDisplayName(source, targetUuid.get(), userInputTarget);
      PlayerTimezoneRecord timezone = repository.getTimezone(targetUuid.get());
      if (timezone == null) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.set.no_timezone", targetName)));
        return 1;
      }

      ScheduledBanRecord existing = repository.getScheduledBan(targetUuid.get());
      int durationHours = banDurationService.getHours(targetUuid.get());
      BedtimeDomainService.ScheduleBedtimeResult result =
          domainService.scheduleOrAdminUpdateBan(
              targetUuid.get(), timezone.zoneId(), bedtime.get(), durationHours, existing);

      if (result.status() == BedtimeDomainService.ScheduleBedtimeStatus.REJECTED_ACTIVE) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.set.rejected_active", targetName)));
        return 1;
      }

      if (result.status() == BedtimeDomainService.ScheduleBedtimeStatus.REJECTED_PAST) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.set.rejected_past", targetName)));
        return 1;
      }

      if (result.status() == BedtimeDomainService.ScheduleBedtimeStatus.UNCHANGED) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.renderAdminSetSameTime(
                    targetName, result.scheduled(), durationHours, locale)));
        return 0;
      }

      repository.putScheduledBan(result.record());
      source.sendSystemMessage(
          Component.literal(
              messagingService.renderAdminSetSuccess(
                  targetName, result.scheduled(), durationHours, locale)));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime set <player> <time>", e);
    }
  }

  private int executeDurationGet(CommandSourceStack source) {
    try {
      ServerPlayer player = getPlayer(source);
      if (player == null) {
        return 1;
      }
      source.sendSystemMessage(
          Component.literal(
              messagingService.render(
                  player.getLanguage(),
                  "bedtimeban.command.duration.get.success",
                  banDurationService.getHours(player.getUUID()))));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime duration", e);
    }
  }

  private int executeDurationSetSelf(CommandSourceStack source, int hours) {
    try {
      ServerPlayer player = getPlayer(source);
      if (player == null) {
        return 1;
      }
      banDurationService.setHours(player.getUUID(), hours);
      source.sendSystemMessage(
          Component.literal(
              messagingService.render(
                  player.getLanguage(), "bedtimeban.command.duration.set.success", hours)));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime duration <hours>", e);
    }
  }

  private int executeDurationSetTarget(
      CommandSourceStack source, String userInputTarget, int hours) {
    try {
      String locale = sourceLocale(source);
      Optional<UUID> targetUuid = resolveKnownTargetUuid(source, userInputTarget);
      if (targetUuid.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.target.unknown", userInputTarget)));
        return 1;
      }

      String targetName = targetDisplayName(source, targetUuid.get(), userInputTarget);
      banDurationService.setHours(targetUuid.get(), hours);
      source.sendSystemMessage(
          Component.literal(
              messagingService.render(
                  locale, "bedtimeban.command.admin.duration.success", targetName, hours)));
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime duration <player> <hours>", e);
    }
  }

  private int executeTargetCancel(CommandSourceStack source, String userInputTarget) {
    try {
      String locale = sourceLocale(source);
      ServerBanAccess access = new ServerBanAccess(source.getServer());
      Optional<UUID> uuid = resolveKnownTargetUuid(source, userInputTarget);
      if (uuid.isEmpty()) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.target.unknown", userInputTarget)));
        return 1;
      }

      String targetName = targetDisplayName(source, uuid.get(), userInputTarget);
      access.cancelBedtimeBan(repository.getScheduledBan(uuid.get()), targetName);
      if (repository.removeScheduledBan(uuid.get())) {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.cancel.success", targetName)));
      } else {
        source.sendSystemMessage(
            Component.literal(
                messagingService.render(
                    locale, "bedtimeban.command.admin.cancel.none", targetName)));
      }
      return 0;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to execute /bedtime cancel <player>", e);
    }
  }

  private ServerPlayer getPlayer(CommandSourceStack source) {
    return source.getEntity() instanceof ServerPlayer player ? player : null;
  }

  private boolean isRealPlayerSource(CommandSourceStack source) {
    return getPlayer(source) != null;
  }

  private boolean isServerAdminSource(CommandSourceStack source) {
    if (source.getEntity() != null || !ServerBanAccess.hasOwnerPermission(source)) {
      return false;
    }

    Object rawSource = rawCommandSource(source);
    if (rawSource == null) {
      return false;
    }

    return rawSource instanceof MinecraftServer
        || "net.minecraft.server.rcon.RconConsoleSource".equals(rawSource.getClass().getName());
  }

  private Object rawCommandSource(CommandSourceStack source) {
    if (COMMAND_SOURCE_FIELD == null) {
      return null;
    }
    try {
      return COMMAND_SOURCE_FIELD.get(source);
    } catch (IllegalAccessException e) {
      return null;
    }
  }

  private Optional<UUID> resolveKnownTargetUuid(CommandSourceStack source, String input) {
    try {
      UUID uuid = UUID.fromString(input);
      if (repository.isKnownPlayerUuid(uuid)
          || source.getServer().getPlayerList().getPlayer(uuid) != null) {
        return Optional.of(uuid);
      }
    } catch (IllegalArgumentException ignored) {
    }

    ServerBanAccess access = new ServerBanAccess(source.getServer());
    Optional<UUID> onlineUuid = access.resolveOnlinePlayerUuid(input);
    if (onlineUuid.isPresent()) {
      return onlineUuid;
    }

    return repository.findKnownPlayerUuidByName(input);
  }

  private String targetDisplayName(CommandSourceStack source, UUID uuid, String fallback) {
    return repository.getLocale(uuid) != null && repository.getLocale(uuid).lastKnownName() != null
        ? repository.getLocale(uuid).lastKnownName()
        : new ServerBanAccess(source.getServer()).getPlayerName(uuid).orElse(fallback);
  }

  private CompletableFuture<Suggestions> suggestKnownPlayers(
      CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
    Map<String, String> suggestions = new LinkedHashMap<>();
    addSuggestions(suggestions, repository.getKnownPlayerNames());
    addSuggestions(
        suggestions,
        new ServerBanAccess(context.getSource().getServer()).getWhitelistedPlayerNames());
    addSuggestions(
        suggestions, new ServerBanAccess(context.getSource().getServer()).getOnlinePlayerNames());
    return SharedSuggestionProvider.suggest(suggestions.values(), builder);
  }

  private void addSuggestions(Map<String, String> suggestions, Iterable<String> names) {
    for (String name : names) {
      if (name != null && !name.isBlank()) {
        suggestions.putIfAbsent(name.toLowerCase(java.util.Locale.ROOT), name);
      }
    }
  }

  private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String>
      adminPlayerArgument() {
    return Commands.argument("player", StringArgumentType.word());
  }

  private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String>
      playerGreedyArgument(String name) {
    return Commands.argument(name, StringArgumentType.greedyString());
  }

  private static Field findCommandSourceField() {
    // Field names are obfuscated in production jars, but the CommandSource type is stable.
    for (Field field : CommandSourceStack.class.getDeclaredFields()) {
      if (field.getType() == CommandSource.class) {
        field.setAccessible(true);
        return field;
      }
    }
    return null;
  }

  private String sourceLocale(CommandSourceStack source) {
    return source.getEntity() instanceof ServerPlayer player
        ? player.clientInformation().language()
        : null;
  }
}
