package com.elyra;

import java.util.Comparator;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Local action layer. These actions are deliberately deterministic: the AI
 * can discuss plans, but only this class performs actions in the world.
 */
public final class ElyraSurvivalController {
    private static int actionCooldown;
    private static BlockPos resourceTarget;
    private static boolean stoneTarget;
    private static boolean oreTarget;
    private static int resourceSearchCooldown;

    private ElyraSurvivalController() {}

    public static void tick(ElyraPlayer elyra, boolean movementPaused) {
        if (actionCooldown > 0) actionCooldown--;
        if (resourceSearchCooldown > 0) resourceSearchCooldown--;

        if (tryEat(elyra) || elyra.isUsingItem()) return;
        if (movementPaused) return;
        craftBasicMaterials(elyra);
        if (ElyraShelterController.tick(elyra, movementPaused)) return;
        ElyraFarmingController.tick(elyra);
        ElyraSmeltingController.tick(elyra);

        if (actionCooldown > 0) return;
        actionCooldown = 10;

        ServerLevel level = (ServerLevel) elyra.level();
        if (resourceTarget != null) {
            BlockState state = level.getBlockState(resourceTarget);
            if (state.isAir() || !isCurrentResource(state)) {
                resourceTarget = null;
                stoneTarget = false;
                oreTarget = false;
            } else if (elyra.distanceToSqr(Vec3Center.of(resourceTarget)) <= 25.0
                    && elyra.mayInteract(level, resourceTarget)
                    && state.getDestroySpeed(level, resourceTarget) >= 0.0F) {
                if (oreTarget) {
                    Item pickaxe = requiredPickaxe(state);
                    if (countItem(elyra, pickaxe) == 0) {
                        resourceTarget = null;
                        oreTarget = false;
                        resourceSearchCooldown = 100;
                        return;
                    }
                    equipItem(elyra, pickaxe);
                } else if (stoneTarget) {
                    equipItem(elyra, countItem(elyra, Items.STONE_PICKAXE) > 0
                            ? Items.STONE_PICKAXE : Items.WOODEN_PICKAXE);
                } else if (countItem(elyra, Items.WOODEN_AXE) > 0) {
                    equipItem(elyra, Items.WOODEN_AXE);
                }
                if (elyra.gameMode.destroyBlock(resourceTarget)) {
                    resourceTarget = null;
                    stoneTarget = false;
                    oreTarget = false;
                    resourceSearchCooldown = 20;
                }
            }
        }

        if (resourceTarget == null && resourceSearchCooldown == 0
                && elyra.getInventory().getFreeSlot() >= 0) {
            if (countTaggedItems(elyra, ItemTags.PLANKS) < 48) {
                resourceTarget = findNearbyLog(level, elyra.blockPosition(), 7);
                stoneTarget = false;
            } else if (countItem(elyra, Items.WOODEN_PICKAXE) > 0
                    && countItem(elyra, Items.COBBLESTONE) < 16) {
                resourceTarget = findNearbyStone(level, elyra.blockPosition(), 6);
                stoneTarget = resourceTarget != null;
                oreTarget = false;
            } else if (countItem(elyra, Items.STONE_PICKAXE) > 0
                    && (countItem(elyra, Items.RAW_IRON) < 8
                    || countItem(elyra, Items.RAW_COPPER) < 8
                    || countItem(elyra, Items.COAL) < 16)) {
                resourceTarget = findNearbyOre(level, elyra.blockPosition(), 8, elyra);
                oreTarget = resourceTarget != null;
                stoneTarget = false;
            }
            resourceSearchCooldown = 20;
        }
    }

