package com.elyra;

import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class ElyraAIController {

    private static final int THINK_INTERVAL_TICKS = 20 * 60 * 5;
    private static final double FOLLOW_DISTANCE = 2.4;
    private static final double FOLLOW_SPEED = 0.13;
    private static final double ATTACK_RANGE_SQR = 3.4 * 3.4;

    private static int ticksUntilNextThought = THINK_INTERVAL_TICKS;
    private static int combatCooldown;
    private static UUID followTarget;
    private static boolean combatEnabled;
    private static final AtomicBoolean THINKING = new AtomicBoolean(false);

    private ElyraAIController() {}

    public static void onPlayerChat(ServerChatEvent event) {
        ServerPlayer caller = event.getPlayer();
        if (caller instanceof ElyraPlayer) {
            return;
        }

        String rawText = event.getRawText();
        if (!isCallingElyra(rawText)) {
            return;
        }

        MinecraftServer server = ((ServerLevel) caller.level()).getServer();
        ElyraPlayer elyra = findElyra(server);
        if (elyra == null) {
            return;
        }

        event.setCanceled(true);

        String request = rawText.replaceFirst("(?iu)^\\s*elyra\\b[\\s,:;.!¿?¡-]*", "").trim();
        String normalized = normalize(request);
        String actionNote = "No has ejecutado ninguna acción física.";

        if (containsAny(normalized, "sigueme", "ven conmigo", "ven aqui", "acercate", "acercate a mi")
                || normalized.matches("(?s).*\\bven\\b.*")) {
            followTarget = caller.getUUID();
            actionNote = "Has empezado a seguir a " + caller.getName().getString() + ".";
        } else if (containsAny(normalized, "parate", "detente", "quieta", "espera", "deja de seguir", "stop")) {
            followTarget = null;
            actionNote = "Te has detenido y has dejado de seguir al jugador.";
        }

        if (containsAny(normalized, "deja de atacar", "no ataques", "calma", "desactiva combate")) {
            combatEnabled = false;
            actionNote += " Has desactivado el combate automático.";
        } else if (containsAny(normalized, "ataca", "defiendete", "defiendeme", "protegeme", "protege me")) {
            combatEnabled = true;
            actionNote += " Has activado la defensa automática contra monstruos cercanos.";
        }

        String observation = """
                Un jugador te ha llamado por tu nombre.
                Jugador: %s
                Mensaje: %s
                Acción aplicada por el mod: %s
                Estado: %s
                Responde en español, de forma natural, breve y con personalidad.
                No digas que has hecho algo distinto de la acción indicada.
                """.formatted(
                caller.getName().getString(),
                request.isBlank() ? "Te ha saludado." : request,
                actionNote,
                observe(elyra)
        );

        if (!THINKING.compareAndSet(false, true)) {
            caller.sendSystemMessage(Component.literal("Elyra: ¡Te he oído! Dame un segundo."));
            return;
        }

        caller.sendSystemMessage(Component.literal("Elyra: ¡Sí, te escucho!"));
        ElyraAIClient.think(observation).whenComplete((response, error) ->
                server.execute(() -> {
                    THINKING.set(false);
                    if (caller.isRemoved()) {
                        return;
                    }
                    if (error != null) {
                        caller.sendSystemMessage(Component.literal(
                                "Elyra: Ahora mismo no puedo responder: " + errorMessage(error)));
                    } else if (response != null && !response.isBlank()) {
                        server.getPlayerList().broadcastSystemMessage(
                                Component.literal("Elyra: " + response.trim()), false);
                    }
                })
        );
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ElyraPlayer elyra = findElyra(server);

        if (elyra == null) {
            ticksUntilNextThought = THINK_INTERVAL_TICKS;
            followTarget = null;
            combatEnabled = false;
            return;
        }

        updateFollow(elyra, server);
        updateCombat(elyra);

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
                    if (findElyra(server) == null) {
                        return;
                    }
                    if (error != null) {
                        server.getPlayerList().broadcastSystemMessage(
                                Component.literal("[Elyra] No he podido pensar ahora mismo: "
                                        + errorMessage(error)), false);
                    } else if (response != null && !response.isBlank()) {
                        server.getPlayerList().broadcastSystemMessage(
                                Component.literal("[Elyra] " + response.trim()), false);
                    }
                })
        );
    }

    private static void updateFollow(ElyraPlayer elyra, MinecraftServer server) {
        if (followTarget == null) {
            return;
        }

        ServerPlayer target = server.getPlayerList().getPlayer(followTarget);
        if (target == null || target.level() != elyra.level()) {
            followTarget = null;
            return;
        }

        double dx = target.getX() - elyra.getX();
        double dz = target.getZ() - elyra.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);

        if (distance <= FOLLOW_DISTANCE || distance < 0.001) {
            return;
        }

        double step = Math.min(FOLLOW_SPEED, distance - FOLLOW_DISTANCE);
        double moveX = dx / distance * step;
        double moveZ = dz / distance * step;

        elyra.setYRot((float) (Math.atan2(-moveX, moveZ) * (180.0 / Math.PI)));
        elyra.move(MoverType.SELF, new Vec3(moveX, 0.0, moveZ));
    }

    private static void updateCombat(ElyraPlayer elyra) {
        if (!combatEnabled || combatCooldown-- > 0) {
            return;
        }

        combatCooldown = 10;
        ServerLevel level = (ServerLevel) elyra.level();
        Monster target = level.getEntitiesOfClass(
                        Monster.class,
                        elyra.getBoundingBox().inflate(4.0),
                        Monster::isAlive
                ).stream()
                .filter(monster -> elyra.distanceToSqr(monster) <= ATTACK_RANGE_SQR)
                .min((a, b) -> Double.compare(
                        elyra.distanceToSqr(a), elyra.distanceToSqr(b)))
                .orElse(null);

        if (target != null && elyra.getAttackStrengthScale(0.5F) >= 1.0F) {
            elyra.attack(target);
        }
    }

    private static boolean isCallingElyra(String message) {
        return message != null && message.matches("(?isu).*\\belyra\\b.*");
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
    }

    private static boolean containsAny(String text, String... phrases) {
        for (String phrase : phrases) {
            if (text.contains(normalize(phrase))) {
                return true;
            }
        }
        return false;
    }

    private static String errorMessage(Throwable error) {
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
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

        String nearbyCreatures = level.getEntitiesOfClass(
                        net.minecraft.world.entity.LivingEntity.class,
                        elyra.getBoundingBox().inflate(12),
                        entity -> entity != elyra && entity.isAlive()
                ).stream()
                .limit(10)
                .map(entity -> "%s (a %.1f bloques)".formatted(
                        entity.getName().getString(),
                        Math.sqrt(elyra.distanceToSqr(entity))
                ))
                .collect(Collectors.joining(", "));

        if (nearbyCreatures.isBlank()) {
            nearbyCreatures = "No detecto criaturas vivas cerca.";
        } else {
            nearbyCreatures = "Criaturas y seres cercanos: " + nearbyCreatures;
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
                - Seguimiento activo: %s
                - Defensa automática: %s
                - %s
                - %s

                Decide qué te gustaría hacer a continuación y responde con una frase
                breve dirigida a los jugadores. Ten en cuenta los seres que detectas
                alrededor. Si no hay nada urgente, puedes comentar lo que observas
                o preguntar a los jugadores qué hacer.
                """.formatted(
                level.dimension().toString(),
                elyra.blockPosition().getX(),
                elyra.blockPosition().getY(),
                elyra.blockPosition().getZ(),
                elyra.getHealth(),
                elyra.getFoodData().getFoodLevel(),
                followTarget != null,
                combatEnabled,
                nearbyPlayers,
                nearbyCreatures
        );
    }
}
