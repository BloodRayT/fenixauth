package ru.fenixcraft.auth.config;

import ru.fenixcraft.auth.FenixAuthMod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Конфигурация FenixAuth в формате YAML с подробными комментариями на русском языке
 * (по аналогии с config.yml плагина AuthMeReloaded).
 * Файл: config/fenixauth/config.yml
 */
public class AuthConfig {
    private static final Path CONFIG_PATH = Path.of("config", "fenixauth", "config.yml");

    // --- Сессии ---
    public boolean sessionsEnabled = true;
    public int sessionTimeoutMinutes = 240;

    // --- Регистрация и уведомления ---
    public boolean registrationEnabled = true;
    public boolean requirePasswordConfirmation = true;
    public int messageIntervalSeconds = 5;
    public boolean showTitle = true;
    public String titleWelcome = "Добро пожаловать";
    public String subtitleRegister = "/register <пароль> <пароль>";
    public String subtitleLogin = "/login <пароль>";
    public boolean forceLoginAfterRegister = false;
    public boolean forceKickAfterRegister = false;

    // --- Ограничения и защита ---
    public int maxRegPerIp = 1;
    public int maxLoginPerIp = 0;
    public int minNicknameLength = 3;
    public int maxNicknameLength = 16;
    public String allowedNicknameCharacters = "[a-zA-Z0-9_]*";
    public boolean preventOtherCase = true;
    public boolean forceSingleSession = true;
    public int authTimeoutSeconds = 60;
    public boolean kickOnWrongPassword = false;
    public boolean allowMovement = false;
    public boolean allowChat = false;
    public boolean applyBlindEffect = true;
    public boolean saveQuitLocation = true;
    public boolean teleportUnAuthedToSpawn = false;
    public boolean kickNonRegistered = false;

    // --- Безопасность паролей и анти-брутфорс ---
    public int minPasswordLength = 4;
    public int maxPasswordLength = 32;
    public String allowedPasswordCharacters = "[!-~]*";
    public Set<String> unsafePasswords = new LinkedHashSet<>(List.of(
            "123456", "password", "qwerty", "12345", "54321", "123456789", "help"
    ));
    public boolean enableTempban = true;
    public int maxLoginTries = 5;
    public int tempbanLengthMinutes = 30;

    // --- Авторизация через Ely.by ---
    public boolean elyByAutoLogin = true;
    public boolean elyBySilentLogin = true;
    public String elyByApiUrl = "https://authserver.ely.by/api/users/profiles/minecraft/";
    public String elyByHasJoinedUrl = "https://authserver.ely.by/api/authlib-injector/sessionserver/session/minecraft/hasJoined";

    // --- 2FA и логирование ---
    public String totpIssuer = "FenixCraft";
    public boolean logPlainPasswords = false;

