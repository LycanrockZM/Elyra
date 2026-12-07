package com.elyra;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.StreamSupport;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Tends nearby vanilla and selected Farmer's Delight crops using normal
 * server-side block interactions, preserving each crop's harvest behavior.
 */
public final class ElyraFarmingController {
    private static int cooldown;
    private static String lastTask;

    private ElyraFarmingController() {}

    public static void tick(ElyraPlayer elyra) {
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        cooldown = 40;
        lastTask = null;

        ServerLevel level = (ServerLevel) elyra.level();
        BlockPos origin = elyra.blockPosition();
        BlockPos ripeCrop = StreamSupport.stream(BlockPos.betweenClosed(
                        origin.offset(-4, -2, -4), origin.offset(4, 2, 4)).spliterator(), false)
                .filter(pos -> level.hasChunkAt(pos) && origin.distSqr(pos) <= 20.25)
                .filter(pos -> {
                    var state = level.getBlockState(pos);
                    return isMatureCrop(state);
                })
                .map(BlockPos::immutable)
                .min(Comparator.comparingDouble(pos -> origin.distSqr(pos)))
                .orElse(null);

        if (ripeCrop == null) {
            prepareNearbyFarmland(level, elyra, origin);
            plantNearbyEmptyFarmland(level, elyra, origin);
            return;
        }

        var ripeState = level.getBlockState(ripeCrop);
        if (!elyra.mayInteract(level, ripeCrop)) return;

        if (isFarmerDelightTomato(ripeState.getBlock())) {
            harvestTomato(level, elyra, ripeCrop);
            return;
        }
        if (!(ripeState.getBlock() instanceof CropBlock)) return;

        Item preferredSeed = seedForCrop(ripeState.getBlock());
        if (elyra.gameMode.destroyBlock(ripeCrop)) {
            lastTask = "Cosechando cultivos.";
            plantAt(level, elyra, ripeCrop.below(), ripeCrop, preferredSeed);
        }
    }

    private static void prepareNearbyFarmland(ServerLevel level, ElyraPlayer elyra, BlockPos origin) {
        if (elyra.getInventory().getFreeSlot() < 0) return;
        if (!ElyraSurvivalController.hasToolInTag(elyra, ItemTags.HOES)) return;

        BlockPos soil = StreamSupport.stream(BlockPos.betweenClosed(
                        origin.offset(-4, -2, -4), origin.offset(4, 2, 4)).spliterator(), false)
                .filter(pos -> level.hasChunkAt(pos) && origin.distSqr(pos) <= 20.25)
                .filter(pos -> level.getBlockState(pos).is(Blocks.DIRT)
                        || level.getBlockState(pos).is(Blocks.GRASS_BLOCK))
                .filter(pos -> level.getBlockState(pos.above()).isAir())
                .filter(pos -> hasWaterNearby(level, pos))
                .map(BlockPos::immutable)
                .min(Comparator.comparingDouble(pos -> origin.distSqr(pos)))
                .orElse(null);
        if (soil == null || !elyra.mayInteract(level, soil)) return;

        ElyraSurvivalController.equipBestHoe(elyra);
        ItemStack hoe = elyra.getInventory().getSelectedItem();
        if (hoe.isEmpty() || !hoe.is(ItemTags.HOES)) return;

        BlockHitResult hit = new BlockHitResult(
                new Vec3(soil.getX() + 0.5, soil.getY() + 1.0, soil.getZ() + 0.5),
                Direction.UP, soil, false);
        InteractionResult result = elyra.gameMode.useItemOn(
                elyra, level, hoe, InteractionHand.MAIN_HAND, hit);
        if (result.consumesAction() && level.getBlockState(soil).is(Blocks.FARMLAND)) {
            lastTask = "Preparando tierra para cultivar.";
            plantAt(level, elyra, soil, soil.above(), null);
        }
    }

