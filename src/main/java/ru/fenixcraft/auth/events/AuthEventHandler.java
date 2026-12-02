package ru.fenixcraft.auth.events;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import ru.fenixcraft.auth.FenixAuthMod;
import ru.fenixcraft.auth.elyby.ElyByVerifier;
import ru.fenixcraft.auth.net.ElyHandshakeNetwork;
import ru.fenixcraft.auth.storage.AccountStorage;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AuthEventHandler {
    private static final Set<String> ALLOWED_COMMANDS = Set.of("login", "l", "register", "reg", "2fa");
    private static final long MOVE_PROMPT_COOLDOWN_MS = 2000L;
    private static final long ELY_HANDSHAKE_TIMEOUT_MS = 15000L;
    private final Map<UUID, Long> lastMovePromptTime = new ConcurrentHashMap<>();

    @SubscribeEvent
    public void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        String name = player.getScoreboardName();
        String ip = player.getIpAddress();

        // 1. Проверка временного бана IP
        if (FenixAuthMod.SESSION_MANAGER.isTempBanned(ip)) {
            long mins = FenixAuthMod.SESSION_MANAGER.getTempBanRemainingMinutes(ip);
            player.connection.disconnect(Component.literal(
                    "[FenixAuth] Ваш IP временно заблокирован за подбор пароля. Повторите через " + mins + " мин."));
            return;
        }

        // 2. Проверка длины и символов ника
        if (name.length() < FenixAuthMod.CONFIG.minNicknameLength
                || name.length() > FenixAuthMod.CONFIG.maxNicknameLength
                || !name.matches(FenixAuthMod.CONFIG.allowedNicknameCharacters)) {
            player.connection.disconnect(Component.literal(
                    "[FenixAuth] Недопустимый никнейм. Разрешены символы "
                            + FenixAuthMod.CONFIG.allowedNicknameCharacters
                            + " (длина " + FenixAuthMod.CONFIG.minNicknameLength
                            + "-" + FenixAuthMod.CONFIG.maxNicknameLength + ")."));
            return;
        }

        // 3. Проверка регистра ника (preventOtherCase)
        AccountStorage.AccountData existing = FenixAuthMod.STORAGE.get(name);
        if (FenixAuthMod.CONFIG.preventOtherCase && existing != null && !existing.username.equals(name)) {
            player.connection.disconnect(Component.literal(
                    "[FenixAuth] Этот аккаунт зарегистрирован как '" + existing.username
                            + "'. Войдите с точным регистром букв."));
            return;
        }

        // 4. Лимит одновременных онлайн-входов с одного IP (maxLoginPerIp)
        if (FenixAuthMod.CONFIG.maxLoginPerIp > 0) {
            long onlineSameIp = player.server.getPlayerList().getPlayers().stream()
                    .filter(p -> !p.getUUID().equals(player.getUUID()) && ip.equals(p.getIpAddress()))
                    .count();
            if (onlineSameIp >= FenixAuthMod.CONFIG.maxLoginPerIp) {
                player.connection.disconnect(Component.literal(
                        "[FenixAuth] Превышен лимит одновременных подключений с вашего IP ("
                                + FenixAuthMod.CONFIG.maxLoginPerIp + ")."));
                return;
            }
        }

        FenixAuthMod.SESSION_MANAGER.freeze(player);
        FenixAuthMod.SESSION_MANAGER.clearAuthTitle(player);

        // 5. Если включена проверка Ely.by и у клиента установлен мод — шлём challenge
        if (FenixAuthMod.CONFIG.elyByAutoLogin) {
            boolean hasChannel = player.connection.hasChannel(ElyHandshakeNetwork.ElyChallengePayload.TYPE);
            if (hasChannel) {
                String serverId = ElyByVerifier.generateServerId();
                FenixAuthMod.SESSION_MANAGER.setPendingElyCheck(player.getUUID(), true);
                FenixAuthMod.SESSION_MANAGER.setElyChallenge(player.getUUID(), serverId);
                FenixAuthMod.LOGGER.info("FenixAuth [Server]: Sending Ely.by challenge to {}", name);
                PacketDistributor.sendToPlayer(player, new ElyHandshakeNetwork.ElyChallengePayload(serverId));
                return;
            } else {
                FenixAuthMod.LOGGER.info("FenixAuth [Server]: Client {} does not have FenixAuth mod installed (no Ely channel), using password auth.", name);
            }
        }

        // Иначе сразу запускаем стандартную авторизацию для пираток
        beginPirateAuthFlow(player);
    }

    public static void handleElyResponse(ServerPlayer player, boolean joined) {
        if (player.hasDisconnected()) return;
        if (FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) return;

        String serverId = FenixAuthMod.SESSION_MANAGER.consumeElyChallenge(player.getUUID());
        if (serverId == null) return;

        boolean wasPending = FenixAuthMod.SESSION_MANAGER.isPendingElyCheck(player.getUUID());

        if (!joined) {
            FenixAuthMod.LOGGER.info("FenixAuth [Server]: Client {} reported Ely.by join=false, falling back to password auth.", player.getScoreboardName());
            FenixAuthMod.SESSION_MANAGER.setPendingElyCheck(player.getUUID(), false);
            if (wasPending) {
                beginPirateAuthFlow(player);
            }
            return;
        }

        String name = player.getScoreboardName();
        String ip = player.getIpAddress();

        ElyByVerifier.verifyHasJoined(name, serverId).thenAccept(valid -> {
            player.server.execute(() -> {
                if (player.hasDisconnected()) return;
                if (FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) return;

                boolean stillPending = FenixAuthMod.SESSION_MANAGER.isPendingElyCheck(player.getUUID());
                FenixAuthMod.SESSION_MANAGER.setPendingElyCheck(player.getUUID(), false);

                if (valid) {
                    FenixAuthMod.SESSION_MANAGER.authenticate(player, ip, false, true);
                    if (!FenixAuthMod.CONFIG.elyBySilentLogin) {
                        player.sendSystemMessage(Component.literal("[FenixAuth] Успешный вход через Ely.by!")
                                .withStyle(ChatFormatting.GREEN));
                    }
                    FenixAuthMod.AUTH_LOGGER.log("ELYBY_LOGIN", name + " (" + ip + ")");
                } else {
                    FenixAuthMod.LOGGER.warn("FenixAuth [Server]: Ely.by hasJoined returned false for {}, falling back to password auth.", name);
                    if (stillPending) {
                        beginPirateAuthFlow(player);
                    }
                }
            });
        });
    }

    private static void beginPirateAuthFlow(ServerPlayer player) {
        String name = player.getScoreboardName();
        String ip = player.getIpAddress();

        // Проверка активной сессии для пираток
        if (FenixAuthMod.SESSION_MANAGER.hasValidSession(name, ip)) {
            FenixAuthMod.SESSION_MANAGER.authenticate(player, ip, true, false);
            player.sendSystemMessage(Component.literal("[FenixAuth] Сессия восстановлена автоматически.")
                    .withStyle(ChatFormatting.GREEN));
            FenixAuthMod.AUTH_LOGGER.log("SESSION_RESUME", name + " (" + ip + ")");
            return;
        }

        boolean isRegistered = FenixAuthMod.STORAGE.isRegistered(name);
        if (!isRegistered && FenixAuthMod.CONFIG.kickNonRegistered) {
            player.connection.disconnect(Component.literal(
                    "[FenixAuth] Регистрация на сервере закрыта. Доступ только для зарегистрированных игроков."));
            return;
        }

        FenixAuthMod.SESSION_MANAGER.applyUnAuthedRestrictions(player);
        FenixAuthMod.SESSION_MANAGER.sendAuthTitle(player, isRegistered);
        sendChatPrompt(player);
    }

    @SubscribeEvent
    public void onPlayerQuit(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FenixAuthMod.SESSION_MANAGER.saveQuitLocation(player);
        }
        lastMovePromptTime.remove(event.getEntity().getUUID());
        FenixAuthMod.SESSION_MANAGER.onDisconnect(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) return;

        // Если клиент не ответил на Ely.by challenge за 15 сек — переходим к пиратской авторизации,
        // но serverId НЕ удаляем: если клиент ответит чуть позже (после долгой загрузки шейдеров),
        // сервер всё равно примет ответ, снимет заморозку и очистит Title.
        if (FenixAuthMod.SESSION_MANAGER.isPendingElyCheck(player.getUUID())) {
            Long joinedAt = FenixAuthMod.SESSION_MANAGER.getJoinTimestamp(player.getUUID());
            if (joinedAt != null && (System.currentTimeMillis() - joinedAt) > ELY_HANDSHAKE_TIMEOUT_MS) {
                FenixAuthMod.LOGGER.info("FenixAuth [Server]: Ely.by handshake timeout (15s) for {}, showing auth prompt while still accepting late response.", player.getScoreboardName());
                FenixAuthMod.SESSION_MANAGER.setPendingElyCheck(player.getUUID(), false);
                beginPirateAuthFlow(player);
            }
            return;
        }

        // Проверка таймаута авторизации
        if (FenixAuthMod.CONFIG.authTimeoutSeconds > 0) {
            Long joinedAt = FenixAuthMod.SESSION_MANAGER.getJoinTimestamp(player.getUUID());
            if (joinedAt != null && (System.currentTimeMillis() - joinedAt) > FenixAuthMod.CONFIG.authTimeoutSeconds * 1000L) {
                player.connection.disconnect(Component.literal(
                        "[FenixAuth] Время на авторизацию истекло (" + FenixAuthMod.CONFIG.authTimeoutSeconds + " сек.)."));
                return;
            }
        }

        // Блокировка движения: при попытке сдвинуться возвращаем назад и шлём напоминание (не чаще раза в 2 сек.)
        if (!FenixAuthMod.CONFIG.allowMovement) {
            Vec3 frozen = FenixAuthMod.SESSION_MANAGER.getFrozenPosition(player.getUUID());
            if (frozen != null && player.position().distanceToSqr(frozen) > 0.05) {
                player.teleportTo(frozen.x, frozen.y, frozen.z);
                long now = System.currentTimeMillis();
                Long last = lastMovePromptTime.get(player.getUUID());
                if (last == null || (now - last) >= MOVE_PROMPT_COOLDOWN_MS) {
                    lastMovePromptTime.put(player.getUUID(), now);
                    sendChatPrompt(player);
                }
            }
        }

        // Обновляем только Title по центру экрана (без спама в чат)
        if (FenixAuthMod.CONFIG.showTitle && player.tickCount % 100 == 0) {
            if (!FenixAuthMod.SESSION_MANAGER.isAwaitingTotp(player.getUUID())) {
                boolean isRegistered = FenixAuthMod.STORAGE.isRegistered(player.getScoreboardName());
                FenixAuthMod.SESSION_MANAGER.sendAuthTitle(player, isRegistered);
            }
        }
    }

    private static void sendChatPrompt(ServerPlayer player) {
        if (FenixAuthMod.SESSION_MANAGER.isAwaitingTotp(player.getUUID())) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Введите код 2FA: /2fa <код>")
                    .withStyle(ChatFormatting.GOLD));
            return;
        }
        boolean isRegistered = FenixAuthMod.STORAGE.isRegistered(player.getScoreboardName());
        if (isRegistered) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Войдите: /login <пароль>")
                    .withStyle(ChatFormatting.YELLOW));
        } else {
            String cmd = FenixAuthMod.CONFIG.requirePasswordConfirmation
                    ? "/register <пароль> <повтор_пароля>"
                    : "/register <пароль>";
            player.sendSystemMessage(Component.literal("[FenixAuth] Зарегистрируйтесь: " + cmd)
                    .withStyle(ChatFormatting.AQUA));
        }
    }

    @SubscribeEvent
    public void onChat(ServerChatEvent event) {
        if (FenixAuthMod.CONFIG.allowChat) return;
        ServerPlayer player = event.getPlayer();
        if (!FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) {
            event.setCanceled(true);
            sendChatPrompt(player);
        }
    }

    @SubscribeEvent
    public void onCommand(CommandEvent event) {
        if (!(event.getParseResults().getContext().getSource().getEntity() instanceof ServerPlayer player)) return;
        if (FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) return;

        String raw = event.getParseResults().getReader().getString().trim();
        if (raw.startsWith("/")) raw = raw.substring(1);
        String root = raw.split("\\s+")[0].toLowerCase();

        if (!ALLOWED_COMMANDS.contains(root)) {
            event.setCanceled(true);
            sendChatPrompt(player);
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer p && !FenixAuthMod.SESSION_MANAGER.isAuthenticated(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onInteract(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer p && !FenixAuthMod.SESSION_MANAGER.isAuthenticated(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onItemToss(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer p && !FenixAuthMod.SESSION_MANAGER.isAuthenticated(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !FenixAuthMod.SESSION_MANAGER.isAuthenticated(p.getUUID())) {
            event.setCanceled(true);
        }
    }
}
