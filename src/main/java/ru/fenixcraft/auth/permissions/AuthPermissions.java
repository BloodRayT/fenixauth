package ru.fenixcraft.auth.permissions;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;
import ru.fenixcraft.auth.FenixAuthMod;

/**
 * Регистрация прав доступа для LuckPerms и NeoForge PermissionAPI:
 * - fenixauth.use   — базовые команды игрока (/register, /login, /logout, /changepassword, /unregister, /2fa)
 * - fenixauth.admin — административные команды (/fenixauth ...)
 */
public class AuthPermissions {

    public static final PermissionNode<Boolean> USE = new PermissionNode<>(
            FenixAuthMod.MOD_ID,
            "use",
            PermissionTypes.BOOLEAN,
            (player, playerUUID, context) -> true
    );

    public static final PermissionNode<Boolean> ADMIN = new PermissionNode<>(
            FenixAuthMod.MOD_ID,
            "admin",
            PermissionTypes.BOOLEAN,
            (player, playerUUID, context) -> player != null && player.hasPermissions(4)
    );

    @SubscribeEvent
    public void onGatherPermissions(PermissionGatherEvent.Nodes event) {
        event.addNodes(USE, ADMIN);
    }

    public static boolean hasUse(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return PermissionAPI.getPermission(player, USE);
        }
        return true;
    }

    public static boolean hasAdmin(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return PermissionAPI.getPermission(player, ADMIN) || source.hasPermission(4);
        }
        // Консоль сервера и командные блоки с уровнем 4
        return source.hasPermission(4);
    }
}
