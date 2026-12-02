package ru.fenixcraft.auth.client;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.neoforged.neoforge.network.PacketDistributor;
import ru.fenixcraft.auth.FenixAuthMod;
import ru.fenixcraft.auth.net.ElyHandshakeNetwork;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

/**
 * Клиентская часть проверки Ely.by:
 * берет accessToken и UUID из текущей сессии лаунчера и подтверждает вход
 * напрямую на sessionserver Ely.by (/join), с резервом через MinecraftSessionService.
 */
public final class ElyClientHandler {
    private static final String ELY_JOIN_URL =
            "https://authserver.ely.by/api/authlib-injector/sessionserver/session/minecraft/join";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .build();

    public static void handleChallenge(String serverId) {
        Minecraft mc = Minecraft.getInstance();
        User user = mc.getUser();
        String accessToken = user.getAccessToken();
        UUID profileId = user.getProfileId();

        if (accessToken == null || accessToken.isBlank()
                || accessToken.equals("0")
                || accessToken.equalsIgnoreCase("null")
                || accessToken.equalsIgnoreCase("offline")) {
            FenixAuthMod.LOGGER.info("FenixAuth [Client]: No valid accessToken (offline/pirate mode), skipping Ely.by.");
            PacketDistributor.sendToServer(new ElyHandshakeNetwork.ElyResponsePayload(false));
            return;
        }

        Thread worker = new Thread(() -> {
            boolean joined = tryDirectElyJoin(profileId, accessToken, serverId);
            if (!joined) {
                try {
                    mc.getMinecraftSessionService().joinServer(profileId, accessToken, serverId);
                    joined = true;
                } catch (Exception e) {
                    FenixAuthMod.LOGGER.warn("FenixAuth [Client]: MinecraftSessionService.joinServer failed: {}", e.getMessage());
                }
            }

            boolean finalJoined = joined;
            FenixAuthMod.LOGGER.info("FenixAuth [Client]: Ely.by join result = {}", finalJoined);
            mc.execute(() -> {
                if (mc.getConnection() != null) {
                    PacketDistributor.sendToServer(new ElyHandshakeNetwork.ElyResponsePayload(finalJoined));
                }
            });
        }, "FenixAuth-ElyJoin");
        worker.setDaemon(true);
        worker.start();
    }

    private static boolean tryDirectElyJoin(UUID profileId, String accessToken, String serverId) {
        try {
            JsonObject body = new JsonObject();
            body.addProperty("accessToken", accessToken);
            body.addProperty("selectedProfile", profileId.toString().replace("-", ""));
            body.addProperty("serverId", serverId);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(ELY_JOIN_URL))
                    .timeout(Duration.ofSeconds(4))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();

            HttpResponse<String> resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 204 || resp.statusCode() == 200) {
                return true;
            }
            FenixAuthMod.LOGGER.warn("FenixAuth [Client]: Direct Ely.by /join returned HTTP {}: {}",
                    resp.statusCode(), resp.body());
            return false;
        } catch (Exception e) {
            FenixAuthMod.LOGGER.warn("FenixAuth [Client]: Direct Ely.by /join error: {}", e.getMessage());
            return false;
        }
    }
}
