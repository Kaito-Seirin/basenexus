package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.Supplier;

/**
 * Catalog of rare BaseNexus prototype recipes crafted at the Prototype Assembly Bench.
 * Minigame types: 0 = Wire Patching, 1 = Phase Calibration, 2 = Hydro Balancing, 3 = Decryption.
 */
public final class PrototypeRecipes {
    public static final int MINIGAME_WIRE = 0;
    public static final int MINIGAME_PHASE = 1;
    public static final int MINIGAME_HYDRO = 2;
    public static final int MINIGAME_DECRYPT = 3;

    public record IngredientCost(Supplier<Item> item, int count) {
        public Item getItem() {
            return item.get();
        }
    }

    public record PrototypeRecipe(
            String id,
            Supplier<Item> result,
            int count,
            int feCost,
            int minigameType,
            int stageCount,
            List<IngredientCost> ingredients
    ) {
        public ItemStack createResult() {
            return new ItemStack(result.get(), count);
        }
    }

    private static final List<PrototypeRecipe> RECIPES = new ArrayList<>();
    private static final Map<String, PrototypeRecipe> BY_ID = new LinkedHashMap<>();

    static {
        // Tools & Core Equipment
        reg("nexus_pda", () -> BaseNexusMod.NEXUS_PDA.get(), 1, 15_000, MINIGAME_DECRYPT, 4,
                cost(() -> Items.DIAMOND, 2), cost(() -> Items.REDSTONE_BLOCK, 2), cost(() -> Items.ENDER_PEARL, 2));
        reg("core_cooling_unit", () -> BaseNexusMod.CORE_COOLING_UNIT_ITEM.get(), 1, 30_000, MINIGAME_HYDRO, 2,
                cost(() -> Items.IRON_BLOCK, 2), cost(() -> Items.BLUE_ICE, 4), cost(() -> Items.COPPER_INGOT, 8), cost(() -> Items.REDSTONE_BLOCK, 1));
        reg("core_reconstructor", () -> BaseNexusMod.CORE_RECONSTRUCTOR.get(), 1, 80_000, MINIGAME_PHASE, 5,
                cost(() -> Items.NETHERITE_INGOT, 2), cost(() -> Items.DIAMOND_BLOCK, 1), cost(() -> Items.TOTEM_OF_UNDYING, 1));

        // Drone Cores
        reg("drone_core_builder", () -> BaseNexusMod.DRONE_CORE_BUILDER.get(), 1, 20_000, MINIGAME_WIRE, 1,
                cost(() -> Items.IRON_BLOCK, 2), cost(() -> Items.REDSTONE_BLOCK, 2), cost(() -> Items.GOLD_INGOT, 4));
        reg("drone_core_logistics", () -> BaseNexusMod.DRONE_CORE_LOGISTICS.get(), 1, 20_000, MINIGAME_WIRE, 1,
                cost(() -> Items.COPPER_BLOCK, 2), cost(() -> Items.REDSTONE_BLOCK, 2), cost(() -> Items.CHEST, 4));
        reg("drone_core_scout", () -> BaseNexusMod.DRONE_CORE_SCOUT.get(), 1, 20_000, MINIGAME_PHASE, 1,
                cost(() -> Items.AMETHYST_SHARD, 6), cost(() -> Items.ENDER_PEARL, 3), cost(() -> Items.GOLD_INGOT, 4));
        reg("drone_core_evacuator", () -> BaseNexusMod.DRONE_CORE_EVACUATOR.get(), 1, 35_000, MINIGAME_DECRYPT, 3,
                cost(() -> Items.DIAMOND, 3), cost(() -> Items.ENDER_EYE, 2), cost(() -> Items.IRON_BLOCK, 2));

        // Core Upgraders T1-T5
        reg("core_upgrader_t1", () -> BaseNexusMod.CORE_UPGRADER_T1.get(), 1, 15_000, MINIGAME_WIRE, 1,
                cost(() -> Items.IRON_BLOCK, 2), cost(() -> Items.GOLD_INGOT, 6), cost(() -> Items.REDSTONE_BLOCK, 2));
        reg("core_upgrader_t2", () -> BaseNexusMod.CORE_UPGRADER_T2.get(), 1, 30_000, MINIGAME_PHASE, 2,
                cost(() -> Items.DIAMOND, 4), cost(() -> Items.GOLD_BLOCK, 1), cost(() -> Items.REDSTONE_BLOCK, 3));
        reg("core_upgrader_t3", () -> BaseNexusMod.CORE_UPGRADER_T3.get(), 1, 50_000, MINIGAME_HYDRO, 3,
                cost(() -> Items.DIAMOND_BLOCK, 1), cost(() -> Items.OBSIDIAN, 8), cost(() -> Items.BLAZE_ROD, 4));
        reg("core_upgrader_t4", () -> BaseNexusMod.CORE_UPGRADER_T4.get(), 1, 75_000, MINIGAME_DECRYPT, 4,
                cost(() -> Items.NETHERITE_INGOT, 2), cost(() -> Items.DIAMOND_BLOCK, 2), cost(() -> Items.AMETHYST_SHARD, 12));
        reg("core_upgrader_t5", () -> BaseNexusMod.CORE_UPGRADER_T5.get(), 1, 100_000, MINIGAME_PHASE, 6,
                cost(() -> Items.NETHERITE_INGOT, 4), cost(() -> Items.NETHER_STAR, 1), cost(() -> Items.END_CRYSTAL, 2));

        // Core Modules
        reg("module_overdrive", () -> BaseNexusMod.MODULE_OVERDRIVE.get(), 1, 25_000, MINIGAME_PHASE, 2,
                cost(() -> Items.BLAZE_ROD, 4), cost(() -> Items.REDSTONE_BLOCK, 3), cost(() -> Items.DIAMOND, 2));
        reg("module_cryo", () -> BaseNexusMod.MODULE_CRYO.get(), 1, 25_000, MINIGAME_HYDRO, 2,
                cost(() -> Items.BLUE_ICE, 6), cost(() -> Items.QUARTZ_BLOCK, 2), cost(() -> Items.DIAMOND, 2));
        reg("module_climate", () -> BaseNexusMod.MODULE_CLIMATE.get(), 1, 20_000, MINIGAME_HYDRO, 1,
                cost(() -> Items.MAGMA_BLOCK, 4), cost(() -> Items.PACKED_ICE, 4), cost(() -> Items.GOLD_INGOT, 4));
        reg("module_range", () -> BaseNexusMod.MODULE_RANGE.get(), 1, 25_000, MINIGAME_WIRE, 2,
                cost(() -> Items.ENDER_PEARL, 4), cost(() -> Items.AMETHYST_SHARD, 6), cost(() -> Items.GOLD_INGOT, 4));
        reg("module_backup_charge", () -> BaseNexusMod.MODULE_BACKUP_CHARGE.get(), 1, 30_000, MINIGAME_WIRE, 2,
                cost(() -> Items.REDSTONE_BLOCK, 4), cost(() -> Items.COPPER_BLOCK, 2), cost(() -> Items.DIAMOND, 2));
        reg("module_emergency", () -> BaseNexusMod.MODULE_EMERGENCY.get(), 1, 35_000, MINIGAME_DECRYPT, 3,
                cost(() -> Items.IRON_BLOCK, 2), cost(() -> Items.GOLDEN_APPLE, 2), cost(() -> Items.REDSTONE_BLOCK, 2));
        reg("module_auto_destruct", () -> BaseNexusMod.MODULE_AUTO_DESTRUCT.get(), 1, 30_000, MINIGAME_DECRYPT, 2,
                cost(() -> Items.TNT, 6), cost(() -> Items.REDSTONE_BLOCK, 3), cost(() -> Items.BLAZE_POWDER, 6));
        reg("module_stealth", () -> BaseNexusMod.MODULE_STEALTH.get(), 1, 35_000, MINIGAME_DECRYPT, 3,
                cost(() -> Items.ENDER_EYE, 3), cost(() -> Items.AMETHYST_SHARD, 8), cost(() -> Items.OBSIDIAN, 4));
        reg("module_thorns", () -> BaseNexusMod.MODULE_THORNS.get(), 1, 25_000, MINIGAME_WIRE, 2,
                cost(() -> Items.PRISMARINE_SHARD, 8), cost(() -> Items.IRON_BLOCK, 2), cost(() -> Items.DIAMOND, 2));
        reg("module_nanorepair", () -> BaseNexusMod.MODULE_NANOREPAIR.get(), 1, 45_000, MINIGAME_HYDRO, 3,
                cost(() -> Items.NETHERITE_SCRAP, 3), cost(() -> Items.GOLDEN_APPLE, 2), cost(() -> Items.REDSTONE_BLOCK, 3));
        reg("module_drone_bay", () -> BaseNexusMod.MODULE_DRONE_BAY.get(), 1, 30_000, MINIGAME_WIRE, 2,
                cost(() -> Items.IRON_BLOCK, 3), cost(() -> Items.REDSTONE_BLOCK, 3), cost(() -> Items.COPPER_INGOT, 8));
        reg("module_shield", () -> BaseNexusMod.MODULE_SHIELD.get(), 1, 30_000, MINIGAME_PHASE, 2,
                cost(() -> Items.DIAMOND, 4), cost(() -> Items.QUARTZ_BLOCK, 3), cost(() -> Items.OBSIDIAN, 4));
        reg("module_energy", () -> BaseNexusMod.MODULE_ENERGY.get(), 1, 25_000, MINIGAME_PHASE, 2,
                cost(() -> Items.GOLD_BLOCK, 2), cost(() -> Items.REDSTONE_BLOCK, 4), cost(() -> Items.QUARTZ, 8));
        reg("module_wireless_charge", () -> BaseNexusMod.MODULE_WIRELESS_CHARGE.get(), 1, 35_000, MINIGAME_WIRE, 3,
                cost(() -> Items.LIGHTNING_ROD, 4), cost(() -> Items.ENDER_PEARL, 4), cost(() -> Items.DIAMOND, 3));
    }