    private static boolean hasWaterNearby(ServerLevel level, BlockPos soil) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > 4) continue;
                BlockPos water = soil.offset(dx, 0, dz);
                if (level.hasChunkAt(water) && level.getBlockState(water).is(Blocks.WATER)) return true;
            }
        }
        return false;
    }

    private static int countItem(ElyraPlayer elyra, Item item) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static void plantNearbyEmptyFarmland(ServerLevel level, ElyraPlayer elyra, BlockPos origin) {
        BlockPos farmland = StreamSupport.stream(BlockPos.betweenClosed(
                        origin.offset(-6, -2, -6), origin.offset(6, 2, 6)).spliterator(), false)
                .filter(pos -> level.hasChunkAt(pos) && origin.distSqr(pos) <= 20.25)
                .filter(pos -> level.getBlockState(pos).is(Blocks.FARMLAND))
                .filter(pos -> level.getBlockState(pos.above()).isAir())
                .map(BlockPos::immutable)
                .min(Comparator.comparingDouble(pos -> origin.distSqr(pos)))
                .orElse(null);

        if (farmland != null) plantAt(level, elyra, farmland, farmland.above());
    }

    private static void plantAt(ServerLevel level, ElyraPlayer elyra, BlockPos farmland, BlockPos cropPos, Item preferredSeed) {
        if (!level.getBlockState(farmland).is(Blocks.FARMLAND)
                || !level.getBlockState(cropPos).isAir()) return;

        List<CropSeed> seeds = new ArrayList<>();
        if (preferredSeed != null && preferredSeed != Items.AIR) seeds.add(new CropSeed(preferredSeed));
        seeds.add(new CropSeed(Items.WHEAT_SEEDS));
        seeds.add(new CropSeed(Items.CARROT));
        seeds.add(new CropSeed(Items.POTATO));
        seeds.add(new CropSeed(Items.BEETROOT_SEEDS));
        addFarmerDelightSeed(seeds, "cabbage_seeds");
        addFarmerDelightSeed(seeds, "tomato_seeds");
        addFarmerDelightSeed(seeds, "onion");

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
            if (result.consumesAction()) {
                lastTask = "Sembrando cultivos.";
                return;
            }
        }
    }

    private static boolean isMatureCrop(BlockState state) {
        if (!isSupportedCrop(state)) return false;
        if (state.getBlock() instanceof CropBlock crop) return crop.isMaxAge(state);
        return isFarmerDelightTomato(state.getBlock()) && hasMaxAge(state);
    }

    private static boolean hasMaxAge(BlockState state) {
        for (Property<?> property : state.getProperties()) {
            if (!property.getName().contains("age")) continue;
            Comparable<?> value = state.getValues().get(property);
            if (!(value instanceof Integer age)) continue;
            int maximum = property.getPossibleValues().stream()
                    .filter(Integer.class::isInstance)
                    .mapToInt(valueOption -> (Integer) valueOption)
                    .max().orElse(-1);
            if (maximum >= 0 && age >= maximum) return true;
        }
        return false;
    }

    private static boolean isFarmerDelightTomato(net.minecraft.world.level.block.Block block) {
        Identifier key = BuiltInRegistries.BLOCK.getKey(block);
        return key.getNamespace().equals("farmersdelight") && key.getPath().equals("tomatoes");
    }

    private static void harvestTomato(ServerLevel level, ElyraPlayer elyra, BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(
                new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5),
                Direction.UP, pos, false);

        if (elyra.getOffhandItem().isEmpty()) {
            InteractionResult result = elyra.gameMode.useItemOn(
                    elyra, level, elyra.getOffhandItem(), InteractionHand.OFF_HAND, hit);
            if (result.consumesAction()) lastTask = "Recolectando tomates de Farmer's Delight.";
            return;
        }

        int emptySlot = -1;
        for (int slot = 0; slot < 9; slot++) {
            if (elyra.getInventory().getItem(slot).isEmpty()) {
                emptySlot = slot;
                break;
            }
        }
        if (emptySlot < 0) return;

        int previousSlot = elyra.getInventory().getSelectedSlot();
        elyra.getInventory().setSelectedSlot(emptySlot);
        try {
            ItemStack emptyHand = elyra.getInventory().getSelectedItem();
            InteractionResult result = elyra.gameMode.useItemOn(
                    elyra, level, emptyHand, InteractionHand.MAIN_HAND, hit);
            if (result.consumesAction()) lastTask = "Recolectando tomates de Farmer's Delight.";
        } finally {
            elyra.getInventory().setSelectedSlot(previousSlot);
        }
    }

    private static boolean isSupportedCrop(net.minecraft.world.level.block.state.BlockState state) {
        if (state.is(Blocks.WHEAT) || state.is(Blocks.CARROTS)
                || state.is(Blocks.POTATOES) || state.is(Blocks.BEETROOTS)) return true;
        Identifier key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key.getNamespace().equals("farmersdelight")
                && (key.getPath().equals("cabbages") || key.getPath().equals("tomatoes")
                || key.getPath().equals("onions"));
    }

    private static Item seedForCrop(net.minecraft.world.level.block.Block block) {
        if (block == Blocks.WHEAT) return Items.WHEAT_SEEDS;
        if (block == Blocks.CARROTS) return Items.CARROT;
        if (block == Blocks.POTATOES) return Items.POTATO;
        if (block == Blocks.BEETROOTS) return Items.BEETROOT_SEEDS;

        Identifier key = BuiltInRegistries.BLOCK.getKey(block);
        if (!key.getNamespace().equals("farmersdelight")) return Items.AIR;
        String seedPath = switch (key.getPath()) {
            case "cabbages" -> "cabbage_seeds";
            case "tomatoes" -> "";
            case "onions" -> "onion";
            default -> "";
        };
        return seedPath.isEmpty() ? Items.AIR
                : BuiltInRegistries.ITEM.getValue(Identifier.parse("farmersdelight:" + seedPath));
    }

    private static void addFarmerDelightSeed(List<CropSeed> seeds, String path) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse("farmersdelight:" + path));
        if (item != Items.AIR && seeds.stream().noneMatch(seed -> seed.item() == item)) {
            seeds.add(new CropSeed(item));
        }
    }

    private static int findSeedSlot(ElyraPlayer elyra, Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) return slot;
        }
        return -1;
    }

    public static String currentTask() { return lastTask; }

    public static void reset() {
        cooldown = 0;
        lastTask = null;
    }

    private record CropSeed(Item item) {}
}
