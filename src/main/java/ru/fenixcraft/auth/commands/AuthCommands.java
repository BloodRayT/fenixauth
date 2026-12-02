package ru.fenixcraft.auth.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import ru.fenixcraft.auth.FenixAuthMod;
import ru.fenixcraft.auth.permissions.AuthPermissions;
import ru.fenixcraft.auth.security.PasswordHasher;
import ru.fenixcraft.auth.security.TotpManager;
import ru.fenixcraft.auth.storage.AccountStorage;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public class AuthCommands {

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();

        // /register <пароль> <повтор_пароля>
        var registerCmd = Commands.literal("register")
                .requires(AuthPermissions::hasUse)
                .then(Commands.argument("пароль", StringArgumentType.word())
                        .executes(ctx -> handleRegister(
                                ctx.getSource(),
                                StringArgumentType.getString(ctx, "пароль"),
                                null))
                        .then(Commands.argument("повтор_пароля", StringArgumentType.word())
                                .executes(ctx -> handleRegister(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "пароль"),
                                        StringArgumentType.getString(ctx, "повтор_пароля")))));
        var regNode = d.register(registerCmd);
        d.register(Commands.literal("reg").requires(AuthPermissions::hasUse).redirect(regNode));

        // /login <пароль>
        var loginCmd = Commands.literal("login")
                .requires(AuthPermissions::hasUse)
                .then(Commands.argument("пароль", StringArgumentType.word())
                        .executes(ctx -> handleLogin(
                                ctx.getSource(),
                                StringArgumentType.getString(ctx, "пароль"))));
        var loginNode = d.register(loginCmd);
        d.register(Commands.literal("l").requires(AuthPermissions::hasUse).redirect(loginNode));

        // /logout
        d.register(Commands.literal("logout")
                .requires(AuthPermissions::hasUse)
                .executes(ctx -> handleLogout(ctx.getSource())));

        // /changepassword <старый_пароль> <новый_пароль>
        d.register(Commands.literal("changepassword")
                .requires(AuthPermissions::hasUse)
                .then(Commands.argument("старый_пароль", StringArgumentType.word())
                        .then(Commands.argument("новый_пароль", StringArgumentType.word())
                                .executes(ctx -> handleChangePassword(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "старый_пароль"),
                                        StringArgumentType.getString(ctx, "новый_пароль"))))));

        // /unregister <пароль>
        d.register(Commands.literal("unregister")
                .requires(AuthPermissions::hasUse)
                .then(Commands.argument("пароль", StringArgumentType.word())
                        .executes(ctx -> handleUnregister(
                                ctx.getSource(),
                                StringArgumentType.getString(ctx, "пароль")))));

        // /2fa add | /2fa confirm <код> | /2fa <код>
        d.register(Commands.literal("2fa")
                .requires(AuthPermissions::hasUse)
                .then(Commands.literal("add").executes(ctx -> handle2faAdd(ctx.getSource())))
                .then(Commands.literal("confirm")
                        .then(Commands.argument("код", StringArgumentType.word())
                                .executes(ctx -> handle2faConfirm(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "код")))))
                .then(Commands.argument("код", StringArgumentType.word())
                        .executes(ctx -> handle2faVerifyLogin(
                                ctx.getSource(),
                                StringArgumentType.getString(ctx, "код")))));

        // Админ-команды /fenixauth ... (требуется право fenixauth.admin или OP 4)
        d.register(Commands.literal("fenixauth")
                .requires(AuthPermissions::hasAdmin)
                .then(Commands.literal("register")
                        .then(Commands.argument("игрок", StringArgumentType.word())
                                .then(Commands.argument("пароль", StringArgumentType.word())
                                        .executes(ctx -> adminRegister(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "игрок"),
                                                StringArgumentType.getString(ctx, "пароль"))))))
                .then(Commands.literal("unregister")
                        .then(Commands.argument("игрок", StringArgumentType.word())
                                .executes(ctx -> adminUnregister(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "игрок")))))
                .then(Commands.literal("changepassword")
                        .then(Commands.argument("игрок", StringArgumentType.word())
                                .then(Commands.argument("новый_пароль", StringArgumentType.word())
                                        .executes(ctx -> adminChangePassword(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "игрок"),
                                                StringArgumentType.getString(ctx, "новый_пароль"))))))
                .then(Commands.literal("accounts")
                        .then(Commands.argument("цель", StringArgumentType.word())
                                .executes(ctx -> adminAccounts(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "цель")))))
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            FenixAuthMod.reloadAll();
                            ctx.getSource().sendSuccess(() -> Component.literal("[FenixAuth] Конфиг config.yml и база перезагружены.")
                                    .withStyle(ChatFormatting.GREEN), true);
                            return 1;
                        })));
    }

    private int handleRegister(CommandSourceStack src, String pass, String confirm) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        String name = player.getScoreboardName();
        String ip = player.getIpAddress();

        if (!FenixAuthMod.CONFIG.registrationEnabled) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Регистрация на сервере временно отключена.")
                    .withStyle(ChatFormatting.RED));
            return 0;
        }
        if (FenixAuthMod.STORAGE.isRegistered(name)) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Вы уже зарегистрированы! Используйте /login <пароль>.")
                    .withStyle(ChatFormatting.RED));
            return 0;
        }

        // Обязательное подтверждение пароля (если включено в конфиге)
        if (FenixAuthMod.CONFIG.requirePasswordConfirmation) {
            if (confirm == null || confirm.isEmpty()) {
                player.sendSystemMessage(Component.literal("[FenixAuth] Подтвердите пароль! Введите: /register <пароль> <повтор_пароля>")
                        .withStyle(ChatFormatting.RED));
                return 0;
            }
            if (!pass.equals(confirm)) {
                player.sendSystemMessage(Component.literal("[FenixAuth] Пароли не совпадают! Попробуйте снова.")
                        .withStyle(ChatFormatting.RED));
                return 0;
            }
        } else if (confirm != null && !pass.equals(confirm)) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Пароли не совпадают!")
                    .withStyle(ChatFormatting.RED));
            return 0;
        }

        // Проверка лимита регистраций на IP (maxRegPerIp)
        if (FenixAuthMod.CONFIG.maxRegPerIp > 0) {
            long count = FenixAuthMod.STORAGE.countRegisteredByIp(ip);
            if (count >= FenixAuthMod.CONFIG.maxRegPerIp) {
                player.sendSystemMessage(Component.literal("[FenixAuth] Превышен лимит регистраций с вашего IP ("
                        + FenixAuthMod.CONFIG.maxRegPerIp + ").")
                        .withStyle(ChatFormatting.RED));
                FenixAuthMod.AUTH_LOGGER.log("REGISTER_BLOCKED_IP", name + " (" + ip + ") count=" + count);
                return 0;
            }
        }

        // Проверка безопасности пароля
        String validationError = validatePassword(pass);
        if (validationError != null) {
            player.sendSystemMessage(Component.literal("[FenixAuth] " + validationError)
                    .withStyle(ChatFormatting.RED));
            return 0;
        }

        AccountStorage.AccountData acc = new AccountStorage.AccountData();
        acc.username = name;
        acc.salt = PasswordHasher.generateSalt();
        acc.passwordHash = PasswordHasher.hash(pass, acc.salt);
        acc.registerIp = ip;
        acc.registerDate = System.currentTimeMillis();
        acc.lastIp = ip;
        acc.knownIps.add(ip);
        acc.lastLoginTime = System.currentTimeMillis();
        FenixAuthMod.STORAGE.put(acc);

        FenixAuthMod.AUTH_LOGGER.log("REGISTER", name + " (" + ip + ") pass=" + FenixAuthMod.AUTH_LOGGER.maskOrKeepPassword(pass));

        if (FenixAuthMod.CONFIG.forceKickAfterRegister) {
            player.connection.disconnect(Component.literal("[FenixAuth] Регистрация успешна! Перезайдите на сервер."));
            return 1;
        }

        if (FenixAuthMod.CONFIG.forceLoginAfterRegister) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Регистрация успешна! Теперь войдите: /login <пароль>")
                    .withStyle(ChatFormatting.GREEN));
            FenixAuthMod.SESSION_MANAGER.sendAuthTitle(player, true);
            return 1;
        }

        FenixAuthMod.SESSION_MANAGER.authenticate(player, ip, false, false);
        player.sendSystemMessage(Component.literal("[FenixAuth] Регистрация успешна! Добро пожаловать.")
                .withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private String validatePassword(String pass) {
        if (pass.length() < FenixAuthMod.CONFIG.minPasswordLength
                || pass.length() > FenixAuthMod.CONFIG.maxPasswordLength) {
            return "Длина пароля должна быть от " + FenixAuthMod.CONFIG.minPasswordLength
                    + " до " + FenixAuthMod.CONFIG.maxPasswordLength + " символов.";
        }
        if (!pass.matches(FenixAuthMod.CONFIG.allowedPasswordCharacters)) {
            return "Пароль содержит недопустимые символы.";
        }
        if (FenixAuthMod.CONFIG.unsafePasswords.contains(pass.toLowerCase(Locale.ROOT))) {
            return "Этот пароль слишком простой и запрещён! Выберите более надёжный.";
        }
        return null;
    }

    private int handleLogin(CommandSourceStack src, String pass) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        String name = player.getScoreboardName();
        String ip = player.getIpAddress();

        if (FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Вы уже авторизованы.").withStyle(ChatFormatting.YELLOW));
            return 0;
        }
        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(name);
        if (acc == null) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Вы не зарегистрированы. Используйте /register <пароль> <пароль>.")
                    .withStyle(ChatFormatting.RED));
            return 0;
        }
        if (!PasswordHasher.verify(pass, acc.salt, acc.passwordHash)) {
            FenixAuthMod.AUTH_LOGGER.log("LOGIN_FAIL", name + " (" + ip + ")");
            boolean banned = FenixAuthMod.SESSION_MANAGER.recordFailedLogin(ip);
            if (banned) {
                player.connection.disconnect(Component.literal(
                        "[FenixAuth] Слишком много неверных попыток! Ваш IP заблокирован на "
                                + FenixAuthMod.CONFIG.tempbanLengthMinutes + " мин."));
                return 0;
            }
            if (FenixAuthMod.CONFIG.kickOnWrongPassword) {
                player.connection.disconnect(Component.literal("[FenixAuth] Неверный пароль!"));
                return 0;
            }
            player.sendSystemMessage(Component.literal("[FenixAuth] Неверный пароль!").withStyle(ChatFormatting.RED));
            return 0;
        }

        if (acc.totpEnabled && acc.totpSecret != null) {
            FenixAuthMod.SESSION_MANAGER.setAwaitingTotp(player.getUUID(), true);
            player.sendSystemMessage(Component.literal("[FenixAuth] Пароль принят. Введите код 2FA: /2fa <код>")
                    .withStyle(ChatFormatting.GOLD));
            return 1;
        }

        FenixAuthMod.SESSION_MANAGER.authenticate(player, ip, true, false);
        FenixAuthMod.AUTH_LOGGER.log("LOGIN", name + " (" + ip + ")");
        player.sendSystemMessage(Component.literal("[FenixAuth] Вход выполнен успешно!").withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private int handleLogout(CommandSourceStack src) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        FenixAuthMod.SESSION_MANAGER.saveQuitLocation(player);
        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(player.getScoreboardName());
        if (acc != null) {
            acc.lastLoginTime = 0;
            FenixAuthMod.STORAGE.put(acc);
        }
        FenixAuthMod.SESSION_MANAGER.freeze(player);
        FenixAuthMod.SESSION_MANAGER.applyUnAuthedRestrictions(player);
        FenixAuthMod.SESSION_MANAGER.sendAuthTitle(player, true);
        FenixAuthMod.AUTH_LOGGER.log("LOGOUT", player.getScoreboardName());
        player.sendSystemMessage(Component.literal("[FenixAuth] Вы вышли из аккаунта. Введите /login <пароль>.")
                .withStyle(ChatFormatting.YELLOW));
        return 1;
    }

    private int handleChangePassword(CommandSourceStack src, String oldPass, String newPass) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        if (!FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) return 0;

        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(player.getScoreboardName());
        if (acc == null || !PasswordHasher.verify(oldPass, acc.salt, acc.passwordHash)) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Старый пароль неверен.").withStyle(ChatFormatting.RED));
            return 0;
        }
        String err = validatePassword(newPass);
        if (err != null) {
            player.sendSystemMessage(Component.literal("[FenixAuth] " + err).withStyle(ChatFormatting.RED));
            return 0;
        }
        acc.salt = PasswordHasher.generateSalt();
        acc.passwordHash = PasswordHasher.hash(newPass, acc.salt);
        FenixAuthMod.STORAGE.put(acc);
        FenixAuthMod.AUTH_LOGGER.log("CHANGE_PASSWORD", acc.username + " pass=" + FenixAuthMod.AUTH_LOGGER.maskOrKeepPassword(newPass));
        player.sendSystemMessage(Component.literal("[FenixAuth] Пароль успешно изменён!").withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private int handleUnregister(CommandSourceStack src, String pass) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        if (!FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) return 0;

        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(player.getScoreboardName());
        if (acc == null || !PasswordHasher.verify(pass, acc.salt, acc.passwordHash)) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Неверный пароль.").withStyle(ChatFormatting.RED));
            return 0;
        }
        FenixAuthMod.STORAGE.remove(acc.username);
        FenixAuthMod.SESSION_MANAGER.freeze(player);
        FenixAuthMod.SESSION_MANAGER.applyUnAuthedRestrictions(player);
        FenixAuthMod.SESSION_MANAGER.sendAuthTitle(player, false);
        FenixAuthMod.AUTH_LOGGER.log("UNREGISTER", acc.username);
        player.sendSystemMessage(Component.literal("[FenixAuth] Аккаунт удалён.").withStyle(ChatFormatting.YELLOW));
        return 1;
    }

    private int handle2faAdd(CommandSourceStack src) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        if (!FenixAuthMod.SESSION_MANAGER.isAuthenticated(player.getUUID())) return 0;

        String secret = TotpManager.generateSecret();
        FenixAuthMod.SESSION_MANAGER.setPendingTotpSetup(player.getUUID(), secret);
        String qrUrl = TotpManager.buildQrUrl(FenixAuthMod.CONFIG.totpIssuer, player.getScoreboardName(), secret);

        player.sendSystemMessage(Component.literal("[FenixAuth] Секретный ключ 2FA: " + secret).withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.literal("[Нажмите, чтобы открыть QR-код для Google Authenticator]")
                .setStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, qrUrl))));
        player.sendSystemMessage(Component.literal("Для подтверждения введите: /2fa confirm <6-значный_код>")
                .withStyle(ChatFormatting.YELLOW));
        return 1;
    }

    private int handle2faConfirm(CommandSourceStack src, String code) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        String pending = FenixAuthMod.SESSION_MANAGER.getPendingTotpSetup(player.getUUID());
        if (pending == null) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Сначала выполните /2fa add.").withStyle(ChatFormatting.RED));
            return 0;
        }
        if (!TotpManager.verifyCode(pending, code)) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Неверный код 2FA.").withStyle(ChatFormatting.RED));
            return 0;
        }
        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(player.getScoreboardName());
        if (acc != null) {
            acc.totpSecret = pending;
            acc.totpEnabled = true;
            FenixAuthMod.STORAGE.put(acc);
        }
        FenixAuthMod.SESSION_MANAGER.clearPendingTotpSetup(player.getUUID());
        FenixAuthMod.AUTH_LOGGER.log("2FA_ENABLED", player.getScoreboardName());
        player.sendSystemMessage(Component.literal("[FenixAuth] 2FA успешно привязан!").withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private int handle2faVerifyLogin(CommandSourceStack src, String code) {
        if (!(src.getEntity() instanceof ServerPlayer player)) return 0;
        if (!FenixAuthMod.SESSION_MANAGER.isAwaitingTotp(player.getUUID())) return 0;

        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(player.getScoreboardName());
        if (acc == null || !TotpManager.verifyCode(acc.totpSecret, code)) {
            player.sendSystemMessage(Component.literal("[FenixAuth] Неверный код 2FA.").withStyle(ChatFormatting.RED));
            return 0;
        }
        FenixAuthMod.SESSION_MANAGER.authenticate(player, player.getIpAddress(), true, false);
        FenixAuthMod.AUTH_LOGGER.log("LOGIN_2FA", player.getScoreboardName() + " (" + player.getIpAddress() + ")");
        player.sendSystemMessage(Component.literal("[FenixAuth] 2FA подтверждён, вход выполнен!").withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private int adminRegister(CommandSourceStack src, String target, String pass) {
        AccountStorage.AccountData acc = new AccountStorage.AccountData();
        acc.username = target;
        acc.salt = PasswordHasher.generateSalt();
        acc.passwordHash = PasswordHasher.hash(pass, acc.salt);
        acc.registerDate = System.currentTimeMillis();
        FenixAuthMod.STORAGE.put(acc);
        FenixAuthMod.AUTH_LOGGER.log("ADMIN_REGISTER", src.getTextName() + " -> " + target
                + " pass=" + FenixAuthMod.AUTH_LOGGER.maskOrKeepPassword(pass));
        src.sendSuccess(() -> Component.literal("[FenixAuth] Игрок " + target + " зарегистрирован.").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private int adminUnregister(CommandSourceStack src, String target) {
        if (FenixAuthMod.STORAGE.remove(target)) {
            FenixAuthMod.AUTH_LOGGER.log("ADMIN_UNREGISTER", src.getTextName() + " -> " + target);
            src.sendSuccess(() -> Component.literal("[FenixAuth] Аккаунт " + target + " удалён.").withStyle(ChatFormatting.YELLOW), true);
            return 1;
        }
        src.sendFailure(Component.literal("[FenixAuth] Аккаунт " + target + " не найден."));
        return 0;
    }

    private int adminChangePassword(CommandSourceStack src, String target, String newPass) {
        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(target);
        if (acc == null) {
            src.sendFailure(Component.literal("[FenixAuth] Аккаунт " + target + " не найден."));
            return 0;
        }
        acc.salt = PasswordHasher.generateSalt();
        acc.passwordHash = PasswordHasher.hash(newPass, acc.salt);
        FenixAuthMod.STORAGE.put(acc);
        FenixAuthMod.AUTH_LOGGER.log("ADMIN_CHANGEPASS", src.getTextName() + " -> " + target
                + " pass=" + FenixAuthMod.AUTH_LOGGER.maskOrKeepPassword(newPass));
        src.sendSuccess(() -> Component.literal("[FenixAuth] Пароль игрока " + target + " обновлён.").withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private int adminAccounts(CommandSourceStack src, String target) {
        String ip = target;
        AccountStorage.AccountData byName = FenixAuthMod.STORAGE.get(target);
        if (byName != null && byName.lastIp != null) {
            ip = byName.lastIp;
        }
        List<AccountStorage.AccountData> list = FenixAuthMod.STORAGE.findByIp(ip);
        if (list.isEmpty()) {
            src.sendFailure(Component.literal("[FenixAuth] Аккаунты для " + target + " не найдены."));
            return 0;
        }
        String names = list.stream().map(a -> a.username).collect(Collectors.joining(", "));
        String finalIp = ip;
        src.sendSuccess(() -> Component.literal("[FenixAuth] Аккаунты (IP " + finalIp + "): " + names)
                .withStyle(ChatFormatting.AQUA), false);
        return 1;
    }
}
