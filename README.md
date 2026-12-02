# FenixAuth v1.0.2 (NeoForge 21.1.268–21.11.48 & 26.2.0.95–26.3.0.118)

Серверный мод авторизации (полный аналог AuthMe) с поддержкой Java 21 и Java 25.

## Что нового в 1.0.2
1. **Обязательное подтверждение пароля** при регистрации (`/register <пароль> <повтор_пароля>`). Ввод одного пароля без повтора блокируется.
2. **Уведомления по центру экрана (Title / Subtitle)** только для пираток:
   - Новым игрокам: `Добро пожаловать` / `/register <пароль> <пароль>`
   - Зарегистрированным: `Добро пожаловать` / `/login <пароль>`
3. **Тихий вход для Ely.by:** авторизованные через Ely.by проходят без пароля и не видят никаких сообщений ни в чате, ни по центру экрана.
4. **Конфиг `config/fenixauth/config.yml`** в стиле AuthMe с подробными комментариями на русском:
   - `maxRegPerIp: 1`, `maxLoginPerIp`, `preventOtherCase`, `authTimeoutSeconds`, `kickOnWrongPassword`, `applyBlindEffect`, `saveQuitLocation`, `teleportUnAuthedToSpawn`, `unsafePasswords`, `enableTempban` и др.
5. **Права доступа (LuckPerms / NeoForge PermissionAPI):**
   - `fenixauth.use` — команды игрока (по умолчанию разрешено всем).
   - `fenixauth.admin` — админ-команды `/fenixauth ...` (по умолчанию OP 4).

## Сборка
```bash
gradle build
```
Готовый `.jar`: `build/libs/FenixAuth-1.0.2.jar`.
