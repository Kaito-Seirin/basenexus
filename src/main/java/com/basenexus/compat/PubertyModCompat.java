package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;

/**
 * Zero-hard-dependency compatibility guard for PubertyMod ({@code Puberty-neoforge-1.21.1-1.5.jar},
 * modId {@code swakozas_puberty_mod}) and Wildfire-style custom body shapes.
 *
 * <p>Guarantees that prologue cryo-robes and Locker A/B kits never force opaque chest/helmet
 * overrides that clip with custom torso/body geometry or hide the friend's {@code s2022786}
 * black/white/lime Aegis-Nexus security guard skin (and Virex Bio-Systems quarantine gear).</p>
 *
 * <p>Server-side only. Zero client imports.</p>
 */
public final class PubertyModCompat {
    /** Actual modId verified from Puberty-neoforge-1.21.1-1.5.jar META-INF/neoforge.mods.toml. */
    public static final String ACTUAL_MOD_ID = "swakozas_puberty_mod";
    /** Alternate alias modId checked defensively. */
    public static final String ALIAS_MOD_ID = "puberty";
    public static final String WILDFIRE_ALIAS_ID = "wildfire_gender";

    public static final String TAG_KEEP_SKIN_VISIBLE = "basenexus_keep_skin_visible";
    public static final String TAG_KIT_ROLE = "basenexus_kit_role";
    public static final String NBT_SKIN_SAFE = "BaseNexusSkinSafe";
    public static final String NBT_SLIM_VISOR_ONLY = "BaseNexusSlimVisorOnly";
    public static final String NBT_ROLE_KEY = "BaseNexusRole";

    private static final ResourceLocation ROLE_ARMOR_MOD_ID =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_role_armor");
    private static final ResourceLocation ROLE_TOUGHNESS_MOD_ID =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_role_toughness");

    private PubertyModCompat() {}

    /** Returns {@code true} if PubertyMod ({@code swakozas_puberty_mod} or {@code puberty}) is loaded. */
    public static boolean isLoaded() {
        ModList list = ModList.get();
        return list.isLoaded(ACTUAL_MOD_ID) || list.isLoaded(ALIAS_MOD_ID);
    }

    /** Returns {@code true} if PubertyMod or Wildfire Gender Mod is loaded. */
    public static boolean hasCustomBodyShapeMod() {
        return isLoaded() || ModList.get().isLoaded(WILDFIRE_ALIAS_ID);
    }

    /**
     * Prologue cryo-robes and Locker A/B kits keep torso skin visible so PubertyMod custom body
     * shapes and slim (3px) / classic (4px) skins never clip or get buried under bulky plates.
     */
    public static boolean shouldKeepChestVisible(@Nullable ServerPlayer player, @Nullable String role) {
        if (hasCustomBodyShapeMod()) return true;
        return role != null && !role.isBlank();
    }

    /**
     * Keeps the head/face visible for {@code SITE_SECURITY} (preserving the {@code s2022786}
     * black/white/lime visor skin) and whenever PubertyMod is installed.
     */
    public static boolean shouldKeepHeadVisible(@Nullable ServerPlayer player, @Nullable String role) {
        if ("SITE_SECURITY".equals(role) || "SOLO_OVERRIDE".equals(role)) return true;
        return hasCustomBodyShapeMod();
    }

    /**
     * Returns {@code false} when equipping an opaque armor piece in {@code slot} for {@code role}
     * would clip with PubertyMod torso geometry or cover the player's prologue role skin.
     */
    public static boolean shouldEquipOpaqueArmorInSlot(EquipmentSlot slot, @Nullable String role) {
        if (slot == EquipmentSlot.CHEST) {
            return false;
        }
        if (slot == EquipmentSlot.HEAD && ("SITE_SECURITY".equals(role) || "SOLO_OVERRIDE".equals(role) || hasCustomBodyShapeMod())) {
            return false;
        }
        return true;
    }