    /**
     * Item drops take navigation priority so Elyra can walk over the drops
     * created by her own mining and pick them up through vanilla collision.
     */
    public static BlockPos getNavigationTarget(ElyraPlayer elyra) {
        BlockPos shelterTarget = ElyraShelterController.getNavigationTarget(elyra);
        if (shelterTarget != null) return shelterTarget;

        ServerLevel level = (ServerLevel) elyra.level();
        Optional<ItemEntity> dropped = level.getEntitiesOfClass(
                        ItemEntity.class,
                        elyra.getBoundingBox().inflate(10.0),
                        item -> item.isAlive() && !item.getItem().isEmpty()
                ).stream()
                .filter(item -> item.level() == elyra.level())
                .min(Comparator.comparingDouble(elyra::distanceToSqr));

        if (dropped.isPresent() && elyra.getInventory().getFreeSlot() >= 0) {
            return BlockPos.containing(dropped.get().getX(), dropped.get().getY(), dropped.get().getZ());
        }

        BlockPos furnaceTarget = ElyraSmeltingController.getNavigationTarget(elyra);
        if (furnaceTarget != null) return furnaceTarget;

        BlockPos homeTarget = ElyraShelterController.getHomeNavigationTarget(elyra);
        if (homeTarget != null) return homeTarget;

        if (resourceTarget == null || !isCurrentResource(level.getBlockState(resourceTarget))) return null;

        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos candidate : new BlockPos[]{
                resourceTarget.north(), resourceTarget.south(),
                resourceTarget.east(), resourceTarget.west(),
                resourceTarget.above()
        }) {
            if (!isWalkable(level, candidate)) continue;
            double distance = elyra.distanceToSqr(candidate.getX() + 0.5, candidate.getY(), candidate.getZ() + 0.5);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    public static String describeInventory(ElyraPlayer elyra) {
        StringBuilder result = new StringBuilder();
        int shown = 0;
        for (int slot = 0; slot < 36 && shown < 12; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            if (shown++ > 0) result.append(", ");
            result.append(stack.getCount()).append("x ").append(stack.getHoverName().getString())
                    .append(" [").append(BuiltInRegistries.ITEM.getKey(stack.getItem())).append("]");
        }
        return shown == 0 ? "Inventario vacío." : result.toString();
    }

    public static boolean shouldHuntForFood(ElyraPlayer elyra) {
        if (elyra.getFoodData().getFoodLevel() > 10) return false;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.get(DataComponents.FOOD) != null) return false;
        }
        return true;
    }

    public static String currentTask(ElyraPlayer elyra) {
        if (elyra.getFoodData().getFoodLevel() <= 14) return "Buscando comida o intentando alimentarse.";
        if (!ElyraShelterController.status().equals("Sin refugio construido.")
                && !ElyraShelterController.status().equals("Refugio construido.")) return ElyraShelterController.status();
        String farmingTask = ElyraFarmingController.currentTask();
        if (farmingTask != null) return farmingTask;
        String smeltingTask = ElyraSmeltingController.currentTask(elyra);
        if (smeltingTask != null) return smeltingTask;
        if (resourceTarget != null) {
            String activity = oreTarget ? "Minando minerales: "
                    : stoneTarget ? "Minando piedra para conseguir adoquín: "
                    : "Recolectando madera: ";
            return activity + resourceTarget.toShortString();
        }
        if (countItem(elyra, Items.WOODEN_PICKAXE) == 0) {
            return "Preparando materiales para fabricar herramientas básicas.";
        }
        return "Explorando, recogiendo objetos y buscando recursos.";
    }

    private static boolean tryEat(ElyraPlayer elyra) {
        if (!elyra.getFoodData().needsFood() || elyra.isUsingItem()) return false;

        int bestSlot = -1;
        int bestNutrition = 0;
        float bestSaturation = -1.0F;

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            FoodProperties food = stack.get(DataComponents.FOOD);
            if (food == null) continue;
            if (food.nutrition() > bestNutrition
                    || (food.nutrition() == bestNutrition && food.saturation() > bestSaturation)) {
                bestSlot = slot;
                bestNutrition = food.nutrition();
                bestSaturation = food.saturation();
            }
        }

        if (bestSlot < 0) return false;
        if (bestSlot >= 9) {
            ItemStack held = elyra.getInventory().getSelectedItem().copy();
            ItemStack food = elyra.getInventory().getItem(bestSlot);
            elyra.getInventory().setItem(bestSlot, held);
            elyra.getInventory().setSelectedItem(food);
        } else {
            elyra.getInventory().setSelectedSlot(bestSlot);
        }
        elyra.startUsingItem(InteractionHand.MAIN_HAND);
        return true;
    }

    private static void craftBasicMaterials(ElyraPlayer elyra) {
        // Convert compatible vanilla logs into their vanilla planks equivalent.
        for (int slot = 0; slot < 36; slot++) {
            ItemStack logs = elyra.getInventory().getItem(slot);
            if (logs.isEmpty() || !logs.is(ItemTags.LOGS)) continue;

            Identifier key = BuiltInRegistries.ITEM.getKey(logs.getItem());
            String path = key.getPath();
            String plankPath;
            if (path.startsWith("stripped_")) path = path.substring("stripped_".length());
            if (path.endsWith("_log")) {
                plankPath = path.substring(0, path.length() - 4) + "_planks";
            } else if (path.endsWith("_wood")) {
                plankPath = path.substring(0, path.length() - 5) + "_planks";
            } else if (path.endsWith("_stem")) {
                plankPath = path.substring(0, path.length() - 5) + "_planks";
            } else if (path.endsWith("_hyphae")) {
                plankPath = path.substring(0, path.length() - 7) + "_planks";
            } else {
                continue;
            }

            Item plankItem = BuiltInRegistries.ITEM.getValue(
                    Identifier.parse(key.getNamespace() + ":" + plankPath));
            if (plankItem == Items.AIR) continue;

            int amount = Math.min(logs.getCount(), 16);
            ItemStack planks = new ItemStack(plankItem, amount * 4);
            if (elyra.getInventory().add(planks)) {
                logs.shrink(amount);
                elyra.getInventory().setChanged();
            }
        }

        ElyraCraftingController.craftBasicProgression(elyra);
    }

    private static void craftSticks(ElyraPlayer elyra) {
        if (countItem(elyra, Items.STICK) >= 4 || countTaggedItems(elyra, ItemTags.PLANKS) < 2) return;
        if (elyra.getInventory().add(new ItemStack(Items.STICK, 4))) {
            consumeTaggedItems(elyra, ItemTags.PLANKS, 2);
        }
    }

    private static void craftCraftingTable(ElyraPlayer elyra) {
        if (countItem(elyra, Items.CRAFTING_TABLE) > 0
                || countTaggedItems(elyra, ItemTags.PLANKS) < 4) return;
        if (elyra.getInventory().add(new ItemStack(Items.CRAFTING_TABLE))) {
            consumeTaggedItems(elyra, ItemTags.PLANKS, 4);
        }
    }

    private static void craftWoodenPickaxe(ElyraPlayer elyra) {
        if (countItem(elyra, Items.WOODEN_PICKAXE) > 0
                || countItem(elyra, Items.CRAFTING_TABLE) == 0
                || countTaggedItems(elyra, ItemTags.PLANKS) < 3
                || countItem(elyra, Items.STICK) < 2) return;
        if (elyra.getInventory().add(new ItemStack(Items.WOODEN_PICKAXE))) {
            consumeTaggedItems(elyra, ItemTags.PLANKS, 3);
            consumeItem(elyra, Items.STICK, 2);
        }
    }

    private static void craftStonePickaxe(ElyraPlayer elyra) {
        if (countItem(elyra, Items.STONE_PICKAXE) > 0
                || countItem(elyra, Items.CRAFTING_TABLE) == 0
                || countItem(elyra, Items.COBBLESTONE) < 3
                || countItem(elyra, Items.STICK) < 2) return;
        if (elyra.getInventory().add(new ItemStack(Items.STONE_PICKAXE))) {
            consumeItem(elyra, Items.COBBLESTONE, 3);
            consumeItem(elyra, Items.STICK, 2);
        }
    }

    private static void craftWoodenAxe(ElyraPlayer elyra) {
        if (countItem(elyra, Items.WOODEN_AXE) > 0
                || countItem(elyra, Items.WOODEN_PICKAXE) == 0
                || countTaggedItems(elyra, ItemTags.PLANKS) < 3
                || countItem(elyra, Items.STICK) < 2) return;
        if (elyra.getInventory().add(new ItemStack(Items.WOODEN_AXE))) {
            consumeTaggedItems(elyra, ItemTags.PLANKS, 3);
            consumeItem(elyra, Items.STICK, 2);
        }
    }

    private static void consumeTaggedItems(ElyraPlayer elyra, net.minecraft.tags.TagKey<Item> tag, int amount) {
        for (int slot = 0; slot < 36 && amount > 0; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty() || !stack.is(tag)) continue;
            int taken = Math.min(amount, stack.getCount());
            stack.shrink(taken);
            amount -= taken;
        }
        elyra.getInventory().setChanged();
    }

    private static int countItem(ElyraPlayer elyra, Item item) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static void consumeItem(ElyraPlayer elyra, Item item, int amount) {
        for (int slot = 0; slot < 36 && amount > 0; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty() || !stack.is(item)) continue;
            int taken = Math.min(amount, stack.getCount());
            stack.shrink(taken);
            amount -= taken;
        }
        elyra.getInventory().setChanged();
    }

    public static void equipBestArmor(ElyraPlayer elyra) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack candidate = elyra.getInventory().getItem(slot);
            if (candidate.isEmpty()) continue;

            EquipmentSlot equipmentSlot = elyra.getEquipmentSlotForItem(candidate);
            if (!equipmentSlot.isArmor() || !elyra.isEquippableInSlot(candidate, equipmentSlot)) continue;

            ItemStack current = elyra.getItemBySlot(equipmentSlot);
            if (!current.isEmpty() && armorScore(current) >= armorScore(candidate)) continue;

            ItemStack equipped = elyra.getInventory().removeItem(slot, 1);
            if (equipped.isEmpty()) continue;
            elyra.setItemSlot(equipmentSlot, equipped);
            if (!current.isEmpty()) elyra.getInventory().add(current);
            elyra.getInventory().setChanged();
        }
    }

    private static int armorScore(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        int material = path.contains("netherite") ? 6
                : path.contains("diamond") ? 5
                : path.contains("iron") ? 4
                : path.contains("chainmail") ? 3
                : path.contains("golden") ? 2
                : path.contains("turtle") ? 2
                : path.contains("leather") ? 1 : 1;
        int durability = stack.getMaxDamage() <= 0 ? 100
                : 100 - (stack.getDamageValue() * 100 / stack.getMaxDamage());
        return material * 100 + durability;
    }

    public static void equipBestWeapon(ElyraPlayer elyra) {
        Item best = null;
        int bestScore = -1;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            Identifier key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String path = key.getPath();
            if (!path.endsWith("_sword") && !path.endsWith("_axe")) continue;

            int score = path.contains("netherite") ? 60
                    : path.contains("diamond") ? 50
                    : path.contains("iron") ? 40
                    : path.contains("golden") ? 30
                    : path.contains("stone") ? 20
                    : path.contains("wooden") ? 10 : 15;
            if (path.endsWith("_sword")) score += 3;
            if (score > bestScore) {
                best = stack.getItem();
                bestScore = score;
            }
        }
        if (best != null) equipItem(elyra, best);
    }

    public static void equipItem(ElyraPlayer elyra, Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (stack.isEmpty() || !stack.is(item)) continue;
            if (slot < 9) {
                elyra.getInventory().setSelectedSlot(slot);
            } else {
                ItemStack held = elyra.getInventory().getSelectedItem().copy();
                elyra.getInventory().setItem(slot, held);
                elyra.getInventory().setSelectedItem(stack);
            }
            return;
        }
    }

    private static boolean isCurrentResource(BlockState state) {
        return state.is(BlockTags.LOGS) || state.is(Blocks.STONE)
                || state.is(Blocks.COBBLESTONE) || state.is(Blocks.DEEPSLATE)
                || isOre(state);
    }

    private static boolean isOre(BlockState state) {
        if (state.is(Blocks.COAL_ORE) || state.is(Blocks.DEEPSLATE_COAL_ORE)
                || state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE)
                || state.is(Blocks.COPPER_ORE) || state.is(Blocks.DEEPSLATE_COPPER_ORE)) {
            return true;
        }

        // Many mods follow the conventional namespace:path_ore registry naming.
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.endsWith("_ore") || path.startsWith("ore_") || path.contains("_ore_");
    }

    private static Item requiredPickaxe(BlockState state) {
        if (state.is(BlockTags.NEEDS_DIAMOND_TOOL)) return Items.DIAMOND_PICKAXE;
        if (state.is(BlockTags.NEEDS_IRON_TOOL)) return Items.IRON_PICKAXE;
        return Items.STONE_PICKAXE;
    }

    private static BlockPos findNearbyOre(ServerLevel level, BlockPos origin, int radius, ElyraPlayer elyra) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -8, -radius),
                origin.offset(radius, 3, radius))) {
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!isOre(state) || state.getDestroySpeed(level, pos) < 0.0F) continue;
            if (countItem(elyra, requiredPickaxe(state)) == 0) continue;
            if ((state.is(Blocks.COAL_ORE) || state.is(Blocks.DEEPSLATE_COAL_ORE))
                    && countItem(elyra, Items.COAL) >= 16) continue;
            if ((state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE))
                    && countItem(elyra, Items.RAW_IRON) >= 8) continue;
            if ((state.is(Blocks.COPPER_ORE) || state.is(Blocks.DEEPSLATE_COPPER_ORE))
                    && countItem(elyra, Items.RAW_COPPER) >= 8) continue;
            double distance = origin.distSqr(pos);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }
        return best;
    }

    private static BlockPos findNearbyStone(ServerLevel level, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -3, -radius),
                origin.offset(radius, 3, radius))) {
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!(state.is(Blocks.STONE) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.DEEPSLATE))
                    || state.getDestroySpeed(level, pos) < 0.0F) continue;
            double distance = origin.distSqr(pos);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }
        return best;
    }

    public static void reset() {
        actionCooldown = 0;
        resourceTarget = null;
        stoneTarget = false;
        oreTarget = false;
        resourceSearchCooldown = 0;
        ElyraShelterController.reset();
        ElyraCraftingController.reset();
        ElyraFarmingController.reset();
        ElyraSmeltingController.reset();
    }

    private static int countTaggedItems(ElyraPlayer elyra, net.minecraft.tags.TagKey<Item> tag) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = elyra.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(tag)) count += stack.getCount();
        }
        return count;
    }

    private static BlockPos findNearbyLog(ServerLevel level, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -3, -radius),
                origin.offset(radius, 4, radius))) {
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (!state.is(BlockTags.LOGS) || state.getDestroySpeed(level, pos) < 0.0F) continue;
            double distance = origin.distSqr(pos);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }
        return best;
    }

    private static boolean isWalkable(ServerLevel level, BlockPos feet) {
        BlockPos head = feet.above();
        BlockPos floor = feet.below();
        if (!level.hasChunkAt(feet) || !level.hasChunkAt(head) || !level.hasChunkAt(floor)) return false;
        return level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(head).getCollisionShape(level, head).isEmpty()
                && !level.getBlockState(floor).getCollisionShape(level, floor).isEmpty();
    }

    private static final class Vec3Center {
        private static net.minecraft.world.phys.Vec3 of(BlockPos pos) {
            return new net.minecraft.world.phys.Vec3(
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        }
    }
}
