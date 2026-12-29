package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.List;

/**
 * V23 Static lootable fallen Aegis-Nexus soldier corpse (ZERO ticking entities!).
 * Properties: FACING, VARIANT (rifleman/breacher/officer), LOOTED (false/true).
 * Uses non-blocking collision so retreating players never snag on corpses.
 */
public class FallenSoldierBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public enum SoldierVariant implements StringRepresentable {
        RIFLEMAN("rifleman"),
        BREACHER("breacher"),
        OFFICER("officer");

        private final String name;
        SoldierVariant(String name) { this.name = name; }

        @Override
        public String getSerializedName() { return name; }
    }

    public static final MapCodec<FallenSoldierBlock> CODEC = simpleCodec(FallenSoldierBlock::new);
    public static final EnumProperty<SoldierVariant> VARIANT = EnumProperty.create("variant", SoldierVariant.class);
    public static final BooleanProperty LOOTED = BooleanProperty.create("looted");
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 5, 15);
    private static final ResourceKey<LootTable> LOOT_TABLE = ResourceKey.create(
            Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "chests/site01_fallen_soldier"));

    private static final String[] OPTIONAL_AMMO_IDS = {
            "tacz:ammo_box"
    };
    private static final String[] OPTIONAL_GEAR_IDS = {
            "zerocontact:armor_thor_black",
            "zerocontact:helmet_airframe",
            "zerocontact:armor_6b23_2"
    };

    public FallenSoldierBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(VARIANT, SoldierVariant.RIFLEMAN)
                .setValue(LOOTED, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, VARIANT, LOOTED);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return this.defaultBlockState()
                .setValue(FACING, ctx.getHorizontalDirection().getOpposite())
                .setValue(VARIANT, SoldierVariant.RIFLEMAN)
                .setValue(LOOTED, false);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.CONSUME;
        }
        if (state.getValue(LOOTED)) {
            sp.displayClientMessage(Component.translatable("message.basenexus.fallen_soldier.empty"), true);
            return InteractionResult.CONSUME;
        }

        sl.setBlock(pos, state.setValue(LOOTED, true), Block.UPDATE_ALL);
        String dogtagOwner = "Aegis Operative";
        if (sl.getBlockEntity(pos) instanceof FallenSoldierBlockEntity be && !be.getSoldierName().isBlank()) {
            dogtagOwner = be.getSoldierName();
        }

        // Roll static loot table directly into inventory (+ overflow drop)
        LootTable table = sl.getServer().reloadableRegistries().getLootTable(LOOT_TABLE);
        LootParams params = new LootParams.Builder(sl)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.THIS_ENTITY, sp)
                .create(LootContextParamSets.CHEST);
        List<ItemStack> drops = table.getRandomItems(params);

        for (ItemStack st : drops) {
            if (st.is(BaseNexusMod.AEGIS_DOGTAG.get()) && !st.has(DataComponents.CUSTOM_NAME)) {
                st.set(DataComponents.CUSTOM_NAME,
                        Component.translatable("item.basenexus.aegis_dogtag.named", dogtagOwner));
            }
            giveOrDrop(sp, st);
        }

        // Soft optional mod gear/ammo rolls (never crashes if TaCZ / ZeroContact absent!)
        if (sl.random.nextFloat() < 0.70F) {
            for (String raw : OPTIONAL_AMMO_IDS) {
                Item ammo = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(raw)).orElse(Items.AIR);
                if (ammo != Items.AIR) {
                    giveOrDrop(sp, new ItemStack(ammo));
                    break;
                }
            }
        }
        if (sl.random.nextFloat() < 0.35F) {
            String gid = OPTIONAL_GEAR_IDS[sl.random.nextInt(OPTIONAL_GEAR_IDS.length)];
            Item gear = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(gid)).orElse(Items.AIR);
            if (gear != Items.AIR) {
                ItemStack gs = new ItemStack(gear);
                if (gs.isDamageableItem()) {
                    int maxDmg = gs.getMaxDamage();
                    int remain = Math.max(1, Math.round(maxDmg * (0.15F + sl.random.nextFloat() * 0.20F)));
                    gs.setDamageValue(maxDmg - remain);
                }
                giveOrDrop(sp, gs);
            }
        }

        sl.playSound(null, pos, SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.75F, 0.9F);
        sp.displayClientMessage(Component.translatable("message.basenexus.fallen_soldier.looted", dogtagOwner), true);
        return InteractionResult.CONSUME;
    }

    private static void giveOrDrop(ServerPlayer sp, ItemStack st) {
        if (st.isEmpty()) return;
        if (!sp.getInventory().add(st)) {
            sp.drop(st, false);
        }
        sp.inventoryMenu.broadcastChanges();
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FallenSoldierBlockEntity(pos, state);
    }
}