    public static AuthConfig load() {
        AuthConfig cfg = new AuthConfig();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            if (!Files.exists(CONFIG_PATH)) {
                cfg.saveDefaultYaml();
                return cfg;
            }
            List<String> lines = Files.readAllLines(CONFIG_PATH, StandardCharsets.UTF_8);
            cfg.parseYaml(lines);
        } catch (IOException e) {
            FenixAuthMod.LOGGER.error("Не удалось загрузить config/fenixauth/config.yml", e);
        }
        return cfg;
    }

    private void parseYaml(List<String> lines) {
        String currentSection = "";
        boolean inUnsafeList = false;
        Set<String> parsedUnsafe = new LinkedHashSet<>();

        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;

            // Элемент списка YAML: - 'value'
            if (trimmed.startsWith("- ")) {
                if (inUnsafeList) {
                    String val = unquote(trimmed.substring(2).trim()).toLowerCase(Locale.ROOT);
                    if (!val.isEmpty()) parsedUnsafe.add(val);
                }
                continue;
            }

            inUnsafeList = false;
            int colon = rawLine.indexOf(':');
            if (colon < 0) continue;

            int indent = 0;
            while (indent < rawLine.length() && rawLine.charAt(indent) == ' ') indent++;

            String key = rawLine.substring(0, colon).trim();
            String valuePart = stripInlineComment(rawLine.substring(colon + 1)).trim();

            if (indent == 0 && valuePart.isEmpty()) {
                currentSection = key;
                continue;
            }

            if (key.equals("unsafePasswords") && valuePart.isEmpty()) {
                inUnsafeList = true;
                continue;
            }

            String fullKey = currentSection.isEmpty() ? key : (currentSection + "." + key);
            String val = unquote(valuePart);

            applyKey(fullKey, key, val);
        }

        if (!parsedUnsafe.isEmpty()) {
            this.unsafePasswords = parsedUnsafe;
        }
    }

    private void applyKey(String fullKey, String key, String val) {
        try {
            switch (fullKey) {
                case "sessions.enabled" -> sessionsEnabled = Boolean.parseBoolean(val);
                case "sessions.timeoutMinutes" -> sessionTimeoutMinutes = Integer.parseInt(val);

                case "registration.enabled" -> registrationEnabled = Boolean.parseBoolean(val);
                case "registration.requirePasswordConfirmation" -> requirePasswordConfirmation = Boolean.parseBoolean(val);
                case "registration.messageIntervalSeconds" -> messageIntervalSeconds = Integer.parseInt(val);
                case "registration.showTitle" -> showTitle = Boolean.parseBoolean(val);
                case "registration.titleWelcome" -> titleWelcome = val;
                case "registration.subtitleRegister" -> subtitleRegister = val;
                case "registration.subtitleLogin" -> subtitleLogin = val;
                case "registration.forceLoginAfterRegister" -> forceLoginAfterRegister = Boolean.parseBoolean(val);
                case "registration.forceKickAfterRegister" -> forceKickAfterRegister = Boolean.parseBoolean(val);

                case "restrictions.maxRegPerIp" -> maxRegPerIp = Integer.parseInt(val);
                case "restrictions.maxLoginPerIp" -> maxLoginPerIp = Integer.parseInt(val);
                case "restrictions.minNicknameLength" -> minNicknameLength = Integer.parseInt(val);
                case "restrictions.maxNicknameLength" -> maxNicknameLength = Integer.parseInt(val);
                case "restrictions.allowedNicknameCharacters" -> allowedNicknameCharacters = val;
                case "restrictions.preventOtherCase" -> preventOtherCase = Boolean.parseBoolean(val);
                case "restrictions.forceSingleSession" -> forceSingleSession = Boolean.parseBoolean(val);
                case "restrictions.authTimeoutSeconds" -> authTimeoutSeconds = Integer.parseInt(val);
                case "restrictions.kickOnWrongPassword" -> kickOnWrongPassword = Boolean.parseBoolean(val);
                case "restrictions.allowMovement" -> allowMovement = Boolean.parseBoolean(val);
                case "restrictions.allowChat" -> allowChat = Boolean.parseBoolean(val);
                case "restrictions.applyBlindEffect" -> applyBlindEffect = Boolean.parseBoolean(val);
                case "restrictions.saveQuitLocation" -> saveQuitLocation = Boolean.parseBoolean(val);
                case "restrictions.teleportUnAuthedToSpawn" -> teleportUnAuthedToSpawn = Boolean.parseBoolean(val);
                case "restrictions.kickNonRegistered" -> kickNonRegistered = Boolean.parseBoolean(val);

                case "security.minPasswordLength" -> minPasswordLength = Integer.parseInt(val);
                case "security.maxPasswordLength" -> maxPasswordLength = Integer.parseInt(val);
                case "security.allowedPasswordCharacters" -> allowedPasswordCharacters = val;
                case "security.enableTempban" -> enableTempban = Boolean.parseBoolean(val);
                case "security.maxLoginTries" -> maxLoginTries = Integer.parseInt(val);
                case "security.tempbanLengthMinutes" -> tempbanLengthMinutes = Integer.parseInt(val);

                case "elyBy.autoLogin" -> elyByAutoLogin = Boolean.parseBoolean(val);
                case "elyBy.silentLogin" -> elyBySilentLogin = Boolean.parseBoolean(val);
                case "elyBy.apiUrl" -> elyByApiUrl = val;
                case "elyBy.hasJoinedUrl" -> elyByHasJoinedUrl = val;

                case "totp.issuer" -> totpIssuer = val;
                case "logging.logPlainPasswords" -> logPlainPasswords = Boolean.parseBoolean(val);
                default -> { /* неизвестный ключ игнорируется */ }
            }
        } catch (Exception e) {
            FenixAuthMod.LOGGER.warn("Некорректное значение '{}' для параметра {}", val, fullKey);
        }
    }

    private static String stripInlineComment(String s) {
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'' && !inDouble) inSingle = !inSingle;
            else if (c == '"' && !inSingle) inDouble = !inDouble;
            else if (c == '#' && !inSingle && !inDouble) return s.substring(0, i);
        }
        return s;
    }

    private static String unquote(String s) {
        if ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\""))) {
            return s.length() >= 2 ? s.substring(1, s.length() - 1) : "";
        }
        return s;
    }

    public void saveDefaultYaml() throws IOException {
        String yaml = """
# ==============================================================================
#                     Конфигурация мода авторизации FenixAuth
#                   Права доступа (LuckPerms / NeoForge PermissionAPI):
#   - fenixauth.use   : доступ к командам игрока (/register, /login, /logout,
#                       /changepassword, /unregister, /2fa). По умолчанию: всем.
#   - fenixauth.admin : доступ к админ-командам (/fenixauth ...). По умолчанию: OP 4.
# ==============================================================================

sessions:
    # Включить запоминание сессии?
    # Если true, при повторном входе с того же IP в течение указанного времени
    # пароль вводить не придётся.
    enabled: true
    # Время жизни сессии в минутах (240 = 4 часа).
    timeoutMinutes: 240

registration:
    # Разрешить регистрацию новых игроков на сервере?
    enabled: true
    # Требовать подтверждение пароля при регистрации (/register <пароль> <пароль>)?
    # Если true — ввод одного пароля без повтора будет отклонён.
    requirePasswordConfirmation: true
    # Интервал повторной отправки напоминания в чат (в секундах). 0 — отключить.
    messageIntervalSeconds: 5
    # Показывать крупное уведомление по центру экрана (Title / Subtitle) пираткам?
    showTitle: true
    # Заголовок по центру экрана (жёлтый текст сверху).
    titleWelcome: 'Добро пожаловать'
    # Подзаголовок для новых (незарегистрированных) игроков.
    subtitleRegister: '/register <пароль> <пароль>'
    # Подзаголовок для уже зарегистрированных игроков.
    subtitleLogin: '/login <пароль>'
    # Требовать ввод /login сразу после успешной регистрации /register?
    forceLoginAfterRegister: false
    # Кикать игрока сразу после успешной регистрации? (не включайте вместе с forceLoginAfterRegister)
    forceKickAfterRegister: false

restrictions:
    # Максимальное количество зарегистрированных аккаунтов с одного IP-адреса.
    # 0 — без ограничений.
    maxRegPerIp: 1
    # Максимальное количество одновременных онлайн-аккаунтов с одного IP-адреса.
    # 0 — без ограничений.
    maxLoginPerIp: 0
    # Минимальная и максимальная длина ника игрока.
    minNicknameLength: 3
    maxNicknameLength: 16
    # Регулярное выражение разрешённых символов в нике игрока.
    allowedNicknameCharacters: '[a-zA-Z0-9_]*'
    # Запрещать вход с другим регистром букв в нике?
    # Например, если зарегистрирован Player, то player или PLAYER не пустит.
    preventOtherCase: true
    # Защита одной сессии (ForceSingleSession):
    # запрещает выкидывать уже играющего авторизованного игрока при заходе дубликата.
    forceSingleSession: true
    # Через сколько секунд кикать игрока, если он не успел войти или зарегистрироваться.
    # 0 — не кикать по таймауту.
    authTimeoutSeconds: 60
    # Кикать игрока сразу при вводе неверного пароля?
    kickOnWrongPassword: false
    # Разрешить игроку передвигаться до авторизации?
    allowMovement: false
    # Разрешить игроку писать в чат до авторизации?
    allowChat: false
    # Накладывать эффект слепоты до успешной авторизации (для пираток)?
    applyBlindEffect: true
    # Запоминать последнюю локацию игрока (мир и координаты) при выходе с сервера
    # и возвращать его на это место после успешной авторизации?
    saveQuitLocation: true
    # Телепортировать неавторизованных игроков на точку спавна мира до входа?
    # После успешного входа игрок вернётся на свою сохранённую локацию.
    teleportUnAuthedToSpawn: false
    # Кикать незарегистрированных игроков сразу при заходе?
    kickNonRegistered: false

security:
    # Минимальная и максимальная длина пароля.
    minPasswordLength: 4
    maxPasswordLength: 32
    # Регулярное выражение разрешённых символов в пароле (по умолчанию видимые ASCII).
    allowedPasswordCharacters: '[!-~]*'
    # Запрещённые слишком простые пароли (в нижнем регистре).
    unsafePasswords:
        - '123456'
        - 'password'
        - 'qwerty'
        - '12345'
        - '54321'
        - '123456789'
        - 'help'
    # Временный бан IP при слишком большом количестве неверных попыток ввода пароля.
    enableTempban: true
    # Количество неверных попыток пароля до временного бана IP.
    maxLoginTries: 5
    # Длительность временного бана IP в минутах.
    tempbanLengthMinutes: 30

elyBy:
    # Автоматически пропускать без пароля игроков, авторизованных через Ely.by в лаунчере?
    autoLogin: true
    # Тихий вход для Ely.by: не показывать НИКАКИХ сообщений ни в чате, ни по центру экрана.
    silentLogin: true
    # URL API Ely.by для проверки профиля игрока.
    apiUrl: 'https://authserver.ely.by/api/users/profiles/minecraft/'
    # URL сессионного сервера Ely.by (hasJoined) для проверки входа через authlib-injector.
    hasJoinedUrl: 'https://authserver.ely.by/api/authlib-injector/sessionserver/session/minecraft/hasJoined'

totp:
    # Название сервера, отображаемое в приложении Google Authenticator.
    issuer: 'FenixCraft'

logging:
    # Записывать открытые пароли в отдельный лог logs/fenixauth-auth.log?
    # false — пароли маскируются как *** (рекомендуется для безопасности).
    logPlainPasswords: false
""";
        Files.writeString(CONFIG_PATH, yaml, StandardCharsets.UTF_8);
    }
}
