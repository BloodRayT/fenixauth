package ru.fenixcraft.auth.elyby;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ru.fenixcraft.auth.FenixAuthMod;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public final class ElyByVerifier {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .build();

    public static String generateServerId() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * Проверяет через Ely.by sessionserver (hasJoined), действительно ли игрок
     * с ником username только что выполнил joinServer с указанным serverId.
     */
    public static CompletableFuture<Boolean> verifyHasJoined(String username, String serverId) {
        if (!FenixAuthMod.CONFIG.elyByAutoLogin) {
            return CompletableFuture.completedFuture(false);
        }

        String encUser = URLEncoder.encode(username, StandardCharsets.UTF_8);
        String encServerId = URLEncoder.encode(serverId, StandardCharsets.UTF_8);
        String url = FenixAuthMod.CONFIG.elyByHasJoinedUrl
                + "?username=" + encUser
                + "&serverId=" + encServerId;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        return CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(resp -> {
                    if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
                        return false;
                    }
                    JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
                    return obj.has("id") && obj.has("name")
                            && obj.get("name").getAsString().equalsIgnoreCase(username);
                })
                .exceptionally(ex -> {
                    FenixAuthMod.LOGGER.warn("Ely.by hasJoined check failed for {}: {}", username, ex.getMessage());
                    return false;
                });
    }
}
