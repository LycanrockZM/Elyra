package com.elyra;

import java.util.Comparator;
import java.util.stream.StreamSupport;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;

/**
 * Operates a real vanilla furnace block entity. The furnace itself performs
 * recipe checks, fuel consumption, cooking progress and output production.
 */
public final class ElyraSmeltingController {
    private static int cooldown;
    private static int searchCooldown;
    private static BlockPos cachedFurnace;
    private static String cachedDimension;

    private ElyraSmeltingController() {}

    public static void tick(ElyraPlayer elyra) {
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        cooldown = 20;
        if (searchCooldown > 0) searchCooldown--;

        ServerLevel level = (ServerLevel) elyra.level();
        FurnaceBlockEntity furnace = getCachedFurnace(level, elyra.blockPosition(), 20);
        if (furnace == null && searchCooldown == 0) {
            furnace = findFurnace(level, elyra.blockPosition(), 12);
            searchCooldown = 5;
            if (furnace != null) cacheFurnace(level, furnace.getBlockPos());
        }

        if (furnace != null && !elyra.mayInteract(level, furnace.getBlockPos())) {
            clearCachedFurnace();
            furnace = null;
        }

        if (furnace == null) {
            if (!hasSmeltable(level, elyra)
                    || countItem(elyra, Items.COAL) + countItem(elyra, Items.CHARCOAL) == 0) return;
            BlockPos placeAt = findFurnaceSite(level, elyra.blockPosition());
            if (placeAt == null || !elyra.mayInteract(level, placeAt)
                    || !takeOne(elyra, Items.FURNACE)) return;
            level.setBlock(placeAt, Blocks.FURNACE.defaultBlockState(), 3);
            if (!(level.getBlockEntity(placeAt) instanceof FurnaceBlockEntity placed)) return;
            furnace = placed;
            cacheFurnace(level, placeAt);
            ElyraWorldMemoryStore.recordMilestone(
                    "Elyra colocó un horno en X=" + placeAt.getX()
                            + ", Y=" + placeAt.getY() + ", Z=" + placeAt.getZ());
        }

        ItemStack output = furnace.getItem(2);
        if (!output.isEmpty()) {
            ItemStack copy = output.copy();
            if (elyra.getInventory().add(copy)) {
                furnace.setItem(2, ItemStack.EMPTY);
            }
        }

        if (furnace.getItem(0).isEmpty()) {
            ItemStack ore = takeFirstSmeltable(level, elyra);
            if (!ore.isEmpty()) furnace.setItem(0, ore);
        }

        if (furnace.getItem(1).isEmpty()) {
            ItemStack fuel = takeFirstFuel(elyra);
            if (!fuel.isEmpty()) furnace.setItem(1, fuel);
        }

        furnace.setChanged();
    }

    public static boolean hasNearbyFurnace(ElyraPlayer elyra) {
        ServerLevel level = (ServerLevel) elyra.level();
        FurnaceBlockEntity cached = getCachedFurnace(level, elyra.blockPosition(), 20);
        if (cached != null) {
            if (elyra.mayInteract(level, cached.getBlockPos())) return true;
            clearCachedFurnace();
        }
        if (searchCooldown > 0) return false;

        FurnaceBlockEntity found = findFurnace(level, elyra.blockPosition(), 20);
        searchCooldown = 5;
        if (found != null && elyra.mayInteract(level, found.getBlockPos())) {
            cacheFurnace(level, found.getBlockPos());
            return true;
        }
        return false;
    }

