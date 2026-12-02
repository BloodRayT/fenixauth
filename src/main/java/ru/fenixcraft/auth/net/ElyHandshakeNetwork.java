package ru.fenixcraft.auth.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import ru.fenixcraft.auth.FenixAuthMod;
import ru.fenixcraft.auth.client.ElyClientHandler;
import ru.fenixcraft.auth.events.AuthEventHandler;

public class ElyHandshakeNetwork {

    public record ElyChallengePayload(String serverId) implements CustomPacketPayload {
        public static final Type<ElyChallengePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(FenixAuthMod.MOD_ID, "ely_challenge"));

        public static final StreamCodec<ByteBuf, ElyChallengePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, ElyChallengePayload::serverId,
                ElyChallengePayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ElyResponsePayload(boolean joined) implements CustomPacketPayload {
        public static final Type<ElyResponsePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(FenixAuthMod.MOD_ID, "ely_response"));

        public static final StreamCodec<ByteBuf, ElyResponsePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, ElyResponsePayload::joined,
                ElyResponsePayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        // optional() гарантирует, что пиратки БЕЗ установленного мода всё равно смогут зайти на сервер
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToClient(ElyChallengePayload.TYPE, ElyChallengePayload.STREAM_CODEC, ElyHandshakeNetwork::handleClient);
        registrar.playToServer(ElyResponsePayload.TYPE, ElyResponsePayload.STREAM_CODEC, ElyHandshakeNetwork::handleServer);
    }

    private static void handleClient(ElyChallengePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ElyClientHandler.handleChallenge(payload.serverId()));
    }

    private static void handleServer(ElyResponsePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                AuthEventHandler.handleElyResponse(player, payload.joined());
            }
        });
    }
}
