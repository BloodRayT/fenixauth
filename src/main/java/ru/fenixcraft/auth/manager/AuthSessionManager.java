package ru.fenixcraft.auth.manager;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import ru.fenixcraft.auth.FenixAuthMod;
import ru.fenixcraft.auth.storage.AccountStorage;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class AuthSessionManager {
    private final Set<UUID> authenticated = ConcurrentHashMap.newKeySet();
    private final Set<UUID> pendingElyCheck = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> elyChallenges = new ConcurrentHashMap<>();
    private final Set<UUID> elyByPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> awaitingTotp = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> pendingTotpSetup = new ConcurrentHashMap<>();
    private final Map<UUID, Vec3> frozenPositions = new ConcurrentHashMap<>();
    private final Map<UUID, Long> joinTimestamps = new ConcurrentHashMap<>();

    // Защита от брутфорса (попытки и временные баны IP)
    private final Map<String, Integer> failedAttempts = new ConcurrentHashMap<>();
    private final Map<String, Long> tempBannedIps = new ConcurrentHashMap<>();

    public boolean isAuthenticated(UUID uuid) {
        return authenticated.contains(uuid);
    }

    public boolean isPendingElyCheck(UUID uuid) {
        return pendingElyCheck.contains(uuid);
    }

    public void setPendingElyCheck(UUID uuid, boolean pending) {
        if (pending) pendingElyCheck.add(uuid);
        else pendingElyCheck.remove(uuid);
        elyChallenges.remove(uuid);
    }

    public void setElyChallenge(UUID uuid, String serverId) {
        elyChallenges.put(uuid, serverId);
    }

    public String consumeElyChallenge(UUID uuid) {
        return elyChallenges.remove(uuid);
    }

    public boolean isElyByPlayer(UUID uuid) {
        return elyByPlayers.contains(uuid);
    }

    public boolean isAwaitingTotp(UUID uuid) {
        return awaitingTotp.contains(uuid);
    }

    public void setAwaitingTotp(UUID uuid, boolean state) {
        if (state) awaitingTotp.add(uuid);
        else awaitingTotp.remove(uuid);
    }

    public void setPendingTotpSetup(UUID uuid, String secret) {
        pendingTotpSetup.put(uuid, secret);
    }

    public String getPendingTotpSetup(UUID uuid) {
        return pendingTotpSetup.get(uuid);
    }

    public void clearPendingTotpSetup(UUID uuid) {
        pendingTotpSetup.remove(uuid);
    }

    public Long getJoinTimestamp(UUID uuid) {
        return joinTimestamps.get(uuid);
    }

    public void freeze(ServerPlayer player) {
        authenticated.remove(player.getUUID());
        frozenPositions.put(player.getUUID(), player.position());
        joinTimestamps.put(player.getUUID(), System.currentTimeMillis());
    }

    public void applyUnAuthedRestrictions(ServerPlayer player) {
        if (FenixAuthMod.CONFIG.applyBlindEffect) {
            player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 20 * 600, 0, false, false, false));
        }
        if (FenixAuthMod.CONFIG.teleportUnAuthedToSpawn) {
            ServerLevel overworld = player.server.overworld();
            var spawn = overworld.getSharedSpawnPos();
            player.teleportTo(overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 0, 0);
            frozenPositions.put(player.getUUID(), player.position());
        }
    }

    public void sendAuthTitle(ServerPlayer player, boolean isRegistered) {
        if (!FenixAuthMod.CONFIG.showTitle) return;
        Component title = Component.literal(FenixAuthMod.CONFIG.titleWelcome)
                .withStyle(ChatFormatting.YELLOW);
        String subText = isRegistered
                ? FenixAuthMod.CONFIG.subtitleLogin
                : FenixAuthMod.CONFIG.subtitleRegister;
        Component subtitle = Component.literal(subText)
                .withStyle(ChatFormatting.GOLD);

        player.connection.send(new ClientboundSetTitlesAnimationPacket(5, 120, 10));
        player.connection.send(new ClientboundSetTitleTextPacket(title));
        player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
    }

    public void clearAuthTitle(ServerPlayer player) {
        player.connection.send(new ClientboundClearTitlesPacket(true));
    }

    public void authenticate(ServerPlayer player, String ip, boolean updateDb, boolean isElyBy) {
        pendingElyCheck.remove(player.getUUID());
        authenticated.add(player.getUUID());
        awaitingTotp.remove(player.getUUID());
        frozenPositions.remove(player.getUUID());
        joinTimestamps.remove(player.getUUID());

        clearAuthTitle(player);
        if (FenixAuthMod.CONFIG.applyBlindEffect) {
            player.removeEffect(MobEffects.BLINDNESS);
        }
        if (isElyBy) {
            elyByPlayers.add(player.getUUID());
        } else {
            failedAttempts.remove(ip);
        }

        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(player.getScoreboardName());
        if (acc != null) {
            if (!isElyBy && FenixAuthMod.CONFIG.saveQuitLocation && acc.quitLocation != null) {
                teleportToSavedLocation(player, acc.quitLocation);
            }
            if (updateDb) {
                acc.lastIp = ip;
                acc.knownIps.add(ip);
                acc.lastLoginTime = System.currentTimeMillis();
                FenixAuthMod.STORAGE.put(acc);
            }
        }
    }

    public void saveQuitLocation(ServerPlayer player) {
        if (!FenixAuthMod.CONFIG.saveQuitLocation) return;
        if (!isAuthenticated(player.getUUID())) return;
        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(player.getScoreboardName());
        if (acc == null) return;

        AccountStorage.SavedLocation loc = new AccountStorage.SavedLocation();
        loc.dimension = player.level().dimension().location().toString();
        loc.x = player.getX();
        loc.y = player.getY();
        loc.z = player.getZ();
        loc.yRot = player.getYRot();
        loc.xRot = player.getXRot();
        acc.quitLocation = loc;
        FenixAuthMod.STORAGE.put(acc);
    }

    private void teleportToSavedLocation(ServerPlayer player, AccountStorage.SavedLocation loc) {
        if (loc.dimension == null) return;
        ResourceLocation dimId = ResourceLocation.tryParse(loc.dimension);
        if (dimId == null) return;
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimId);
        ServerLevel targetLevel = player.server.getLevel(key);
        if (targetLevel != null) {
            player.teleportTo(targetLevel, loc.x, loc.y, loc.z, loc.yRot, loc.xRot);
        }
    }

    public boolean hasValidSession(String username, String ip) {
        if (!FenixAuthMod.CONFIG.sessionsEnabled) return false;
        AccountStorage.AccountData acc = FenixAuthMod.STORAGE.get(username);
        if (acc == null || acc.lastIp == null || !acc.lastIp.equals(ip)) {
            return false;
        }
        long timeoutMs = FenixAuthMod.CONFIG.sessionTimeoutMinutes * 60_000L;
        return (System.currentTimeMillis() - acc.lastLoginTime) <= timeoutMs;
    }

    public boolean isTempBanned(String ip) {
        Long until = tempBannedIps.get(ip);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            tempBannedIps.remove(ip);
            failedAttempts.remove(ip);
            return false;
        }
        return true;
    }

    public long getTempBanRemainingMinutes(String ip) {
        Long until = tempBannedIps.get(ip);
        if (until == null) return 0;
        return Math.max(1, (until - System.currentTimeMillis() + 59_999L) / 60_000L);
    }

    public boolean recordFailedLogin(String ip) {
        if (!FenixAuthMod.CONFIG.enableTempban) return false;
        int tries = failedAttempts.merge(ip, 1, Integer::sum);
        if (tries >= FenixAuthMod.CONFIG.maxLoginTries) {
            long until = System.currentTimeMillis() + FenixAuthMod.CONFIG.tempbanLengthMinutes * 60_000L;
            tempBannedIps.put(ip, until);
            failedAttempts.remove(ip);
            return true;
        }
        return false;
    }

    public Vec3 getFrozenPosition(UUID uuid) {
        return frozenPositions.get(uuid);
    }

    public void onDisconnect(UUID uuid) {
        authenticated.remove(uuid);
        pendingElyCheck.remove(uuid);
        elyChallenges.remove(uuid);
        elyByPlayers.remove(uuid);
        awaitingTotp.remove(uuid);
        pendingTotpSetup.remove(uuid);
        frozenPositions.remove(uuid);
        joinTimestamps.remove(uuid);
    }
}
