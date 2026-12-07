package com.elyra;

import java.util.Comparator;
import java.util.List;
import java.util.stream.StreamSupport;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Tends existing vanilla crop plots: harvests ripe plants and replants them
 * using the matching seed/item through the normal server interaction path.
 */
public final class ElyraFarmingController {
    private static int cooldown;

    private ElyraFarmingController() {}

    public static void tick(ElyraPlayer elyra) {
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        cooldown = 40;

        ServerLevel level = (ServerLevel) elyra.level();
        BlockPos origin = elyra.blockPosition();
        BlockPos ripeCrop = StreamSupport.stream(BlockPos.betweenClosed(
                        origin.offset(-8, -3, -8), origin.offset(8, 3, 8)).spliterator(), false)
                .filter(pos -> level.hasChunkAt(pos))
                .filter(pos -> {
                    var state = level.getBlockState(pos);
                    return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
                })
                .min(Comparator.comparingDouble(pos -> origin.distSqr(pos)))
                .map(BlockPos::immutable)
                .orElse(null);

        if (ripeCrop == null) {
            plantNearbyEmptyFarmland(level, elyra, origin);
            return;
        }

        var ripeState = level.getBlockState(ripeCrop);
        if (!(ripeState.getBlock() instanceof CropBlock)) return;
        if (!elyra.mayInteract(level, ripeCrop)) return;

        if (elyra.gameMode.destroyBlock(ripeCrop)) {
            plantAt(level, elyra, ripeCrop.below(), ripeCrop);
        }
    }

    private static void plantNearbyEmptyFarmland(ServerLevel level, ElyraPlayer elyra, BlockPos origin) {
        BlockPos farmland = StreamSupport.stream(BlockPos.betweenClosed(
                        origin.offset(-6, -2, -6), origin.offset(6, 2, 6)).spliterator(), false)
                .filter(pos -> level.hasChunkAt(pos))
                .filter(pos -> level.getBlockState(pos).is(Blocks.FARMLAND))
                .filter(pos -> level.getBlockState(pos.above()).isAir())
                .min(Comparator.comparingDouble(pos -> origin.distSqr(pos)))
                .map(BlockPos::immutable)
                .orElse(null);

        if (farmland != null) plantAt(level, elyra, farmland, farmland.above());
    }

    private static void plantAt(ServerLevel level, ElyraPlayer elyra, BlockPos farmland, BlockPos cropPos) {
        if (!level.getBlockState(farmland).is(Blocks.FARMLAND)
                || !level.getBlockState(cropPos).isAir()) return;

        List<CropSeed> seeds = List.of(
                new CropSeed(Items.WHEAT_SEEDS, Blocks.WHEAT),
                new CropSeed(Items.CARROT, Blocks.CARROTS),
                new CropSeed(Items.POTATO, Blocks.POTATOES),
                new CropSeed(Items.BEETROOT_SEEDS, Blocks.BEETROOTS)
        );

        for (CropSeed seed : seeds) {
            int slot = findSeedSlot(elyra, seed.item());
            if (slot < 0) continue;
            ElyraSurvivalController.equipItem(elyra, seed.item());
            ItemStack held = elyra.getInventory().getSelectedItem();
            if (held.isEmpty() || !held.is(seed.item())) continue;

            BlockHitResult hit = new BlockHitResult(
                    new Vec3(farmland.getX() + 0.5, farmland.getY() + 1.0, farmland.getZ() + 0.5),
                    Direction.UP, farmland, false);
            InteractionResult result = elyra.gameMode.useItemOn(
                    elyra, level, held, InteractionHand.MAIN_HAND, hit);
            if (result.consumesAction()) return;
        }
    }

    private static int findSeedSlot(ElyraPlayer elyra, Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) return slot;
        }
        return -1;
    }

    private record CropSeed(Item item, net.minecraft.world.level.block.Block crop) {}
}
