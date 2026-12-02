package ru.fenixcraft.auth;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.fenixcraft.auth.commands.AuthCommands;
import ru.fenixcraft.auth.config.AuthConfig;
import ru.fenixcraft.auth.events.AuthEventHandler;
import ru.fenixcraft.auth.manager.AuthSessionManager;
import ru.fenixcraft.auth.net.ElyHandshakeNetwork;
import ru.fenixcraft.auth.permissions.AuthPermissions;
import ru.fenixcraft.auth.storage.AccountStorage;
import ru.fenixcraft.auth.storage.AuthLogger;

@Mod(FenixAuthMod.MOD_ID)
public class FenixAuthMod {
    public static final String MOD_ID = "fenixauth";
    public static final Logger LOGGER = LoggerFactory.getLogger("FenixAuth");

    public static AuthConfig CONFIG;
    public static AccountStorage STORAGE;
    public static AuthLogger AUTH_LOGGER;
    public static AuthSessionManager SESSION_MANAGER;

    public FenixAuthMod(IEventBus modEventBus) {
        CONFIG = AuthConfig.load();
        AUTH_LOGGER = new AuthLogger();
        STORAGE = new AccountStorage();
        STORAGE.load();
        SESSION_MANAGER = new AuthSessionManager();

        modEventBus.register(new ElyHandshakeNetwork());
        NeoForge.EVENT_BUS.register(new AuthPermissions());
        NeoForge.EVENT_BUS.register(new AuthEventHandler());
        NeoForge.EVENT_BUS.register(new AuthCommands());

        LOGGER.info("FenixAuth v1.0.2 initialized on Java {}. Sessions: {} ({} min), maxRegPerIp: {}, Ely.by: {}",
                System.getProperty("java.version"),
                CONFIG.sessionsEnabled,
                CONFIG.sessionTimeoutMinutes,
                CONFIG.maxRegPerIp,
                CONFIG.elyByAutoLogin);
    }

    public static void reloadAll() {
        CONFIG = AuthConfig.load();
        STORAGE.load();
        AUTH_LOGGER.log("SYSTEM", "Конфигурация config.yml и база аккаунтов перезагружены.");
    }
}
