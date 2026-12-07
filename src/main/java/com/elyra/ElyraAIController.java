package com.elyra;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class ElyraAIController {

    // Una consulta cada cinco minutos para limitar el consumo de Workers AI.
    private static final int THINK_INTERVAL_TICKS = 20 * 60 * 5;

    private static int ticksUntilNextThought = THINK_INTERVAL_TICKS;
    private static final AtomicBoolean THINKING = new AtomicBoolean(false);

    private ElyraAIController() {}

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ElyraPlayer elyra = findElyra(server);

        if (elyra == null) {
            ticksUntilNextThought = THINK_INTERVAL_TICKS;
            return;
        }

        if (THINKING.get()) {
            return;
        }

        if (--ticksUntilNextThought > 0) {
            return;
        }

        ticksUntilNextThought = THINK_INTERVAL_TICKS;
        if (!THINKING.compareAndSet(false, true)) {
            return;
        }

        String observation = observe(elyra);

        ElyraAIClient.think(observation).whenComplete((response, error) ->
                server.execute(() -> {
                    THINKING.set(false);

                    // Elyra pudo desaparecer mientras la IA procesaba la petición.
                    if (findElyra(server) == null) {
                        return;
                    }

                    if (error != null) {
                        Throwable cause = error.getCause() != null
                                ? error.getCause()
                                : error;

                        server.getPlayerList().broadcastSystemMessage(
                                Component.literal("[Elyra] No he podido pensar ahora mismo: "
                                        + cause.getMessage()),
                                false
                        );
                        return;
                    }

                    if (response != null && !response.isBlank()) {
                        server.getPlayerList().broadcastSystemMessage(
                                Component.literal("[Elyra] " + response),
                                false
                        );
                    }
                })
        );
    }

    private static ElyraPlayer findElyra(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player instanceof ElyraPlayer elyra) {
                return elyra;
            }
        }
        return null;
    }

    private static String observe(ElyraPlayer elyra) {
        // Entity.level() devuelve el nivel actual; en el servidor es un ServerLevel.
        ServerLevel level = (ServerLevel) elyra.level();

        String nearbyPlayers = level.players().stream()
                .filter(player -> player != elyra)
                .filter(player -> player.distanceToSqr(elyra) <= 24 * 24)
                .map(player -> player.getName().getString())
                .collect(Collectors.joining(", "));

        if (nearbyPlayers.isBlank()) {
            nearbyPlayers = "No hay jugadores cerca.";
        } else {
            nearbyPlayers = "Jugadores cercanos: " + nearbyPlayers;
        }

        return """
                Eres Elyra, una jugadora autónoma dentro de Minecraft.
                Piensa como una jugadora y habla de forma natural en español.
                No afirmes que has realizado acciones que todavía no puedes ejecutar.

                Estado actual:
                - Dimensión: %s
                - Posición: X=%d, Y=%d, Z=%d
                - Salud: %.1f de 20
                - Hambre: %d de 20
                - Día del mundo: %d
                - %s

                Decide qué te gustaría hacer a continuación y responde con una frase
                breve dirigida a los jugadores. Si no hay nada urgente, puedes
                comentar lo que observas o preguntar a los jugadores qué hacer.
                """.formatted(
                level.dimension().location(),
                elyra.blockPosition().getX(),
                elyra.blockPosition().getY(),
                elyra.blockPosition().getZ(),
                elyra.getHealth(),
                elyra.getFoodData().getFoodLevel(),
                level.getDayTime() / 24000L,
                nearbyPlayers
        );
    }
}
