package com.elyra;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerLevel;

/**
 * Builds a compact emergency shelter from blocks Elyra has actually collected.
 * Placement is deliberately server-side and consumes the matching inventory item.
 */
public final class ElyraShelterController {
    private static final int REQUIRED_BLOCKS = 23;
    private static final int BUILD_INTERVAL_TICKS = 5;

    private static final List<BlockPos> BUILD_QUEUE = new ArrayList<>();
    private static BlockPos buildOrigin;
    private static int buildCooldown;
    private static int siteSearchCooldown;
    private static boolean completed;
    private static boolean doorPlaced;
    private static int doorSearchCooldown;

    private ElyraShelterController() {}

    /**
     * @return true while a shelter is being built, allowing the caller to pause
     *         ordinary roaming until the short construction sequence finishes.
     */
    public static boolean tick(ElyraPlayer elyra, boolean movementPaused) {
        if (movementPaused || !elyra.onGround()) return false;

        ServerLevel level = (ServerLevel) elyra.level();
        if (completed) {
            if (!doorPlaced && shouldSeekShelter(level) && doorSearchCooldown-- <= 0) {
                doorSearchCooldown = 40;
                BlockPos home = ElyraWorldMemoryStore.homePosition(level.dimension().toString());
                if (home != null) doorPlaced = placeDoor(level, elyra, home);
            }
            return false;
        }
        if (BUILD_QUEUE.isEmpty() && buildOrigin == null) {
            if (!shouldSeekShelter(level)) return false;
            if (countBuildBlocks(elyra) < REQUIRED_BLOCKS) return false;
            if (siteSearchCooldown > 0) {
                siteSearchCooldown--;
                return false;
            }

            BlockPos site = findSuitableSite(level, elyra.blockPosition(), elyra);
            if (site == null) {
                siteSearchCooldown = 200;
                return false;
            }

            buildOrigin = site.immutable();
            BUILD_QUEUE.addAll(createPlan(site));
            buildCooldown = 0;
            elyra.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "Elyra: Voy a buscar un terreno despejado y preparar un refugio."));
        }

        if (buildOrigin == null) return false;
        if (elyra.distanceToSqr(buildOrigin.getX() + 0.5, buildOrigin.getY(), buildOrigin.getZ() + 0.5) > 4.0) {
            return false;
        }

        if (buildCooldown-- > 0) return true;
        buildCooldown = BUILD_INTERVAL_TICKS;

        BlockPos target = BUILD_QUEUE.remove(0);
        if (!elyra.mayInteract(level, target) || !level.getBlockState(target).isAir()) {
            resetBuild();
            return false;
        }

        ItemStack material = findBuildMaterial(elyra);
        if (material == null) {
            resetBuild();
            return false;
        }

        BlockState state = ((BlockItem) material.getItem()).getBlock().defaultBlockState();
        if (state.getCollisionShape(level, target).isEmpty()) {
            resetBuild();
            return false;
        }

        level.setBlock(target, state, 3);
        material.shrink(1);
        elyra.getInventory().setChanged();

        if (BUILD_QUEUE.isEmpty()) {
            BlockPos completedAt = buildOrigin;
            completed = true;
            buildOrigin = null;
            doorPlaced = placeDoor(level, elyra, completedAt);
            ElyraWorldMemoryStore.setHome(
                    level.dimension().toString(),
                    completedAt.getX(), completedAt.getY(), completedAt.getZ());
            ElyraWorldMemoryStore.recordMilestone(
                    "Refugio construido en " + level.dimension()
                            + " en X=" + completedAt.getX()
                            + ", Y=" + completedAt.getY()
                            + ", Z=" + completedAt.getZ());
            elyra.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "Elyra: Refugio terminado. Ya tenemos un sitio donde resguardarnos."));
        }
        return true;
    }

    public static BlockPos getHomeNavigationTarget(ElyraPlayer elyra) {
        ServerLevel level = (ServerLevel) elyra.level();
        long time = Math.floorMod(level.getDefaultClockTime(), 24000L);
        if (time < 12500L && !level.isRaining() && !level.isThundering()) return null;

        BlockPos home = ElyraWorldMemoryStore.homePosition(level.dimension().toString());
        if (home == null) return null;

        // The north wall has a two-block doorway; guide Elyra to its threshold.
        BlockPos entrance = home.offset(0, 0, -1);
        return elyra.distanceToSqr(entrance.getX() + 0.5, entrance.getY(), entrance.getZ() + 0.5) > 16.0
                ? entrance : null;
    }

    /**
     * Uses any tagged wooden door, including doors supplied by Macaw's Doors.
     */
    private static boolean placeDoor(ServerLevel level, ElyraPlayer elyra, BlockPos home) {
        BlockPos entrance = home.offset(0, 0, -1);
        BlockPos floor = entrance.below();
        if (!level.hasChunkAt(entrance) || !level.hasChunkAt(floor)
                || !elyra.mayInteract(level, entrance) || !elyra.mayInteract(level, floor)) return false;
        BlockState entranceState = level.getBlockState(entrance);
        if (!entranceState.isAir()) return entranceState.is(BlockTags.WOODEN_DOORS);
        if (!level.getBlockState(entrance.above()).isAir()
                || level.getBlockState(floor).getCollisionShape(level, floor).isEmpty()) return false;

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty() || !stack.is(ItemTags.WOODEN_DOORS)) continue;
            ElyraSurvivalController.equipItem(elyra, stack.getItem());
            ItemStack door = elyra.getInventory().getSelectedItem();
            if (door.isEmpty() || !door.is(ItemTags.WOODEN_DOORS)) continue;

            BlockHitResult hit = new BlockHitResult(
                    new Vec3(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5),
                    Direction.UP, floor, false);
            InteractionResult result = elyra.gameMode.useItemOn(
                    elyra, level, door, InteractionHand.MAIN_HAND, hit);
            if (result.consumesAction()) {
                elyra.getInventory().setChanged();
                return true;
            }
        }
        return false;
    }

    private static boolean shouldSeekShelter(ServerLevel level) {
        long time = Math.floorMod(level.getDefaultClockTime(), 24000L);
        return time >= 12500L || level.isRaining() || level.isThundering();
    }

    private static List<BlockPos> createPlan(BlockPos origin) {
        List<BlockPos> result = new ArrayList<>(REQUIRED_BLOCKS);

        // Two-block-high perimeter, leaving a two-block doorway on the north side.
        for (int y = 1; y <= 2; y++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dx) != 1 && Math.abs(dz) != 1) continue;
                    if (dx == 0 && dz == -1) continue;
                    result.add(origin.offset(dx, y, dz));
                }
            }
        }

        // Flat roof.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                result.add(origin.offset(dx, 3, dz));
            }
        }
        return result;
    }

    /** Returns the closest safe, flat 3x3 footprint within Elyra's local search area. */
    private static BlockPos findSuitableSite(ServerLevel level, BlockPos origin, ElyraPlayer elyra) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    BlockPos candidate = origin.offset(dx, dy, dz);
                    double distance = origin.distSqr(candidate);
                    if (distance > 64.0 || distance >= bestDistance) continue;
                    List<BlockPos> plan = createPlan(candidate);
                    if (isSiteSuitable(level, candidate, plan, elyra)) {
                        best = candidate.immutable();
                        bestDistance = distance;
                    }
                }
            }
        }
        return best;
    }

    /** Returns the build site as a navigation target until Elyra reaches it. */
    public static BlockPos getNavigationTarget(ElyraPlayer elyra) {
        if (buildOrigin == null) return null;
        if (!BUILD_QUEUE.isEmpty()
                && elyra.distanceToSqr(buildOrigin.getX() + 0.5, buildOrigin.getY(), buildOrigin.getZ() + 0.5) <= 4.0) {
            // Keep Elyra still while she places the walls and roof.
            return elyra.blockPosition();
        }
        return buildOrigin;
    }

    private static boolean isSiteSuitable(ServerLevel level, BlockPos origin, List<BlockPos> plan, ElyraPlayer elyra) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos floor = origin.offset(dx, -1, dz);
                if (!level.hasChunkAt(floor) || !elyra.mayInteract(level, floor)
                        || level.getBlockState(floor).getCollisionShape(level, floor).isEmpty()) {
                    return false;
                }

                for (int y = 0; y <= 3; y++) {
                    BlockPos clear = origin.offset(dx, y, dz);
                    if (!level.hasChunkAt(clear) || !elyra.mayInteract(level, clear)) return false;
                    if (y == 0 && dx == 0 && dz == 0) continue;
                    if (y == 1 && dx == 0 && dz == 0) continue;
                    if (y == 2 && dx == 0 && dz == 0) continue;
                    if (!level.getBlockState(clear).isAir()) return false;
                }
            }
        }
        for (BlockPos target : plan) {
            if (!level.hasChunkAt(target) || !elyra.mayInteract(level, target)
                    || !level.getBlockState(target).isAir()) return false;
        }
        return true;
    }

    private static int countBuildBlocks(ElyraPlayer elyra) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem
                    && (stack.is(ItemTags.PLANKS)
                    || stack.is(net.minecraft.world.item.Items.COBBLESTONE)
                    || stack.is(net.minecraft.world.item.Items.STONE)
                    || stack.is(net.minecraft.world.item.Items.DIRT))) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static ItemStack findBuildMaterial(ElyraPlayer elyra) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) continue;
            if (stack.is(ItemTags.PLANKS)
                    || stack.is(net.minecraft.world.item.Items.COBBLESTONE)
                    || stack.is(net.minecraft.world.item.Items.STONE)
                    || stack.is(net.minecraft.world.item.Items.DIRT)) {
                return stack;
            }
        }
        return null;
    }

    public static String status() {
        if (buildOrigin != null && BUILD_QUEUE.isEmpty()) return "Preparando el terreno para el refugio.";
        if (!BUILD_QUEUE.isEmpty()) return "Construyendo un refugio (" + (REQUIRED_BLOCKS - BUILD_QUEUE.size())
                + "/" + REQUIRED_BLOCKS + " bloques).";
        return completed ? "Refugio construido." : "Sin refugio construido.";
    }

    public static void reset() {
        resetBuild();
        completed = ElyraWorldMemoryStore.hasHome();
        doorPlaced = false;
        doorSearchCooldown = 0;
    }

    private static void resetBuild() {
        BUILD_QUEUE.clear();
        buildOrigin = null;
        buildCooldown = 0;
        siteSearchCooldown = 0;
    }
}
