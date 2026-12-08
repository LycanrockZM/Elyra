package com.elyra;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.ServerChatEvent;

/**
 * Connects player chat with Elyra's AI.
 * A conversation starts when a player addresses Elyra by name and remains
 * active for that player for one minute.
 */
public final class ElyraChatHandler {

    private static final long CONVERSATION_WINDOW_NANOS = TimeUnit.SECONDS.toNanos(60);
    private static final long REQUEST_COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(3);

    private static final ConcurrentHashMap<UUID, Long> LAST_REQUEST =
            new ConcurrentHashMap<>();

    private static UUID activePlayer;
    private static long conversationExpiresAt;

    private ElyraChatHandler() {}

    public static void onChat(ServerChatEvent event) {
        ServerPlayer player = event.getPlayer();
        MinecraftServer server = player.getServer();

        if (server == null || findElyra(server) == null) {
            return;
        }

        String message = event.getMessage().getString().trim();
        if (message.isEmpty()) {
            return;
        }

        long now = System.nanoTime();
        boolean addressesElyra = message.toLowerCase(Locale.ROOT).contains("elyra");

        if (addressesElyra) {
            activePlayer = player.getUUID();
            conversationExpiresAt = now + CONVERSATION_WINDOW_NANOS;
        } else if (!player.getUUID().equals(activePlayer) || now > conversationExpiresAt) {
            return;
        } else {
            conversationExpiresAt = now + CONVERSATION_WINDOW_NANOS;
        }

        Long previous = LAST_REQUEST.put(player.getUUID(), now);
        if (previous != null && now - previous < REQUEST_COOLDOWN_NANOS) {
            return;
        }

        String observation = """
                Estás hablando dentro de Minecraft como Elyra.
                El jugador %s te ha escrito: "%s"
                Contesta directamente a su mensaje en español, con naturalidad,
                personalidad propia y una respuesta breve.
                Recuerda el contexto inmediato de esta conversación.
                No digas que has caminado, recogido objetos ni realizado acciones
                dentro del mundo: todavía debes limitarte a conversar.
                """.formatted(player.getName().getString(), message);

        ElyraAIClient.think(observation).whenComplete((response, error) ->
                server.execute(() -> {
                    if (findElyra(server) == null) {
                        return;
                    }

                    if (error != null) {
                        Throwable cause = error.getCause() != null
                                ? error.getCause()
                                : error;
                        player.sendSystemMessage(Component.literal(
                                "[Elyra] Ahora mismo no consigo responder: "
                                        + safeMessage(cause)
                        ));
                        return;
                    }

                    if (response != null && !response.isBlank()) {
                        server.getPlayerList().broadcastSystemMessage(
                                Component.literal("[Elyra] " + response.trim()),
                                false
                        );
                    }
                })
        );
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank()
                ? error.getClass().getSimpleName()
                : message;
    }

    private static ElyraPlayer findElyra(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player instanceof ElyraPlayer elyra) {
                return elyra;
            }
        }
        return null;
    }
}
