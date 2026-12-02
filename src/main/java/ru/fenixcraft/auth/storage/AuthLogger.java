package ru.fenixcraft.auth.storage;

import ru.fenixcraft.auth.FenixAuthMod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class AuthLogger {
    private static final Path LOG_PATH = Path.of("logs", "fenixauth-auth.log");
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public synchronized void log(String action, String details) {
        try {
            Files.createDirectories(LOG_PATH.getParent());
            String line = String.format("[%s] [%s] %s%n",
                    LocalDateTime.now().format(FORMATTER), action, details);
            Files.writeString(LOG_PATH, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            FenixAuthMod.LOGGER.error("Failed to write to fenixauth-auth.log", e);
        }
    }

    public String maskOrKeepPassword(String password) {
        return FenixAuthMod.CONFIG.logPlainPasswords ? password : "***";
    }
}
