package com.elyra;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.rabbit.Rabbit;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class ElyraAIController {

    private static final int THINK_INTERVAL_TICKS = 20 * 60 * 3;
    private static final double FOLLOW_DISTANCE = 2.4;
    private static final double MOVE_SPEED = 0.12;
    private static final double ATTACK_RANGE_SQR = 3.4 * 3.4;
    private static final int PATH_REFRESH_TICKS = 10;
    private static final int MAX_PATH_NODES = 600;

    private static int ticksUntilNextThought = THINK_INTERVAL_TICKS;
    private static int combatCooldown;
    private static int pathRefresh;
    private static UUID followTarget;
    private static boolean combatEnabled = true;
    private static boolean autonomyPaused;
    private static BlockPos roamTarget;
    private static int roamDecisionTicks;
    private static final Random RANDOM = new Random();
    private static final List<String> recentConversation = new ArrayList<>();
    private static List<BlockPos> currentPath = new ArrayList<>();
    private static BlockPos lastPathGoal;
    private static final AtomicBoolean THINKING = new AtomicBoolean(false);
    private static final Deque<ChatRequest> CHAT_QUEUE = new ArrayDeque<>();
    private static boolean chatProcessing;
    private static boolean memoryLoaded;
    private static String lastVisitedArea;

    private ElyraAIController() {}

    public static void onPlayerChat(ServerChatEvent event) {
        ServerPlayer caller = event.getPlayer();
        if (caller instanceof ElyraPlayer) {
            return;
        }

        String rawText = event.getRawText();
        boolean namedCall = isCallingElyra(rawText);
        MinecraftServer server = ((ServerLevel) caller.level()).getServer();
        ElyraPlayer nearbyElyra = findElyra(server);
        boolean nearbyPlayer = nearbyElyra != null && caller.level() == nearbyElyra.level()
                && caller.distanceToSqr(nearbyElyra) <= 24.0 * 24.0;
        if (!namedCall && !nearbyPlayer) return;
        ElyraPlayer elyra = findElyra(server);
        if (elyra == null) {
            return;
        }

        if (namedCall) event.setCanceled(true);

        String request = namedCall
                ? rawText.replaceFirst("(?iu)^\\s*elyra\\b[\\s,:;.!¿?¡-]*", "").trim()
                : rawText.trim();
        remember(caller.getName().getString() + ": " + request);
        String normalized = normalize(request);
        String actionNote = "No has ejecutado ninguna acción física.";

        if (containsAny(normalized, "sigueme", "ven conmigo", "ven aqui", "acercate", "acercate a mi")
                || normalized.matches("(?s).*\\bven\\b.*")) {
            followTarget = caller.getUUID();
            autonomyPaused = false;
            clearPath();
            actionNote = "Has empezado a seguir a " + caller.getName().getString() + ".";
        } else if (containsAny(normalized, "deja de seguir")) {
            followTarget = null;
            autonomyPaused = false;
            roamTarget = null;
            clearPath();
            actionNote = "Has dejado de seguir al jugador y vuelves a explorar por tu cuenta.";
        } else if (containsAny(normalized, "parate", "detente", "quieta", "espera", "stop")
                || normalized.matches("(?s).*\\bpara\\b.*")) {
            followTarget = null;
            autonomyPaused = true;
            roamTarget = null;
            clearPath();
            actionNote = "Te has detenido y has pausado el movimiento autónomo.";
        } else if (containsAny(normalized, "explora", "continua", "reanuda", "sigue explorando")) {
            followTarget = null;
            autonomyPaused = false;
            roamTarget = null;
            clearPath();
            actionNote = "Has reanudado la exploración autónoma.";
        }

        if (containsAny(normalized, "deja de atacar", "no ataques", "calma", "desactiva combate")) {
            combatEnabled = false;
            actionNote += " Has desactivado el combate automático.";
        } else if (containsAny(normalized, "ataca", "defiend", "defensa", "protege", "proteger", "ayudame", "ayudame", "combate")) {
            combatEnabled = true;
            autonomyPaused = false;
            actionNote += " Has activado la defensa automática contra monstruos cercanos.";
        }

        String observation = """
                Un jugador está hablando contigo.
                Tipo de llamada: %s
                Conversación reciente:
                %s
                Jugador: %s
                Mensaje: %s
                Acción aplicada por el mod: %s
                Estado: %s
                Objeto o bloque al que mira el jugador: %s
                Responde en español, de forma natural, breve y con personalidad.
                No digas que has hecho algo distinto de la acción indicada.
                """.formatted(
                namedCall ? "Ha dicho tu nombre" : "Está cerca y no necesita decir tu nombre",
                conversationContext(),
                caller.getName().getString(),
                request.isBlank() ? "Te ha saludado." : request,
                actionNote,
                observe(elyra),
                describeLookedAtBlock(caller)
        );

        CHAT_QUEUE.addLast(new ChatRequest(caller.getUUID(), observation));
        processChatQueue(server);
    }

    private static String describeLookedAtBlock(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(6.0));
        var hit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));

        if (hit.getType() != HitResult.Type.BLOCK) {
            return "El jugador no está mirando directamente a ningún bloque a menos de 6 bloques.";
        }

        BlockPos pos = hit.getBlockPos();
        var state = level.getBlockState(pos);
        return state.getBlock().getName().getString()
                + " [" + BuiltInRegistries.BLOCK.getKey(state.getBlock()) + "]"
                + " en X=" + pos.getX() + ", Y=" + pos.getY() + ", Z=" + pos.getZ()
                + ". Si no sabes qué hace ese bloque por su nombre, pregunta al jugador; no inventes su función.";
    }

    private static void processChatQueue(MinecraftServer server) {
        if (chatProcessing || CHAT_QUEUE.isEmpty() || !THINKING.compareAndSet(false, true)) {
            return;
        }

        ChatRequest next = CHAT_QUEUE.peekFirst();
        if (next == null) {
            THINKING.set(false);
            return;
        }

        chatProcessing = true;
        ElyraAIClient.think(next.observation()).whenComplete((response, error) ->
                server.execute(() -> {
                    CHAT_QUEUE.pollFirst();
                    chatProcessing = false;
                    THINKING.set(false);

                    ServerPlayer recipient = server.getPlayerList().getPlayer(next.playerId());
                    if (recipient != null) {
                        if (error != null) {
                            recipient.sendSystemMessage(Component.literal(
                                    "Elyra: Ahora mismo no puedo responder: " + errorMessage(error)));
                        } else if (response != null) {
                            applyDecision(server, response.action());
                            String spoken = response.response().trim();
                            if (!spoken.isBlank() && !spoken.equalsIgnoreCase("[silencio]")) {
                                remember("Elyra: " + spoken);
                                server.getPlayerList().broadcastSystemMessage(
                                        Component.literal("Elyra: " + spoken), false);
                            }
                        }
                    }
                    processChatQueue(server);
                })
        );
    }

    private record ChatRequest(UUID playerId, String observation) {}

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ElyraPlayer elyra = findElyra(server);

        if (elyra == null) {
            ticksUntilNextThought = THINK_INTERVAL_TICKS;
            followTarget = null;
            combatEnabled = true;
            autonomyPaused = false;
            roamTarget = null;
            clearPath();
            lastVisitedArea = null;
            ElyraSurvivalController.reset();
            return;
        }

        ElyraSurvivalController.tick(elyra, autonomyPaused || followTarget != null);
        if (!memoryLoaded) {
            recentConversation.addAll(ElyraMemoryStore.load());
            memoryLoaded = true;
        }
        recordCurrentArea(elyra);

        updateMovement(elyra, server);
        updateCombat(elyra);

        if (THINKING.get() || chatProcessing || !CHAT_QUEUE.isEmpty()) {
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
                    } else if (response != null) {
                        applyDecision(server, response.action());
                        String spoken = response.response().trim();
                        if (!spoken.isBlank() && !spoken.equalsIgnoreCase("[silencio]")) {
                            remember("Elyra: " + spoken);
                            server.getPlayerList().broadcastSystemMessage(
                                    Component.literal("Elyra: " + spoken), false);
                        }
                    }
                })
        );
    }

    private static void recordCurrentArea(ElyraPlayer elyra) {
        BlockPos position = elyra.blockPosition();
        int chunkX = Math.floorDiv(position.getX(), 16);
        int chunkZ = Math.floorDiv(position.getZ(), 16);
        String key = elyra.level().dimension() + ":" + chunkX + ":" + chunkZ;
        if (key.equals(lastVisitedArea)) return;
        lastVisitedArea = key;
        ElyraWorldMemoryStore.recordVisit(
                elyra.level().dimension().toString(), chunkX, chunkZ);
    }

    private static void applyDecision(MinecraftServer server, String action) {
        ElyraPlayer elyra = findElyra(server);
        if (elyra == null || action == null) return;

        switch (action) {
            case "EXPLORE", "RESUME" -> {
                followTarget = null;
                autonomyPaused = false;
                roamTarget = null;
                clearPath();
            }
            case "FOLLOW_NEAREST" -> server.getPlayerList().getPlayers().stream()
                    .filter(player -> player != elyra && player.level() == elyra.level())
                    .min(Comparator.comparingDouble(elyra::distanceToSqr))
                    .ifPresent(player -> {
                        followTarget = player.getUUID();
                        autonomyPaused = false;
                        clearPath();
                    });
            case "DEFEND" -> {
                combatEnabled = true;
                autonomyPaused = false;
            }
            case "REST" -> {
                followTarget = null;
                autonomyPaused = true;
                roamTarget = null;
                clearPath();
            }
            case "STOP_COMBAT" -> combatEnabled = false;
            default -> { }
        }
    }

    private static void updateMovement(ElyraPlayer elyra, MinecraftServer server) {
        LivingEntity movementTarget = null;
        double stoppingDistance = FOLLOW_DISTANCE;

        if (combatEnabled && !autonomyPaused) {
            Monster enemy = findNearestMonster(elyra, 10.0);
            if (enemy != null) {
                movementTarget = enemy;
                stoppingDistance = 2.2;
            } else if (ElyraSurvivalController.shouldHuntForFood(elyra)) {
                movementTarget = findNearestFoodAnimal(elyra, 10.0);
                if (movementTarget != null) stoppingDistance = 2.2;
            }
        }

        if (movementTarget == null && followTarget != null) {
            ServerPlayer player = server.getPlayerList().getPlayer(followTarget);
            if (player == null || player.level() != elyra.level()) {
                followTarget = null;
                clearPath();
            } else {
                movementTarget = player;
            }
        }

        if (autonomyPaused && movementTarget == null) return;

        BlockPos goal;
        if (movementTarget != null) {
            goal = BlockPos.containing(movementTarget.getX(), movementTarget.getY(), movementTarget.getZ());
            roamTarget = null;
        } else {
            BlockPos survivalGoal = ElyraSurvivalController.getNavigationTarget(elyra);
            if (survivalGoal != null) {
                goal = survivalGoal;
                stoppingDistance = 1.0;
                roamTarget = null;
            } else {
                if (roamTarget == null || --roamDecisionTicks <= 0
                        || elyra.blockPosition().distManhattan(roamTarget) <= 1) {
                    roamTarget = chooseRoamTarget((ServerLevel) elyra.level(), elyra.blockPosition());
                    roamDecisionTicks = 80 + RANDOM.nextInt(121);
                    clearPath();
                }
                if (roamTarget == null) return;
                goal = roamTarget;
                stoppingDistance = 1.0;
            }
        }

        double dx = goal.getX() + 0.5 - elyra.getX();
        double dz = goal.getZ() + 0.5 - elyra.getZ();
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);

        if (movementTarget != null && horizontalDistance <= stoppingDistance) {
            faceEntity(elyra, movementTarget);
            clearPath();
            return;
        }
        if (movementTarget == null && horizontalDistance <= stoppingDistance) {
            roamTarget = null;
            clearPath();
            return;
        }

        if (--pathRefresh <= 0 || currentPath.isEmpty()
                || lastPathGoal == null || lastPathGoal.distManhattan(goal) > 2) {
            currentPath = findPath((ServerLevel) elyra.level(),
                    BlockPos.containing(elyra.getX(), elyra.getY(), elyra.getZ()), goal);
            lastPathGoal = goal;
            pathRefresh = PATH_REFRESH_TICKS;
        }

        while (!currentPath.isEmpty()) {
            BlockPos waypoint = currentPath.get(0);
            double wx = waypoint.getX() + 0.5 - elyra.getX();
            double wz = waypoint.getZ() + 0.5 - elyra.getZ();
            if (Math.sqrt(wx * wx + wz * wz) < 0.35
                    && Math.abs(waypoint.getY() - elyra.getY()) < 1.1) currentPath.remove(0);
            else break;
        }
        if (currentPath.isEmpty()) return;

        BlockPos waypoint = currentPath.get(0);
        double moveX = waypoint.getX() + 0.5 - elyra.getX();
        double moveZ = waypoint.getZ() + 0.5 - elyra.getZ();
        double distance = Math.sqrt(moveX * moveX + moveZ * moveZ);
        if (distance < 0.001) return;

        float yaw = (float) (Math.atan2(-moveX, moveZ) * (180.0 / Math.PI));
        elyra.setYRot(yaw);
        elyra.setYHeadRot(yaw);
        elyra.setYBodyRot(yaw);

        if (waypoint.getY() > elyra.blockPosition().getY()
                && distance < 0.9 && elyra.onGround()) {
            Vec3 velocity = elyra.getDeltaMovement();
            elyra.setDeltaMovement(velocity.x, 0.42, velocity.z);
        }

        double step = Math.min(MOVE_SPEED, distance);
        elyra.move(MoverType.SELF, new Vec3(moveX / distance * step, 0.0, moveZ / distance * step));
    }

    private static BlockPos chooseRoamTarget(ServerLevel level, BlockPos origin) {
        for (int attempt = 0; attempt < 30; attempt++) {
            int x = origin.getX() + RANDOM.nextInt(17) - 8;
            int z = origin.getZ() + RANDOM.nextInt(17) - 8;
            int y = origin.getY() + RANDOM.nextInt(7) - 3;
            BlockPos candidate = new BlockPos(x, y, z);
            if (isWalkable(level, candidate) && candidate.distManhattan(origin) >= 4) return candidate;
        }
        return null;
    }

    private static List<BlockPos> findPath(ServerLevel level, BlockPos start, BlockPos goal) {
        if (start.equals(goal)) {
            return new ArrayList<>();
        }

        PriorityQueue<PathNode> open = new PriorityQueue<>(Comparator.comparingDouble(PathNode::score));
        Map<BlockPos, Double> costs = new HashMap<>();
        Map<BlockPos, BlockPos> parents = new HashMap<>();
        Set<BlockPos> closed = new HashSet<>();

        open.add(new PathNode(start, heuristic(start, goal)));
        costs.put(start, 0.0);

        int visited = 0;
        while (!open.isEmpty() && visited++ < MAX_PATH_NODES) {
            PathNode current = open.poll();
            BlockPos currentPos = current.position();

            if (!closed.add(currentPos)) {
                continue;
            }

            if (currentPos.distManhattan(goal) <= 1) {
                return reconstructPath(parents, start, currentPos);
            }

            for (int[] direction : HORIZONTAL_DIRECTIONS) {
                int x = currentPos.getX() + direction[0];
                int z = currentPos.getZ() + direction[1];

                for (int dy : new int[]{0, 1, -1}) {
                    BlockPos next = new BlockPos(x, currentPos.getY() + dy, z);
                    if (closed.contains(next) || !isWalkable(level, next)) {
                        continue;
                    }

                    double newCost = costs.get(currentPos) + 1.0 + Math.abs(dy) * 0.65;
                    if (newCost >= costs.getOrDefault(next, Double.POSITIVE_INFINITY)) {
                        continue;
                    }

                    costs.put(next, newCost);
                    parents.put(next, currentPos);
                    open.add(new PathNode(next, newCost + heuristic(next, goal)));
                }
            }
        }

        return new ArrayList<>();
    }

    private static final int[][] HORIZONTAL_DIRECTIONS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}
    };

    private static boolean isWalkable(ServerLevel level, BlockPos feet) {
        BlockPos head = feet.above();
        BlockPos floor = feet.below();
        if (!level.hasChunkAt(feet) || !level.hasChunkAt(head) || !level.hasChunkAt(floor)) return false;

        BlockState feetState = level.getBlockState(feet);
        BlockState headState = level.getBlockState(head);
        BlockState floorState = level.getBlockState(floor);
        if (isHazard(feetState) || isHazard(headState) || isHazard(floorState)) return false;
        if (!feetState.getFluidState().isEmpty() || !headState.getFluidState().isEmpty()) return false;

        return feetState.getCollisionShape(level, feet).isEmpty()
                && headState.getCollisionShape(level, head).isEmpty()
                && !floorState.getCollisionShape(level, floor).isEmpty();
    }

    private static boolean isHazard(BlockState state) {
        return state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POWDER_SNOW)
                || state.getFluidState().is(FluidTags.LAVA);
    }

    private static double heuristic(BlockPos from, BlockPos to) {
        return Math.abs(from.getX() - to.getX())
                + Math.abs(from.getZ() - to.getZ())
                + Math.abs(from.getY() - to.getY()) * 1.5;
    }

    private static List<BlockPos> reconstructPath(
            Map<BlockPos, BlockPos> parents, BlockPos start, BlockPos end) {
        List<BlockPos> path = new ArrayList<>();
        BlockPos cursor = end;
        while (!cursor.equals(start)) {
            path.add(0, cursor);
            cursor = parents.get(cursor);
            if (cursor == null) {
                return new ArrayList<>();
            }
        }
        return path;
    }

    private static void updateCombat(ElyraPlayer elyra) {
        if (!combatEnabled || autonomyPaused || combatCooldown-- > 0) {
            return;
        }

        combatCooldown = 10;
        LivingEntity target = findNearestMonster(elyra, 4.0);
        if (target == null && ElyraSurvivalController.shouldHuntForFood(elyra)) {
            target = findNearestFoodAnimal(elyra, 4.0);
        }
        if (target == null) return;

        ElyraSurvivalController.equipBestArmor(elyra);
        ElyraSurvivalController.equipBestWeapon(elyra);
        faceEntity(elyra, target);
        if (elyra.getAttackStrengthScale(0.5F) >= 1.0F) {
            elyra.attack(target);
        }
    }

    private static LivingEntity findNearestFoodAnimal(ElyraPlayer elyra, double radius) {
        ServerLevel level = (ServerLevel) elyra.level();
        double radiusSqr = radius * radius;
        return level.getEntitiesOfClass(
                        LivingEntity.class,
                        elyra.getBoundingBox().inflate(radius),
                        entity -> entity.isAlive()
                                && (entity instanceof Cow || entity instanceof Pig
                                || entity instanceof Sheep || entity instanceof Chicken
                                || entity instanceof Rabbit)
                ).stream()
                .filter(animal -> elyra.distanceToSqr(animal) <= radiusSqr)
                .min(Comparator.comparingDouble(animal -> elyra.distanceToSqr(animal)))
                .orElse(null);
    }

    private static Monster findNearestMonster(ElyraPlayer elyra, double radius) {
        ServerLevel level = (ServerLevel) elyra.level();
        double radiusSqr = radius * radius;
        return level.getEntitiesOfClass(
                        Monster.class,
                        elyra.getBoundingBox().inflate(radius),
                        Monster::isAlive
                ).stream()
                .filter(monster -> elyra.distanceToSqr(monster) <= radiusSqr)
                .min(Comparator.comparingDouble(monster -> elyra.distanceToSqr(monster)))
                .orElse(null);
    }

    private static void faceEntity(ElyraPlayer elyra, LivingEntity target) {
        double dx = target.getX() - elyra.getX();
        double dy = target.getEyeY() - elyra.getEyeY();
        double dz = target.getZ() - elyra.getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.atan2(-dx, dz) * (180.0 / Math.PI));
        float pitch = (float) (-Math.atan2(dy, horizontal) * (180.0 / Math.PI));
        elyra.setYRot(yaw);
        elyra.setYHeadRot(yaw);
        elyra.setYBodyRot(yaw);
        elyra.setXRot(pitch);
    }

    private static void clearPath() {
        currentPath.clear();
        lastPathGoal = null;
        pathRefresh = 0;
    }

    private record PathNode(BlockPos position, double score) {}

    private static void remember(String line) {
        if (line == null || line.isBlank()) return;
        recentConversation.add(line.trim());
        while (recentConversation.size() > 40) recentConversation.remove(0);
        ElyraMemoryStore.save(recentConversation);
    }

    private static String conversationContext() {
        return recentConversation.isEmpty()
                ? "Todavía no hay conversación previa."
                : String.join("\n", recentConversation);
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

        Vec3 eye = elyra.getEyePosition();
        Vec3 lookEnd = eye.add(elyra.getLookAngle().scale(6.0));
        var blockHit = level.clip(new ClipContext(
                eye, lookEnd, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, elyra
        ));
        String lookedAtBlock;
        if (blockHit.getType() == HitResult.Type.BLOCK) {
            BlockPos lookedPos = blockHit.getBlockPos();
            var state = level.getBlockState(lookedPos);
            lookedAtBlock = "Bloque que tienes delante (hasta 6 bloques): "
                    + state.getBlock().getName().getString()
                    + " [" + BuiltInRegistries.BLOCK.getKey(state.getBlock()) + "]"
                    + " en X=" + lookedPos.getX()
                    + ", Y=" + lookedPos.getY()
                    + ", Z=" + lookedPos.getZ();
        } else {
            lookedAtBlock = "No estás mirando directamente a ningún bloque cercano.";
        }

        long timeOfDay = Math.floorMod(level.getDefaultClockTime(), 24000L);
        String timeLabel = timeOfDay < 12000 ? "Día" : "Noche";
        String weatherLabel = level.isThundering() ? "Tormenta eléctrica"
                : level.isRaining() ? "Lluvia" : "Tiempo despejado";

        String nearbyCreatures = level.getEntitiesOfClass(
                        LivingEntity.class,
                        elyra.getBoundingBox().inflate(12),
                        entity -> entity != elyra && entity.isAlive()
                ).stream()
                .limit(10)
                .map(entity -> "%s%s (a %.1f bloques)".formatted(
                        entity.getName().getString(),
                        entity instanceof Monster ? " [hostil]"
                                : entity instanceof Cow || entity instanceof Pig
                                || entity instanceof Sheep || entity instanceof Chicken
                                || entity instanceof Rabbit ? " [animal]" : "",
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
                - Momento del día: %s (tick del día: %d)
                - Tiempo: %s
                - Posición: X=%d, Y=%d, Z=%d
                - Salud: %.1f de 20
                - Hambre: %d de 20
                - Seguimiento activo: %s
                - Defensa automática: %s
                - Conversación reciente: %s
                - %s
                - %s
                - %s
                - Inventario: %s
                - Objetivo actual: %s
                - Memoria del mundo: %s

                Esta llamada es una observación periódica, no una orden de hablar.
                Comenta solo si ocurre algo relevante, peligroso o interesante.
                Si no tienes nada natural que aportar, responde exactamente [silencio].
                No anuncies acciones que el controlador no haya ejecutado.
                """.formatted(
                level.dimension().toString(),
                timeLabel,
                timeOfDay,
                weatherLabel,
                elyra.blockPosition().getX(),
                elyra.blockPosition().getY(),
                elyra.blockPosition().getZ(),
                elyra.getHealth(),
                elyra.getFoodData().getFoodLevel(),
                followTarget != null,
                combatEnabled,
                conversationContext(),
                nearbyPlayers,
                nearbyCreatures,
                lookedAtBlock,
                ElyraSurvivalController.describeInventory(elyra),
                ElyraSurvivalController.currentTask(elyra),
                ElyraWorldMemoryStore.summary()
        );
    }
}