    public static BlockPos getNavigationTarget(ElyraPlayer elyra) {
        ServerLevel level = (ServerLevel) elyra.level();
        FurnaceBlockEntity furnace = getCachedFurnace(level, elyra.blockPosition(), 20);
        if (furnace == null) return null;
        if (!elyra.mayInteract(level, furnace.getBlockPos())) {
            clearCachedFurnace();
            return null;
        }

        boolean hasWork = !furnace.getItem(0).isEmpty() || !furnace.getItem(2).isEmpty();
        if (!hasWork) return null;
        BlockPos pos = furnace.getBlockPos();
        return elyra.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5) > 9.0
                ? pos : null;
    }

    private static FurnaceBlockEntity getCachedFurnace(ServerLevel level, BlockPos origin, int radius) {
        if (cachedFurnace == null) return null;
        if (!level.dimension().toString().equals(cachedDimension)
                || origin.distSqr(cachedFurnace) > (double) radius * radius
                || !level.hasChunkAt(cachedFurnace)) {
            clearCachedFurnace();
            return null;
        }

        if (level.getBlockEntity(cachedFurnace) instanceof FurnaceBlockEntity furnace) return furnace;
        clearCachedFurnace();
        return null;
    }

    private static void clearCachedFurnace() {
        cachedFurnace = null;
        cachedDimension = null;
    }

    private static void cacheFurnace(ServerLevel level, BlockPos pos) {
        cachedFurnace = pos.immutable();
        cachedDimension = level.dimension().toString();
    }

    private static FurnaceBlockEntity findFurnace(ServerLevel level, BlockPos origin, int radius) {
        return StreamSupport.stream(BlockPos.betweenClosed(
                        origin.offset(-radius, -4, -radius),
                        origin.offset(radius, 4, radius)).spliterator(), false)
                .filter(level::hasChunkAt)
                .map(level::getBlockEntity)
                .filter(FurnaceBlockEntity.class::isInstance)
                .map(FurnaceBlockEntity.class::cast)
                .min(Comparator.comparingDouble(entity -> origin.distSqr(entity.getBlockPos())))
                .orElse(null);
    }

    private static BlockPos findFurnaceSite(ServerLevel level, BlockPos origin) {
        for (int radius = 1; radius <= 3; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos candidate = origin.offset(dx, dy, dz);
                        if (!level.hasChunkAt(candidate) || !level.getBlockState(candidate).isAir()) continue;
                        if (level.getBlockState(candidate.below()).getCollisionShape(level, candidate.below()).isEmpty()) continue;
                        if (level.getBlockState(candidate).getFluidState().isEmpty()) return candidate.immutable();
                    }
                }
            }
        }
        return null;
    }

    private static boolean hasSmeltable(ServerLevel level, ElyraPlayer elyra) {
        for (int slot = 0; slot < 36; slot++) {
            if (isSmeltable(level, elyra.getInventory().getItem(slot))) return true;
        }
        return false;
    }

    private static boolean isSmeltable(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty()) return false;
        return level.recipeAccess().getRecipeFor(
                RecipeType.SMELTING, new SingleRecipeInput(stack.copyWithCount(1)), level
        ).isPresent();
    }

    private static ItemStack takeFirstSmeltable(ServerLevel level, ElyraPlayer elyra) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (isSmeltable(level, stack)) return elyra.getInventory().removeItem(slot, 1);
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack takeFirstFuel(ElyraPlayer elyra) {
        for (Item fuel : new Item[]{Items.COAL, Items.CHARCOAL}) {
            for (int slot = 0; slot < 36; slot++) {
                ItemStack stack = elyra.getInventory().getItem(slot);
                if (!stack.isEmpty() && stack.is(fuel)) return elyra.getInventory().removeItem(slot, 1);
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean takeOne(ElyraPlayer elyra, Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty() || !stack.is(item)) continue;
            stack.shrink(1);
            elyra.getInventory().setChanged();
            return true;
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

    public static String currentTask(ElyraPlayer elyra) {
        ServerLevel level = (ServerLevel) elyra.level();
        FurnaceBlockEntity furnace = getCachedFurnace(level, elyra.blockPosition(), 20);
        if (furnace != null) {
            if (!furnace.getItem(2).isEmpty()) return "Recogiendo recursos fundidos.";
            if (!furnace.getItem(0).isEmpty()) return "Fundiendo minerales en el horno.";
        }
        if (hasSmeltable(level, elyra) && countItem(elyra, Items.COAL) + countItem(elyra, Items.CHARCOAL) > 0) {
            return "Preparando la fundición de minerales.";
        }
        return null;
    }

    public static void reset() {
        cooldown = 0;
        searchCooldown = 0;
        clearCachedFurnace();
    }
}