    private PrototypeRecipes() {}

    private static IngredientCost cost(Supplier<Item> item, int count) {
        return new IngredientCost(item, count);
    }

    private static void reg(String id, Supplier<Item> result, int count, int feCost, int minigameType, int stageCount, IngredientCost... costs) {
        PrototypeRecipe r = new PrototypeRecipe(id, result, count, feCost, minigameType, stageCount, List.of(costs));
        RECIPES.add(r);
        BY_ID.put(id, r);
    }

    public static List<PrototypeRecipe> all() {
        return Collections.unmodifiableList(RECIPES);
    }

    @Nullable
    public static PrototypeRecipe get(String id) {
        return BY_ID.get(id);
    }

    public static int countAvailable(ServerLevel sl, BlockPos benchPos, Player player, Item target) {
        int total = 0;
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(target)) {
                total += st.getCount();
            }
        }
        for (SupplyDepotBlockEntity depot : SupplyDepotBlockEntity.findDepotsNear(sl, benchPos, 24.0D)) {
            for (IItemHandler h : depot.collectHandlers(sl)) {
                for (int i = 0; i < h.getSlots(); i++) {
                    ItemStack st = h.getStackInSlot(i);
                    if (!st.isEmpty() && st.is(target)) {
                        total += st.getCount();
                    }
                }
            }
        }
        return total;
    }

    public static boolean hasAllIngredients(ServerLevel sl, BlockPos benchPos, Player player, PrototypeRecipe recipe) {
        if (player.isCreative()) return true;
        for (IngredientCost c : recipe.ingredients()) {
            if (countAvailable(sl, benchPos, player, c.getItem()) < c.count()) {
                return false;
            }
        }
        return true;
    }

    public static boolean consumeIngredients(ServerLevel sl, BlockPos benchPos, Player player, PrototypeRecipe recipe) {
        if (player.isCreative()) return true;
        if (!hasAllIngredients(sl, benchPos, player, recipe)) return false;

        List<SupplyDepotBlockEntity> depots = SupplyDepotBlockEntity.findDepotsNear(sl, benchPos, 24.0D);
        for (IngredientCost c : recipe.ingredients()) {
            int remaining = c.count();
            Item target = c.getItem();

            // 1. Pull from Supply Depots first
            for (SupplyDepotBlockEntity depot : depots) {
                if (remaining <= 0) break;
                for (IItemHandler h : depot.collectHandlers(sl)) {
                    if (remaining <= 0) break;
                    for (int i = 0; i < h.getSlots() && remaining > 0; i++) {
                        ItemStack st = h.getStackInSlot(i);
                        if (!st.isEmpty() && st.is(target)) {
                            ItemStack extracted = h.extractItem(i, remaining, false);
                            remaining -= extracted.getCount();
                        }
                    }
                }
            }

            // 2. Pull remainder from player inventory
            if (remaining > 0) {
                Inventory inv = player.getInventory();
                for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
                    ItemStack st = inv.getItem(i);
                    if (!st.isEmpty() && st.is(target)) {
                        int take = Math.min(remaining, st.getCount());
                        st.shrink(take);
                        remaining -= take;
                        if (st.isEmpty()) inv.setItem(i, ItemStack.EMPTY);
                    }
                }
            }
        }
        return true;
    }
}
