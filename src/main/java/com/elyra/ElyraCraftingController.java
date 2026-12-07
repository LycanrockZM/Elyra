package com.elyra;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;

/**
 * Crafts Elyra's starter progression through the world's real recipe manager.
 * This honours datapack recipe changes instead of fabricating output stacks.
 */
public final class ElyraCraftingController {
    private static int craftCooldown;
    private static int logConversionCooldown;

    private ElyraCraftingController() {}

    public static void convertLogsToPlanks(ElyraPlayer elyra) {
        if (logConversionCooldown > 0) {
            logConversionCooldown--;
            return;
        }
        logConversionCooldown = 20;
        ServerLevel level = (ServerLevel) elyra.level();

        for (int slot = 0; slot < 36; slot++) {
            ItemStack logs = elyra.getInventory().getItem(slot);
            if (logs.isEmpty() || !logs.is(ItemTags.LOGS)) continue;

            int available = Math.min(logs.getCount(), 16);
            for (int i = 0; i < available; i++) {
                CraftingInput input = CraftingInput.of(1, 1, List.of(logs.copyWithCount(1)));
                RecipeHolder<CraftingRecipe> recipe = level.recipeAccess()
                        .getRecipeFor(RecipeType.CRAFTING, input, level)
                        .orElse(null);
                if (recipe == null) break;

                ItemStack output = recipe.value().assemble(input);
                if (output.isEmpty() || !elyra.getInventory().add(output.copy())) break;
                logs.shrink(1);
            }
        }
        elyra.getInventory().setChanged();
    }

    public static void craftBasicProgression(ElyraPlayer elyra) {
        if (craftCooldown > 0) {
            craftCooldown--;
            return;
        }
        craftCooldown = 20;
        ServerLevel level = (ServerLevel) elyra.level();

        if (count(elyra, Items.STICK) < 4) {
            craft(level, elyra, 1, 2, List.of(
                    IngredientSlot.planks(0), IngredientSlot.planks(1)
            ));
        }

        if (count(elyra, Items.CRAFTING_TABLE) == 0) {
            craft(level, elyra, 2, 2, List.of(
                    IngredientSlot.planks(0), IngredientSlot.planks(1),
                    IngredientSlot.planks(2), IngredientSlot.planks(3)
            ));
        }

        if (!ElyraSurvivalController.hasPickaxeAtLeast(elyra, 1)
                && count(elyra, Items.CRAFTING_TABLE) > 0) {
            craft(level, elyra, 3, 3, List.of(
                    IngredientSlot.planks(0), IngredientSlot.planks(1), IngredientSlot.planks(2),
                    IngredientSlot.stick(4), IngredientSlot.stick(7)
            ));
        }

        if (!ElyraSurvivalController.hasToolInTag(elyra, ItemTags.AXES)
                && ElyraSurvivalController.hasPickaxeAtLeast(elyra, 1)) {
            craft(level, elyra, 3, 3, List.of(
                    IngredientSlot.planks(0), IngredientSlot.planks(1),
                    IngredientSlot.planks(3), IngredientSlot.stick(4),
                    IngredientSlot.stick(7)
            ));
        }

        if (count(elyra, Items.FURNACE) == 0 && !ElyraSmeltingController.hasNearbyFurnace(elyra)
                && count(elyra, Items.COBBLESTONE) >= 8
                && count(elyra, Items.CRAFTING_TABLE) > 0) {
            craft(level, elyra, 3, 3, List.of(
                    IngredientSlot.item(0, Items.COBBLESTONE),
                    IngredientSlot.item(1, Items.COBBLESTONE),
                    IngredientSlot.item(2, Items.COBBLESTONE),
                    IngredientSlot.item(3, Items.COBBLESTONE),
                    IngredientSlot.item(5, Items.COBBLESTONE),
                    IngredientSlot.item(6, Items.COBBLESTONE),
                    IngredientSlot.item(7, Items.COBBLESTONE),
                    IngredientSlot.item(8, Items.COBBLESTONE)
            ));
        }

        if (!ElyraSurvivalController.hasToolInTag(elyra, ItemTags.HOES)
                && count(elyra, Items.CRAFTING_TABLE) > 0) {
            craft(level, elyra, 3, 3, List.of(
                    IngredientSlot.planks(0), IngredientSlot.planks(1),
                    IngredientSlot.stick(4), IngredientSlot.stick(7)
            ));
        }

        if (!ElyraSurvivalController.hasPickaxeAtLeast(elyra, 2)
                && count(elyra, Items.COBBLESTONE) >= 3
                && count(elyra, Items.STICK) >= 2 && count(elyra, Items.CRAFTING_TABLE) > 0) {
            craft(level, elyra, 3, 3, List.of(
                    IngredientSlot.item(0, Items.COBBLESTONE),
                    IngredientSlot.item(1, Items.COBBLESTONE),
                    IngredientSlot.item(2, Items.COBBLESTONE),
                    IngredientSlot.stick(4), IngredientSlot.stick(7)
            ));
        }
    }

    private static boolean craft(ServerLevel level, ElyraPlayer elyra, int width, int height,
                                 List<IngredientSlot> ingredients) {
        List<ItemStack> grid = new ArrayList<>(width * height);
        for (int i = 0; i < width * height; i++) grid.add(ItemStack.EMPTY);

        Map<Integer, Integer> reserved = new HashMap<>();
        for (IngredientSlot ingredient : ingredients) {
            int inventorySlot = findSlot(elyra, ingredient.predicate(), reserved);
            if (inventorySlot < 0) return false;
            ItemStack stack = elyra.getInventory().getItem(inventorySlot);
            grid.set(ingredient.gridIndex(), stack.copyWithCount(1));
            reserved.merge(inventorySlot, 1, Integer::sum);
        }

        CraftingInput input = CraftingInput.of(width, height, grid);
        RecipeHolder<CraftingRecipe> holder = level.recipeAccess()
                .getRecipeFor(RecipeType.CRAFTING, input, level)
                .orElse(null);
        if (holder == null) return false;

        ItemStack result = holder.value().assemble(input);
        if (result.isEmpty() || !elyra.getInventory().add(result.copy())) return false;

        // Insert the result before consuming inputs so a full inventory cannot
        // destroy materials. All starter recipes used here have no container remainder.
        for (Map.Entry<Integer, Integer> entry : reserved.entrySet()) {
            elyra.getInventory().getItem(entry.getKey()).shrink(entry.getValue());
        }
        elyra.getInventory().setChanged();
        return true;
    }

    private static int findSlot(ElyraPlayer elyra, Predicate<ItemStack> predicate,
                                Map<Integer, Integer> reserved) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && predicate.test(stack)
                    && stack.getCount() > reserved.getOrDefault(slot, 0)) return slot;
        }
        return -1;
    }

    private static int count(ElyraPlayer elyra, net.minecraft.world.item.Item item) {
        int total = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) total += stack.getCount();
        }
        return total;
    }

    public static void reset() {
        craftCooldown = 0;
        logConversionCooldown = 0;
    }

    private record IngredientSlot(int gridIndex, Predicate<ItemStack> predicate) {
        static IngredientSlot planks(int index) {
            return new IngredientSlot(index, stack -> stack.is(ItemTags.PLANKS));
        }
        static IngredientSlot stick(int index) {
            return new IngredientSlot(index, stack -> stack.is(Items.STICK));
        }
        static IngredientSlot item(int index, net.minecraft.world.item.Item item) {
            return new IngredientSlot(index, stack -> stack.is(item));
        }
    }
}