    /**
     * Checks whether {@code stack} represents an opaque armor override for the given slot.
     */
    public static boolean isOpaqueArmorOverride(@Nullable ItemStack stack, EquipmentSlot slot) {
        if (stack == null || stack.isEmpty()) return false;
        if (slot != EquipmentSlot.HEAD && slot != EquipmentSlot.CHEST) return false;
        return stack.getItem() instanceof ArmorItem armor && armor.getEquipmentSlot() == slot;
    }

    /**
     * Applies invisible stat-only protection matching a role's Locker harness without overwriting
     * the player's visible chest or helmet armor slots.
     */
    public static void applySafeRoleKitAttributes(ServerPlayer player, String role) {
        if (player == null || role == null) return;
        player.addTag(TAG_KEEP_SKIN_VISIBLE);
        player.getPersistentData().putString(TAG_KIT_ROLE, role);

        double armorBonus = switch (role) {
            case "SITE_SECURITY", "SOLO_OVERRIDE" -> 4.0D;
            case "RESEARCH_LEAD" -> 2.0D;
            default -> 0.0D;
        };
        double toughnessBonus = ("SITE_SECURITY".equals(role) || "SOLO_OVERRIDE".equals(role)) ? 1.0D : 0.0D;

        AttributeInstance armorAttr = player.getAttribute(Attributes.ARMOR);
        if (armorAttr != null) {
            armorAttr.removeModifier(ROLE_ARMOR_MOD_ID);
            if (armorBonus > 0.0D) {
                armorAttr.addPermanentModifier(new AttributeModifier(
                        ROLE_ARMOR_MOD_ID, armorBonus, AttributeModifier.Operation.ADD_VALUE));
            }
        }
        AttributeInstance toughnessAttr = player.getAttribute(Attributes.ARMOR_TOUGHNESS);
        if (toughnessAttr != null) {
            toughnessAttr.removeModifier(ROLE_TOUGHNESS_MOD_ID);
            if (toughnessBonus > 0.0D) {
                toughnessAttr.addPermanentModifier(new AttributeModifier(
                        ROLE_TOUGHNESS_MOD_ID, toughnessBonus, AttributeModifier.Operation.ADD_VALUE));
            }
        }
    }

    /**
     * Removes temporary prologue stat-harness modifiers once a player leaves/resets the prologue.
     */
    public static void clearPrologueRoleAttributes(ServerPlayer player) {
        if (player == null) return;
        player.removeTag(TAG_KEEP_SKIN_VISIBLE);
        player.getPersistentData().remove(TAG_KIT_ROLE);

        AttributeInstance armorAttr = player.getAttribute(Attributes.ARMOR);
        if (armorAttr != null) armorAttr.removeModifier(ROLE_ARMOR_MOD_ID);

        AttributeInstance toughnessAttr = player.getAttribute(Attributes.ARMOR_TOUGHNESS);
        if (toughnessAttr != null) toughnessAttr.removeModifier(ROLE_TOUGHNESS_MOD_ID);
    }

    /**
     * Tags a kit {@link ItemStack} with skin-safe metadata so custom clothing/visored gear never
     * forces opaque chest or helmet overrides over PubertyMod body shapes or player skins.
     */
    public static ItemStack markCosmeticSafe(ItemStack stack, String role) {
        if (stack == null || stack.isEmpty()) return stack;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putBoolean(NBT_SKIN_SAFE, true);
            tag.putBoolean(NBT_SLIM_VISOR_ONLY, "SITE_SECURITY".equals(role) || "SOLO_OVERRIDE".equals(role));
            tag.putString(NBT_ROLE_KEY, role == null ? "" : role);
        });
        return stack;
    }

    public static boolean isMarkedCosmeticSafe(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return false;
        CompoundTag tag = data.copyTag();
        return tag.getBoolean(NBT_SKIN_SAFE);
    }

    public static void logDetected() {
        BaseNexusMod.LOGGER.info("PubertyModCompat -> swakozas_puberty_mod/puberty={}, customBodyShapeMod={}",
                isLoaded(), hasCustomBodyShapeMod());
    }
}
