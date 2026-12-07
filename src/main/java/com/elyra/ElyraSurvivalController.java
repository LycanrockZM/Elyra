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
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Local action layer. These actions are deliberately deterministic: the AI
 * can discuss plans, but only this class performs actions in the world.
 */
public final class ElyraSurvivalController {
    private static int actionCooldown;
    private static BlockPos resourceTarget;
    private static int resourceSearchCooldown;

    private ElyraSurvivalController() {}

    public static void tick(ElyraPlayer elyra, boolean movementPaused) {
        if (actionCooldown > 0) actionCooldown--;
        if (resourceSearchCooldown > 0) resourceSearchCooldown--;

        if (tryEat(elyra)) return;
        if (movementPaused) return;
        craftBasicMaterials(elyra);

        if (actionCooldown > 0) return;
        actionCooldown = 10;

        ServerLevel level = (ServerLevel) elyra.level();
        if (resourceTarget != null) {
            BlockState state = level.getBlockState(resourceTarget);
            if (state.isAir() || !state.is(BlockTags.LOGS)) {
                resourceTarget = null;
            } else if (elyra.distanceToSqr(Vec3Center.of(resourceTarget)) <= 25.0
                    && elyra.mayInteract(level, resourceTarget)
                    && state.getDestroySpeed(level, resourceTarget) >= 0.0F) {
                if (elyra.gameMode.destroyBlock(resourceTarget)) {
                    resourceTarget = null;
                    resourceSearchCooldown = 20;
                }
            }
        }

        if (resourceTarget == null && resourceSearchCooldown == 0
                && countTaggedItems(elyra, ItemTags.PLANKS) < 32
                && elyra.getInventory().getFreeSlot() >= 0) {
            resourceTarget = findNearbyLog(level, elyra.blockPosition(), 7);
            resourceSearchCooldown = 20;
        }
    }

    /**
     * Item drops take navigation priority so Elyra can walk over the drops
     * created by her own mining and pick them up through vanilla collision.
     */
    public static BlockPos getNavigationTarget(ElyraPlayer elyra) {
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

        if (resourceTarget == null || level.getBlockState(resourceTarget).isAir()) return null;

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
            result.append(stack.getCount()).append("x ").append(stack.getHoverName().getString());
        }
        return shown == 0 ? "Inventario vacío." : result.toString();
    }

    public static String currentTask(ElyraPlayer elyra) {
        if (elyra.getFoodData().getFoodLevel() <= 14) return "Buscando comida o intentando alimentarse.";
        if (resourceTarget != null) return "Recolectando madera: " + resourceTarget.toShortString();
        return "Explorando y recogiendo objetos cercanos.";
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
            if (!"minecraft".equals(key.getNamespace())) continue;

            String path = key.getPath();
            String plankPath;
            if (path.endsWith("_log")) {
                plankPath = path.substring(0, path.length() - 4) + "_planks";
            } else if (path.endsWith("_wood")) {
                plankPath = path.substring(0, path.length() - 5) + "_planks";
            } else {
                continue;
            }

            Item plankItem = BuiltInRegistries.ITEM.getValue(
                    Identifier.parse("minecraft:" + plankPath));
            if (plankItem == Items.AIR) continue;

            int amount = Math.min(logs.getCount(), 16);
            ItemStack planks = new ItemStack(plankItem, amount * 4);
            if (elyra.getInventory().add(planks)) {
                logs.shrink(amount);
                elyra.getInventory().setChanged();
            }
        }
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
