package com.elyra;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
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
    private static boolean completed;

    private ElyraShelterController() {}

    /**
     * @return true while a shelter is being built, allowing the caller to pause
     *         ordinary roaming until the short construction sequence finishes.
     */
    public static boolean tick(ElyraPlayer elyra, boolean movementPaused) {
        if (movementPaused || !elyra.onGround()) return false;

        ServerLevel level = (ServerLevel) elyra.level();
        if (BUILD_QUEUE.isEmpty()) {
            if (completed || !shouldSeekShelter(level)) return false;
            if (countBuildBlocks(elyra) < REQUIRED_BLOCKS) return false;

            BlockPos origin = elyra.blockPosition();
            List<BlockPos> plan = createPlan(origin);
            if (!isSiteSuitable(level, origin, plan)) return false;

            buildOrigin = origin.immutable();
            BUILD_QUEUE.addAll(plan);
            buildCooldown = 0;
            elyra.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "Elyra: Voy a construir un refugio antes de que empeore el tiempo."));
        }

        if (buildCooldown-- > 0) return true;
        buildCooldown = BUILD_INTERVAL_TICKS;

        if (buildOrigin == null || elyra.blockPosition().distManhattan(buildOrigin) > 2) {
            resetBuild();
            return false;
        }

        BlockPos target = BUILD_QUEUE.remove(0);
        if (!level.getBlockState(target).isAir()) {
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
            completed = true;
            buildOrigin = null;
            elyra.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "Elyra: Refugio terminado. Ya tenemos un sitio donde resguardarnos."));
        }
        return true;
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

    private static boolean isSiteSuitable(ServerLevel level, BlockPos origin, List<BlockPos> plan) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos floor = origin.offset(dx, -1, dz);
                if (!level.hasChunkAt(floor)
                        || level.getBlockState(floor).getCollisionShape(level, floor).isEmpty()) {
                    return false;
                }

                for (int y = 0; y <= 3; y++) {
                    BlockPos clear = origin.offset(dx, y, dz);
                    if (!level.hasChunkAt(clear)) return false;
                    if (y == 0 && dx == 0 && dz == 0) continue;
                    if (y == 1 && dx == 0 && dz == 0) continue;
                    if (y == 2 && dx == 0 && dz == 0) continue;
                    if (!level.getBlockState(clear).isAir()) return false;
                }
            }
        }
        for (BlockPos target : plan) {
            if (!level.hasChunkAt(target) || !level.getBlockState(target).isAir()) return false;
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
        if (!BUILD_QUEUE.isEmpty()) return "Construyendo un refugio (" + (REQUIRED_BLOCKS - BUILD_QUEUE.size())
                + "/" + REQUIRED_BLOCKS + " bloques).";
        return completed ? "Refugio construido." : "Sin refugio construido.";
    }

    public static void reset() {
        resetBuild();
        completed = false;
    }

    private static void resetBuild() {
        BUILD_QUEUE.clear();
        buildOrigin = null;
        buildCooldown = 0;
    }
}
