package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.List;

/**
 * Каталог из 28 реалистичных модульных RTS-чертежей с 6 пресетами материалов
 * (Дерево, Камень, Сланец, Железо, Броня, Сталь TFMG).
 * Включает 6 крупных функциональных мультиблок-комплексов (ID 22..27) и поддержку
 * локализованных ключей nameKey / hintKey с fallback-строками.
 */
public final class RtsBlueprints {
    public enum MaterialPreset {
        WOOD("Дерево", Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.STRIPPED_SPRUCE_LOG,
                Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.SPRUCE_SLAB, 250.0F, null),
        STONE("Камень", Blocks.STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS, Blocks.POLISHED_ANDESITE,
                Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_SLAB, Blocks.STONE_BRICK_WALL, Blocks.SMOOTH_STONE_SLAB, 500.0F, null),
        DEEPSLATE("Сланец", Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_DEEPSLATE, Blocks.DEEPSLATE_TILES,
                Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.DEEPSLATE_BRICK_WALL, Blocks.DEEPSLATE_TILE_SLAB, 900.0F, null),
        IRON("Железо", Blocks.IRON_BLOCK, Blocks.CUT_COPPER, Blocks.POLISHED_BLACKSTONE_BRICKS,
                Blocks.CUT_COPPER_STAIRS, Blocks.CUT_COPPER_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_WALL, Blocks.WAXED_CUT_COPPER_SLAB, 1500.0F, null),
        REINFORCED("Броня", Blocks.OBSIDIAN, Blocks.REINFORCED_DEEPSLATE, Blocks.POLISHED_BLACKSTONE_BRICKS,
                Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_WALL, Blocks.BLACKSTONE_SLAB, 2500.0F, null),
        TFMG_STEEL("Сталь TFMG", Blocks.SMOOTH_STONE, Blocks.IRON_BLOCK, Blocks.POLISHED_DEEPSLATE,
                Blocks.POLISHED_DEEPSLATE_STAIRS, Blocks.POLISHED_DEEPSLATE_SLAB, Blocks.POLISHED_DEEPSLATE_WALL, Blocks.SMOOTH_STONE_SLAB, 2200.0F,
                new String[]{
                        "tfmg:rebar_concrete",
                        "tfmg:steel_frame",
                        "tfmg:steel_truss",
                        "tfmg:rebar_concrete_stairs",
                        "tfmg:rebar_concrete_slab",
                        "tfmg:rebar_concrete_wall",
                        "tfmg:rebar_concrete_slab"
                });

        public final String label;
        public final Block wall;
        public final Block trim;
        private final Block beamFallback;
        private final Block stairFallback;
        private final Block slabFallback;
        private final Block corniceFallback;
        private final Block roofFallback;
        public final float maxHp;
        private final String[] registryOverrides;

        MaterialPreset(String label, Block wall, Block trim, Block beam, Block stair, Block slab,
                       Block cornice, Block roof, float maxHp, String[] registryOverrides) {
            this.label = label;
            this.wall = wall;
            this.trim = trim;
            this.beamFallback = beam;
            this.stairFallback = stair;
            this.slabFallback = slab;
            this.corniceFallback = cornice;
            this.roofFallback = roof;
            this.maxHp = maxHp;
            this.registryOverrides = registryOverrides;
        }

        private Block resolve(int slot, Block fallback) {
            if (registryOverrides == null || slot < 0 || slot >= registryOverrides.length) {
                return fallback;
            }
            String id = registryOverrides[slot];
            if (id == null || id.isEmpty()) return fallback;
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null) return fallback;
            return BuiltInRegistries.BLOCK.getOptional(rl).orElse(fallback);
        }

        public Block wall() { return resolve(0, wall); }
        public Block trim() { return resolve(1, trim); }
        public Block beam() { return resolve(2, beamFallback); }
        public Block stair() { return resolve(3, stairFallback); }
        public Block slab() { return resolve(4, slabFallback); }
        public Block cornice() { return resolve(5, corniceFallback); }
        public Block roof() { return resolve(6, roofFallback); }

        public String nameKey() {
            return "basenexus.rts.preset." + name().toLowerCase();
        }

        public Component displayName() {
            return Component.translatableWithFallback(nameKey(), label);
        }

        public static MaterialPreset byIdx(int idx) {
            MaterialPreset[] vals = values();
            return (idx >= 0 && idx < vals.length) ? vals[idx] : DEEPSLATE;
        }
    }

    public enum Category {
        FORTIFICATIONS("Оборона"),
        TURRETS("Турели/Арт"),
        AIRLOCKS("Шлюзы"),
        INFRASTRUCTURE("База"),
        CORRIDORS("Коридоры");

        public final String label;
        Category(String label) { this.label = label; }

        public String nameKey() {
            return "basenexus.rts.cat." + name().toLowerCase();
        }

        public Component displayName() {
            return Component.translatableWithFallback(nameKey(), label);
        }
    }

    public record BlueprintDef(int id, Category category, String label, String hint, boolean needsPower,
                               String nameKey, String hintKey) {
        public BlueprintDef(int id, Category category, String label, String hint, boolean needsPower) {
            this(id, category, label, hint, needsPower,
                    "basenexus.rts.bp." + id + ".name",
                    "basenexus.rts.bp." + id + ".hint");
        }

        public Component displayName() {
            return Component.translatableWithFallback(nameKey, label);
        }

        public Component displayHint() {
            return Component.translatableWithFallback(hintKey, hint);
        }
    }

    public record BlockEntry(BlockPos pos, BlockState state, boolean structural) {
        public BlockEntry(BlockPos pos, Block block, boolean structural) {
            this(pos, block.defaultBlockState(), structural);
        }

        public Block block() {
            return state.getBlock();
        }
    }

    public static final List<BlueprintDef> ALL = List.of(
            // 1. Fortifications (5)
            new BlueprintDef(0, Category.FORTIFICATIONS, "Стена 5x4", "Сегмент стены с фундаментом, карнизом и зубцами", false),
            new BlueprintDef(1, Category.FORTIFICATIONS, "Угол 5x4", "Угловой стык периметра 90° со ступенями", false),
            new BlueprintDef(2, Category.FORTIFICATIONS, "Т-узел 5x4", "Т-образное разветвление стены с балками", false),
            new BlueprintDef(3, Category.FORTIFICATIONS, "Бастион 5x5", "Укреплённая огневая площадка со ступеньками и парапетом", false),
            new BlueprintDef(4, Category.FORTIFICATIONS, "Баррикада 7x2", "Линия сдерживания орды со шпалами и скосами", false),

            // 2. Turrets & Artillery (6)
            new BlueprintDef(5, Category.TURRETS, "Вышка TaCZ", "Башня с Пьедесталом, балками, карнизом и сундуком патронов", true),
            new BlueprintDef(6, Category.TURRETS, "ПВО-вышка 5x6", "Высокая двойная платформа с Пьедесталами и кабелями", true),
            new BlueprintDef(7, Category.TURRETS, "Арт-пост CBC", "Платформа 5x3 для Create Big Cannons со ступенями", true),
            new BlueprintDef(8, Category.TURRETS, "Дозорная 3x5", "Сторожевая башня с профильной крышей и входом", false),
            new BlueprintDef(24, Category.TURRETS, "Огневой бастион 7x6", "Укреплённая батарея с 2 пьедесталами TaCZ, боекомплектом и складом", true),
            new BlueprintDef(26, Category.TURRETS, "Вышка радара 5x9", "Высокая решётчатая башня наблюдения с радаром и телеметрией", true),

            // 3. Airlocks & Bunkers (5)
            new BlueprintDef(9, Category.AIRLOCKS, "Шлюз-ворота", "Пропускная арка с Воротами щита и карнизом", true),
            new BlueprintDef(10, Category.AIRLOCKS, "Био-камера", "Карантинный шлюз 5x4 от Spore с профильной крышей", true),
            new BlueprintDef(11, Category.AIRLOCKS, "Бункер-ДОТ", "Укреплённый бункер 5x4 с бойницами и скатной крышей", false),
            new BlueprintDef(19, Category.AIRLOCKS, "Склад-бункер", "Бронированный склад 7x4 с балками и профильной крышей", false),
            new BlueprintDef(23, Category.AIRLOCKS, "Декон-шлюз 7x5", "Карантинный шлюз обеззараживания с воротами и смотровой камерой", true),

            // 4. Base Infrastructure (9)
            new BlueprintDef(12, Category.INFRASTRUCTURE, "Ангар дронов", "Посадочная площадка 5x2 с аппарелью и Ангаром", true),
            new BlueprintDef(13, Category.INFRASTRUCTURE, "Складской узел", "Склад снабжения + 4 сундука на усиленном подиуме", false),
            new BlueprintDef(14, Category.INFRASTRUCTURE, "Подстанция", "Накопитель + кабели под кинетику Create", true),
            new BlueprintDef(15, Category.INFRASTRUCTURE, "Платформа Радара", "Постамент 5x2 со ступенями и Сенсорным радаром", true),
            new BlueprintDef(20, Category.INFRASTRUCTURE, "Узел ЛЭП", "Воздушная опора ЛЭП + распредщит кабелей", true),
            new BlueprintDef(21, Category.INFRASTRUCTURE, "Кабель-шахта", "Подземный люк-распределитель энергокабелей", true),
            new BlueprintDef(22, Category.INFRASTRUCTURE, "Реакторная подстанция 7x5", "Энергокомплекс с 4 накопителями, коллектором и шиной кабелей", true),
            new BlueprintDef(25, Category.INFRASTRUCTURE, "Передовой ангар 9x7", "Крытый ангар дронов с аппарелью, складом и посадочной полосой", true),
            new BlueprintDef(27, Category.INFRASTRUCTURE, "Транспортный терминал 5x5", "Платформа телепорта аванпоста с конденсатором и навесом", true),

            // 5. Modular Corridors (3)
            new BlueprintDef(16, Category.CORRIDORS, "Коридор 5x4", "Герметичный тоннель с балками и профильной крышей", false),
            new BlueprintDef(17, Category.CORRIDORS, "Поворот 5x4", "Угловой герметичный коридор 90° со сводом", false),
            new BlueprintDef(18, Category.CORRIDORS, "Перекрёсток", "Четырёхсторонний узел коридоров 5x4 с куполом", false)
    );

    private RtsBlueprints() {}

    public static List<BlueprintDef> byCategory(Category cat) {
        List<BlueprintDef> out = new ArrayList<>();
        for (BlueprintDef d : ALL) {
            if (d.category() == cat) out.add(d);
        }
        return out;
    }

    public static BlueprintDef byId(int id) {
        for (BlueprintDef d : ALL) {
            if (d.id() == id) return d;
        }
        return ALL.get(0);
    }

    private static BlockPos rot(BlockPos origin, int lx, int ly, int lz, int rot) {
        return switch (rot & 3) {
            case 1 -> origin.offset(-lz, ly, lx);
            case 2 -> origin.offset(-lx, ly, -lz);
            case 3 -> origin.offset(lz, ly, -lx);
            default -> origin.offset(lx, ly, lz);
        };
    }

    private static Direction rotDir(Direction localDir, int rot) {
        Direction d = localDir;
        for (int i = 0; i < (rot & 3); i++) {
            d = d.getClockWise();
        }
        return d;
    }

    private static BlockState stairState(Block blk, Direction localFacing, Half half, int rot) {
        BlockState st = blk.defaultBlockState();
        if (st.hasProperty(StairBlock.FACING)) {
            st = st.setValue(StairBlock.FACING, rotDir(localFacing, rot));
        }
        if (st.hasProperty(StairBlock.HALF)) {
            st = st.setValue(StairBlock.HALF, half);
        }
        return st;
    }

    private static BlockState slabState(Block blk, SlabType type) {
        BlockState st = blk.defaultBlockState();
        if (st.hasProperty(SlabBlock.TYPE)) {
            st = st.setValue(SlabBlock.TYPE, type);
        }
        return st;
    }

    private static BlockState beamState(Block blk, Direction.Axis localAxis, int rot) {
        BlockState st = blk.defaultBlockState();
        if (st.hasProperty(RotatedPillarBlock.AXIS)) {
            Direction.Axis axis = localAxis;
            if ((rot & 1) == 1) {
                if (localAxis == Direction.Axis.X) axis = Direction.Axis.Z;
                else if (localAxis == Direction.Axis.Z) axis = Direction.Axis.X;
            }
            st = st.setValue(RotatedPillarBlock.AXIS, axis);
        }
        return st;
    }

    private static void add(List<BlockEntry> list, BlockPos origin, int lx, int ly, int lz, int rot, Block block, boolean structural) {
        list.add(new BlockEntry(rot(origin, lx, ly, lz, rot), block.defaultBlockState(), structural));
    }

    private static void addState(List<BlockEntry> list, BlockPos origin, int lx, int ly, int lz, int rot, BlockState state, boolean structural) {
        list.add(new BlockEntry(rot(origin, lx, ly, lz, rot), state, structural));
    }

    private static Block resolveOptionalBlock(String path, Block fallback) {
        ResourceLocation rl = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, path);
        return BuiltInRegistries.BLOCK.getOptional(rl).orElse(fallback);
    }

    public static List<BlockEntry> build(int id, BlockPos origin, int rot, MaterialPreset preset) {
        List<BlockEntry> out = new ArrayList<>();
        Block wall = preset.wall();
        Block trim = preset.trim();
        Block beam = preset.beam();
        Block stair = preset.stair();
        Block slab = preset.slab();
        Block cornice = preset.cornice();
        Block roof = preset.roof();

        Block pedestal = BaseNexusMod.KINETIC_TURRET_PEDESTAL_BLOCK.get();
        Block cable = BaseNexusMod.ENERGY_CABLE_BLOCK.get();
        Block ugCable = BaseNexusMod.UNDERGROUND_CABLE_BLOCK.get();
        Block pole = BaseNexusMod.POWER_RELAY_POLE_BLOCK.get();
        Block cap = BaseNexusMod.NEXUS_CAPACITOR_BLOCK.get();
        Block collector = BaseNexusMod.ENERGY_COLLECTOR_BLOCK.get();
        Block floorPlate = BaseNexusMod.ENERGY_FLOOR_PLATE_BLOCK.get();
        Block hangar = BaseNexusMod.DRONE_HANGAR_BLOCK.get();
        Block depot = BaseNexusMod.SUPPLY_DEPOT_BLOCK.get();
        Block radar = BaseNexusMod.SENSOR_RADAR_BLOCK.get();
        Block gate = BaseNexusMod.SHIELD_GATE_BLOCK.get();
        Block decon = BaseNexusMod.DECON_CHAMBER_BLOCK.get();
        Block telemetry = BaseNexusMod.TELEMETRY_MONITOR.get();
        Block teleporter = resolveOptionalBlock("outpost_teleporter", BaseNexusMod.OUTPOST_NODE_BLOCK.get());
        Block chest = Blocks.CHEST;
        Block glass = Blocks.TINTED_GLASS;
        Block light = Blocks.SEA_LANTERN;

        switch (id) {
            case 0 -> { // Стена 5x4
                for (int x = -2; x <= 2; x++) {
                    boolean pillar = Math.abs(x) == 2;
                    addState(out, origin, x, 0, 0, rot, pillar ? trim.defaultBlockState() : beamState(beam, Direction.Axis.X, rot), true);
                    add(out, origin, x, 1, 0, rot, pillar ? trim : wall, true);
                    add(out, origin, x, 2, 0, rot, pillar ? trim : wall, true);
                    if (pillar || x == 0) {
                        add(out, origin, x, 3, 0, rot, cornice, true);
                    } else {
                        addState(out, origin, x, 3, 0, rot, slabState(slab, SlabType.BOTTOM), true);
                    }
                    if (!pillar) {
                        addState(out, origin, x, 0, 1, rot, stairState(stair, Direction.NORTH, Half.BOTTOM, rot), true);
                    }
                }
            }
            case 1 -> { // Угол 5x4
                for (int x = -2; x <= 2; x++) {
                    boolean pillar = (x == -2 || x == 2);
                    addState(out, origin, x, 0, -2, rot, pillar ? trim.defaultBlockState() : beamState(beam, Direction.Axis.X, rot), true);
                    add(out, origin, x, 1, -2, rot, pillar ? trim : wall, true);
                    add(out, origin, x, 2, -2, rot, pillar ? trim : wall, true);
                    addState(out, origin, x, 3, -2, rot,
                            (Math.abs(x) == 1) ? slabState(slab, SlabType.BOTTOM) : cornice.defaultBlockState(), true);
                }
                for (int z = -1; z <= 2; z++) {
                    boolean pillar = (z == 2);
                    addState(out, origin, -2, 0, z, rot, pillar ? trim.defaultBlockState() : beamState(beam, Direction.Axis.Z, rot), true);
                    add(out, origin, -2, 1, z, rot, pillar ? trim : wall, true);
                    add(out, origin, -2, 2, z, rot, pillar ? trim : wall, true);
                    addState(out, origin, -2, 3, z, rot,
                            (z == 0 || z == 2) ? cornice.defaultBlockState() : slabState(slab, SlabType.BOTTOM), true);
                }
                addState(out, origin, -1, 0, -1, rot, slabState(slab, SlabType.TOP), true);
            }
            case 2 -> { // Т-узел 5x4
                for (int x = -2; x <= 2; x++) {
                    boolean pillar = (Math.abs(x) == 2 || x == 0);
                    addState(out, origin, x, 0, 0, rot, pillar ? trim.defaultBlockState() : beamState(beam, Direction.Axis.X, rot), true);
                    add(out, origin, x, 1, 0, rot, pillar ? trim : wall, true);
                    add(out, origin, x, 2, 0, rot, pillar ? trim : wall, true);
                    addState(out, origin, x, 3, 0, rot,
                            (Math.abs(x) == 1) ? slabState(slab, SlabType.BOTTOM) : cornice.defaultBlockState(), true);
                }
                for (int z = 1; z <= 2; z++) {
                    addState(out, origin, 0, 0, z, rot, beamState(beam, Direction.Axis.Z, rot), true);
                    add(out, origin, 0, 1, z, rot, wall, true);
                    add(out, origin, 0, 2, z, rot, wall, true);
                    addState(out, origin, 0, 3, z, rot,
                            (z == 2) ? cornice.defaultBlockState() : slabState(slab, SlabType.BOTTOM), true);
                }
            }
            case 3 -> { // Бастион 5x5
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        addState(out, origin, x, 0, z, rot,
                                corner ? trim.defaultBlockState() : (edge ? beamState(beam, Math.abs(x) == 2 ? Direction.Axis.Z : Direction.Axis.X, rot) : slabState(slab, SlabType.TOP)), true);
                        if (edge) {
                            if (z == 2 && x == 0) {
                                addState(out, origin, x, 1, z, rot, stairState(stair, Direction.NORTH, Half.BOTTOM, rot), true);
                            } else {
                                add(out, origin, x, 1, z, rot, corner ? trim : wall, true);
                                if (corner || x == 0 || z == 0) {
                                    add(out, origin, x, 2, z, rot, cornice, true);
                                } else {
                                    addState(out, origin, x, 2, z, rot, slabState(slab, SlabType.BOTTOM), true);
                                }
                            }
                        }
                    }
                }
            }
            case 4 -> { // Баррикада 7x2
                for (int x = -3; x <= 3; x++) {
                    addState(out, origin, x, 0, 0, rot, (Math.abs(x) == 3 || x == 0) ? trim.defaultBlockState() : beamState(beam, Direction.Axis.X, rot), true);
                    if (x % 2 == 0) {
                        add(out, origin, x, 1, 0, rot, wall, true);
                    } else {
                        addState(out, origin, x, 1, 0, rot, stairState(stair, Direction.SOUTH, Half.BOTTOM, rot), true);
                    }
                }
            }
            case 5 -> { // Вышка TaCZ
                for (int y = 0; y < 4; y++) {
                    for (int x = -1; x <= 1; x++) {
                        for (int z = -1; z <= 1; z++) {
                            if (x == 0 && z == 0) {
                                add(out, origin, 0, y, 0, rot, cable, false);
                                continue;
                            }
                            if (y == 0 && z == -1 && x == 0) continue;
                            boolean corner = Math.abs(x) == 1 && Math.abs(z) == 1;
                            if (y == 0) {
                                add(out, origin, x, y, z, rot, corner ? trim : beam, true);
                            } else if (y == 3 && !corner) {
                                addState(out, origin, x, y, z, rot, stairState(stair,
                                        z == -1 ? Direction.NORTH : (z == 1 ? Direction.SOUTH : (x < 0 ? Direction.WEST : Direction.EAST)),
                                        Half.TOP, rot), true);
                            } else {
                                add(out, origin, x, y, z, rot, corner ? trim : wall, true);
                            }
                        }
                    }
                }
                add(out, origin, 0, 4, 0, rot, pedestal, false);
                add(out, origin, 1, 4, 0, rot, chest, false);
                add(out, origin, -1, 4, 0, rot, cornice, true);
                add(out, origin, 0, 4, -1, rot, cornice, true);
                add(out, origin, 0, 4, 1, rot, cornice, true);
                add(out, origin, -1, 4, -1, rot, trim, true);
                add(out, origin, 1, 4, -1, rot, trim, true);
                add(out, origin, -1, 4, 1, rot, trim, true);
                add(out, origin, 1, 4, 1, rot, trim, true);
            }
            case 6 -> { // ПВО-вышка 5x6
                for (int y = 0; y < 5; y++) {
                    for (int sx : new int[]{-2, 2}) {
                        for (int sz : new int[]{-2, 2}) {
                            add(out, origin, sx, y, sz, rot, y == 4 ? trim : beam, true);
                        }
                    }
                    add(out, origin, 0, y, 0, rot, cable, false);
                }
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean isFeed = (z == 0 && Math.abs(x) <= 1);
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        if (isFeed) {
                            add(out, origin, x, 4, z, rot, cable, false);
                        } else if (edge) {
                            addState(out, origin, x, 4, z, rot, slabState(slab, SlabType.TOP), true);
                        } else {
                            add(out, origin, x, 4, z, rot, wall, true);
                        }
                    }
                }
                add(out, origin, -1, 5, 0, rot, pedestal, false);
                add(out, origin, 1, 5, 0, rot, pedestal, false);
                add(out, origin, 0, 5, 0, rot, chest, false);
                for (int sx : new int[]{-2, 2}) {
                    for (int sz : new int[]{-2, 2}) {
                        add(out, origin, sx, 5, sz, rot, cornice, true);
                    }
                }
            }
            case 7 -> { // Арт-пост CBC 5x3
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        if (x == 0 && z == 0) {
                            add(out, origin, 0, 0, 0, rot, cable, false);
                            add(out, origin, 0, 1, 0, rot, pedestal, false);
                            continue;
                        }
                        boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                        add(out, origin, x, 0, z, rot, corner ? trim : beam, true);
                        if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                            if (z == -2 && x == 0) {
                                addState(out, origin, x, 1, z, rot, stairState(stair, Direction.NORTH, Half.BOTTOM, rot), true);
                            } else {
                                add(out, origin, x, 1, z, rot, corner ? cornice : wall, true);
                            }
                        }
                    }
                }
                add(out, origin, 1, 1, 0, rot, chest, false);
            }
            case 8 -> { // Дозорная 3x5
                for (int y = 0; y < 4; y++) {
                    for (int x = -1; x <= 1; x++) {
                        for (int z = -1; z <= 1; z++) {
                            boolean edge = Math.abs(x) == 1 || Math.abs(z) == 1;
                            if (!edge) continue;
                            if (z == -1 && x == 0 && y < 2) continue;
                            boolean corner = Math.abs(x) == 1 && Math.abs(z) == 1;
                            add(out, origin, x, y, z, rot, (y == 0 || corner) ? trim : wall, true);
                        }
                    }
                }
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        if (x == 0 && z == 0) {
                            addState(out, origin, 0, 4, 0, rot, slabState(roof, SlabType.TOP), true);
                            addState(out, origin, 0, 5, 0, rot, slabState(roof, SlabType.BOTTOM), true);
                        } else if (Math.abs(x) == 1) {
                            addState(out, origin, x, 4, z, rot, stairState(stair, x < 0 ? Direction.EAST : Direction.WEST, Half.BOTTOM, rot), true);
                        } else {
                            add(out, origin, x, 4, z, rot, cornice, true);
                        }
                    }
                }
            }
            case 9 -> { // Шлюз-ворота
                for (int y = 0; y < 4; y++) {
                    add(out, origin, -2, y, 0, rot, y == 0 ? trim : beam, true);
                    add(out, origin, 2, y, 0, rot, y == 0 ? trim : beam, true);
                }
                for (int x = -2; x <= 2; x++) {
                    add(out, origin, x, 4, 0, rot, Math.abs(x) == 2 ? trim : wall, true);
                    addState(out, origin, x, 5, 0, rot, slabState(roof, SlabType.BOTTOM), true);
                }
                addState(out, origin, -1, 3, 0, rot, stairState(stair, Direction.WEST, Half.TOP, rot), true);
                addState(out, origin, 1, 3, 0, rot, stairState(stair, Direction.EAST, Half.TOP, rot), true);
                add(out, origin, 0, 0, 0, rot, gate, false);
            }
            case 10 -> { // Био-камера 5x4
                for (int y = 0; y < 4; y++) {
                    for (int x = -2; x <= 2; x++) {
                        for (int z = -2; z <= 2; z++) {
                            boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                            boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                            if (y == 0) {
                                add(out, origin, x, 0, z, rot, edge ? trim : floorPlate, edge);
                            } else if (y == 3) {
                                if (x == 0 && z == 0) {
                                    add(out, origin, 0, 3, 0, rot, light, false);
                                } else if (edge) {
                                    addState(out, origin, x, 3, z, rot, slabState(roof, SlabType.BOTTOM), true);
                                } else {
                                    addState(out, origin, x, 3, z, rot, slabState(roof, SlabType.TOP), true);
                                }
                            } else if (edge) {
                                if (x == 0 && (z == -2 || z == 2)) continue;
                                boolean window = (y == 2 && z == 0);
                                add(out, origin, x, y, z, rot, window ? glass : (corner ? trim : wall), !window);
                            }
                        }
                    }
                }
            }
            case 11 -> { // Бункер-ДОТ 5x4
                for (int y = 0; y < 4; y++) {
                    for (int x = -2; x <= 2; x++) {
                        for (int z = -2; z <= 2; z++) {
                            boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                            boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                            if (y == 3) {
                                if (edge) {
                                    addState(out, origin, x, 3, z, rot, slabState(roof, SlabType.BOTTOM), true);
                                } else {
                                    add(out, origin, x, 3, z, rot, trim, true);
                                }
                            } else if (edge) {
                                if (z == -2 && x == 0 && y < 2) continue;
                                if (y == 1 && (x == 0 || z == 0) && z != -2) {
                                    addState(out, origin, x, y, z, rot, slabState(slab, SlabType.BOTTOM), true);
                                    continue;
                                }
                                add(out, origin, x, y, z, rot, corner ? beam : (y == 0 ? trim : wall), true);
                            }
                        }
                    }
                }
                addState(out, origin, 0, 0, -3, rot, stairState(stair, Direction.SOUTH, Half.BOTTOM, rot), true);
            }
            case 12 -> { // Площадка Ангара 5x2
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        if (z == -2 && Math.abs(x) <= 1) {
                            addState(out, origin, x, 0, z, rot, stairState(stair, Direction.SOUTH, Half.BOTTOM, rot), true);
                        } else {
                            addState(out, origin, x, 0, z, rot, corner ? trim.defaultBlockState() : (edge ? beamState(beam, Math.abs(x) == 2 ? Direction.Axis.Z : Direction.Axis.X, rot) : slabState(slab, SlabType.TOP)), true);
                        }
                    }
                }
                add(out, origin, 0, 1, 0, rot, hangar, false);
            }
            case 13 -> { // Складской узел
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        add(out, origin, x, 0, z, rot, corner ? trim : (edge ? beam : wall), true);
                    }
                }
                add(out, origin, 0, 1, 0, rot, depot, false);
                add(out, origin, -1, 1, 0, rot, chest, false);
                add(out, origin, 1, 1, 0, rot, chest, false);
                add(out, origin, 0, 1, -1, rot, chest, false);
                add(out, origin, 0, 1, 1, rot, chest, false);
                for (int sx : new int[]{-2, 2}) {
                    for (int sz : new int[]{-2, 2}) {
                        add(out, origin, sx, 1, sz, rot, cornice, true);
                    }
                }
            }
            case 14 -> { // Подстанция
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                        add(out, origin, x, 0, z, rot, corner ? trim : beam, true);
                    }
                }
                add(out, origin, -1, 1, 0, rot, cap, false);
                add(out, origin, 1, 1, 0, rot, cap, false);
                add(out, origin, 0, 1, 0, rot, cable, false);
                add(out, origin, 0, 1, -1, rot, cable, false);
                add(out, origin, 0, 1, 1, rot, cable, false);
                add(out, origin, -2, 1, -2, rot, cornice, true);
                add(out, origin, 2, 1, -2, rot, cornice, true);
                add(out, origin, -2, 1, 2, rot, cornice, true);
                add(out, origin, 2, 1, 2, rot, cornice, true);
            }
            case 15 -> { // Платформа Радара
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        if (edge && (x == 0 || z == 0)) {
                            Direction d = z == -2 ? Direction.SOUTH : (z == 2 ? Direction.NORTH : (x == -2 ? Direction.EAST : Direction.WEST));
                            addState(out, origin, x, 0, z, rot, stairState(stair, d, Half.BOTTOM, rot), true);
                        } else {
                            add(out, origin, x, 0, z, rot, edge ? beam : trim, true);
                        }
                    }
                }
                add(out, origin, 0, 1, 0, rot, radar, false);
            }
            case 16 -> { // Коридор 5x4
                for (int z = -2; z <= 2; z++) {
                    for (int x = -2; x <= 2; x++) {
                        add(out, origin, x, 0, z, rot, x == 0 ? cable : (Math.abs(x) == 2 ? trim : beam), x != 0);
                        if (Math.abs(x) == 2) {
                            add(out, origin, x, 1, z, rot, (z == -2 || z == 2) ? beam : wall, true);
                            add(out, origin, x, 2, z, rot, z == 0 ? glass : wall, z != 0);
                            addState(out, origin, x, 3, z, rot, stairState(stair, x < 0 ? Direction.EAST : Direction.WEST, Half.BOTTOM, rot), true);
                        } else {
                            addState(out, origin, x, 3, z, rot,
                                    (x == 0 && z == 0) ? light.defaultBlockState() : slabState(roof, SlabType.TOP), !(x == 0 && z == 0));
                        }
                    }
                }
            }
            case 17 -> { // Поворот коридора 5x4
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        add(out, origin, x, 0, z, rot, (x == 0 || z == 0) ? cable : trim, !(x == 0 || z == 0));
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        addState(out, origin, x, 3, z, rot,
                                (x == 0 && z == 0) ? light.defaultBlockState() : (edge ? slabState(roof, SlabType.BOTTOM) : slabState(roof, SlabType.TOP)),
                                !(x == 0 && z == 0));
                        boolean closedSide = (x == -2) || (z == -2) || (x == 2 && z == 2);
                        if (closedSide) {
                            boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                            add(out, origin, x, 1, z, rot, corner ? beam : wall, true);
                            add(out, origin, x, 2, z, rot, corner ? trim : wall, true);
                        }
                    }
                }
            }
            case 18 -> { // Перекрёсток коридоров 5x4
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        add(out, origin, x, 0, z, rot, (x == 0 || z == 0) ? cable : trim, !(x == 0 || z == 0));
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        addState(out, origin, x, 3, z, rot,
                                (x == 0 && z == 0) ? light.defaultBlockState() : (edge ? slabState(roof, SlabType.BOTTOM) : slabState(roof, SlabType.TOP)),
                                !(x == 0 && z == 0));
                        if (Math.abs(x) == 2 && Math.abs(z) == 2) {
                            add(out, origin, x, 1, z, rot, beam, true);
                            add(out, origin, x, 2, z, rot, trim, true);
                        }
                    }
                }
            }
            case 19 -> { // Склад-бункер 7x4
                for (int y = 0; y < 4; y++) {
                    for (int x = -3; x <= 3; x++) {
                        for (int z = -2; z <= 2; z++) {
                            boolean edge = Math.abs(x) == 3 || Math.abs(z) == 2;
                            boolean corner = Math.abs(x) == 3 && Math.abs(z) == 2;
                            if (y == 0) {
                                add(out, origin, x, 0, z, rot, corner ? trim : (edge ? beam : wall), true);
                            } else if (y == 3) {
                                if (x == 0 && z == 0) {
                                    add(out, origin, 0, 3, 0, rot, light, false);
                                } else if (edge) {
                                    addState(out, origin, x, 3, z, rot, slabState(roof, SlabType.BOTTOM), true);
                                } else {
                                    add(out, origin, x, 3, z, rot, trim, true);
                                }
                            } else if (edge) {
                                if (z == -2 && x == 0 && y <= 2) continue;
                                add(out, origin, x, y, z, rot, corner ? beam : wall, true);
                            }
                        }
                    }
                }
                addState(out, origin, 0, 0, -3, rot, stairState(stair, Direction.SOUTH, Half.BOTTOM, rot), true);
                add(out, origin, 0, 1, 0, rot, depot, false);
                add(out, origin, -2, 1, 1, rot, chest, false);
                add(out, origin, -1, 1, 1, rot, chest, false);
                add(out, origin, 1, 1, 1, rot, chest, false);
                add(out, origin, 2, 1, 1, rot, chest, false);
            }
            case 20 -> { // Узел ЛЭП 3x3
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        boolean corner = Math.abs(x) == 1 && Math.abs(z) == 1;
                        add(out, origin, x, 0, z, rot, (x == 0 && z == 0) ? cable : (corner ? trim : beam), !(x == 0 && z == 0));
                    }
                }
                add(out, origin, 0, 1, 0, rot, pole, false);
            }
            case 21 -> { // Кабель-шахта
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        boolean corner = Math.abs(x) == 1 && Math.abs(z) == 1;
                        add(out, origin, x, 0, z, rot, (x == 0 && z == 0) ? ugCable : (corner ? trim : slab), !(x == 0 && z == 0));
                    }
                }
                add(out, origin, 0, 1, 0, rot, cable, false);
            }
            case 22 -> { // Реакторная подстанция 7x5 (X: -3..3, Z: -2..2, Y: 0..4)
                for (int x = -3; x <= 3; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean corner = Math.abs(x) == 3 && Math.abs(z) == 2;
                        boolean edge = Math.abs(x) == 3 || Math.abs(z) == 2;
                        boolean busbar = (z == 0 && Math.abs(x) <= 2) || (x == 0 && Math.abs(z) <= 2);
                        add(out, origin, x, 0, z, rot, busbar ? cable : (corner ? trim : (edge ? beam : wall)), !busbar);
                    }
                }
                // Corner pillars & open truss frame
                for (int y = 1; y <= 3; y++) {
                    for (int sx : new int[]{-3, 3}) {
                        for (int sz : new int[]{-2, 2}) {
                            add(out, origin, sx, y, sz, rot, y == 3 ? trim : beam, true);
                        }
                    }
                }
                // 4x Nexus Capacitors + central Energy Collector + power bus
                add(out, origin, -2, 1, -1, rot, cap, false);
                add(out, origin, -2, 1, 1, rot, cap, false);
                add(out, origin, 2, 1, -1, rot, cap, false);
                add(out, origin, 2, 1, 1, rot, cap, false);
                add(out, origin, 0, 1, 0, rot, collector, false);
                add(out, origin, -1, 1, 0, rot, cable, false);
                add(out, origin, 1, 1, 0, rot, cable, false);
                add(out, origin, 0, 1, -1, rot, cable, false);
                add(out, origin, 0, 1, 1, rot, cable, false);
                // Side vent windows
                add(out, origin, -3, 1, 0, rot, cable, false);
                add(out, origin, 3, 1, 0, rot, cable, false);
                add(out, origin, 0, 1, -2, rot, ugCable, false);
                add(out, origin, 0, 1, 2, rot, ugCable, false);
                // Canopy roof at y=4
                for (int x = -3; x <= 3; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 3 || Math.abs(z) == 2;
                        if (x == 0 && z == 0) {
                            add(out, origin, 0, 4, 0, rot, light, false);
                        } else if (edge) {
                            addState(out, origin, x, 4, z, rot, slabState(roof, SlabType.BOTTOM), true);
                        } else {
                            addState(out, origin, x, 4, z, rot, slabState(roof, SlabType.TOP), true);
                        }
                    }
                }
            }
            case 23 -> { // Декон-шлюз 7x5 (X: -3..3, Z: -2..2, Y: 0..4)
                for (int x = -3; x <= 3; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 3 || Math.abs(z) == 2;
                        boolean walkway = (z == 0 && Math.abs(x) <= 2);
                        add(out, origin, x, 0, z, rot, walkway ? floorPlate : (edge ? trim : wall), !walkway);
                    }
                }
                for (int y = 1; y <= 3; y++) {
                    for (int x = -3; x <= 3; x++) {
                        for (int z = -2; z <= 2; z++) {
                            boolean edge = Math.abs(x) == 3 || Math.abs(z) == 2;
                            boolean corner = Math.abs(x) == 3 && Math.abs(z) == 2;
                            if (!edge) continue;
                            // Airlock doorway openings on west/east ends
                            if (Math.abs(x) == 3 && z == 0 && y <= 2) continue;
                            boolean window = (y == 2 && Math.abs(z) == 2 && Math.abs(x) <= 1);
                            add(out, origin, x, y, z, rot, window ? glass : (corner ? beam : wall), !window);
                        }
                    }
                }
                // Shield Gate at entry + Decon Chamber Controller inside
                add(out, origin, -3, 1, 0, rot, gate, false);
                add(out, origin, 0, 1, -1, rot, decon, false);
                add(out, origin, 0, 1, 1, rot, cable, false);
                add(out, origin, -1, 1, 1, rot, cable, false);
                add(out, origin, 1, 1, 1, rot, cable, false);
                // Sealed roof at y=4
                for (int x = -3; x <= 3; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 3 || Math.abs(z) == 2;
                        if (z == 0 && (x == -1 || x == 1)) {
                            add(out, origin, x, 4, z, rot, light, false);
                        } else if (edge) {
                            addState(out, origin, x, 4, z, rot, slabState(roof, SlabType.BOTTOM), true);
                        } else {
                            add(out, origin, x, 4, z, rot, trim, true);
                        }
                    }
                }
            }
            case 24 -> { // Огневой бастион 7x6 (X: -3..3, Z: -2..3, 2 TaCZ pedestals + ammo)
                for (int x = -3; x <= 3; x++) {
                    for (int z = -2; z <= 3; z++) {
                        boolean corner = Math.abs(x) == 3 && (z == -2 || z == 3);
                        boolean edge = Math.abs(x) == 3 || z == -2 || z == 3;
                        boolean conduit = (z == 0 && Math.abs(x) <= 2) || (x == 0 && z >= 0 && z <= 2);
                        add(out, origin, x, 0, z, rot, conduit ? cable : (corner ? trim : (edge ? beam : wall)), !conduit);
                    }
                }
                // Lower bunker walls (y=1..2) with rear approach stair
                for (int y = 1; y <= 2; y++) {
                    for (int x = -3; x <= 3; x++) {
                        for (int z = -2; z <= 3; z++) {
                            boolean edge = Math.abs(x) == 3 || z == -2 || z == 3;
                            boolean corner = Math.abs(x) == 3 && (z == -2 || z == 3);
                            if (!edge) continue;
                            if (z == 3 && x == 0 && y == 1) {
                                addState(out, origin, x, y, z, rot, stairState(stair, Direction.NORTH, Half.BOTTOM, rot), true);
                                continue;
                            }
                            if (z == 3 && x == 0 && y == 2) continue;
                            add(out, origin, x, y, z, rot, corner ? trim : wall, true);
                        }
                    }
                }
                // Elevated firing deck at y=3
                for (int x = -3; x <= 3; x++) {
                    for (int z = -2; z <= 3; z++) {
                        boolean isFeed = (z == 0 && (x == -2 || x == 0 || x == 2));
                        if (isFeed) {
                            add(out, origin, x, 3, z, rot, cable, false);
                        } else {
                            addState(out, origin, x, 3, z, rot, slabState(slab, SlabType.TOP), true);
                        }
                    }
                }
                // 2x TaCZ Turret Pedestals + 2x Ammo Chests + Supply Depot + vertical cable spine
                add(out, origin, 0, 1, 0, rot, cable, false);
                add(out, origin, 0, 2, 0, rot, cable, false);
                add(out, origin, 0, 1, 1, rot, depot, false);
                add(out, origin, -2, 4, 0, rot, pedestal, false);
                add(out, origin, 2, 4, 0, rot, pedestal, false);
                add(out, origin, -1, 4, 0, rot, chest, false);
                add(out, origin, 1, 4, 0, rot, chest, false);
                add(out, origin, 0, 4, -2, rot, light, false);
                // Parapet cornice ring at y=4
                for (int x = -3; x <= 3; x++) {
                    for (int z = -2; z <= 3; z++) {
                        boolean edge = Math.abs(x) == 3 || z == -2 || z == 3;
                        if (!edge || (x == 0 && z == -2)) continue;
                        if (z == 3 && x == 0) continue;
                        add(out, origin, x, 4, z, rot, (Math.abs(x) == 3 || x == 0) ? cornice : slab, true);
                    }
                }
                // Corner warning beacon caps at y=5
                for (int sx : new int[]{-3, 3}) {
                    for (int sz : new int[]{-2, 3}) {
                        add(out, origin, sx, 5, sz, rot, trim, true);
                    }
                }
            }
            case 25 -> { // Передовой ангар дронов 9x7 (X: -4..4, Z: -3..3, Y: 0..4)
                for (int x = -4; x <= 4; x++) {
                    for (int z = -3; z <= 3; z++) {
                        boolean corner = Math.abs(x) == 4 && Math.abs(z) == 3;
                        boolean edge = Math.abs(x) == 4 || Math.abs(z) == 3;
                        boolean padLine = (Math.abs(x) <= 2 && Math.abs(z) <= 1);
                        if (z == -3 && Math.abs(x) <= 2) {
                            addState(out, origin, x, 0, z, rot, stairState(stair, Direction.SOUTH, Half.BOTTOM, rot), true);
                        } else if (x == 0 && z == 2) {
                            add(out, origin, x, 0, z, rot, cable, false);
                        } else {
                            add(out, origin, x, 0, z, rot,
                                    corner ? trim : (edge ? beam : (padLine ? floorPlate : wall)), !padLine);
                        }
                    }
                }
                // Hangar bay equipment
                add(out, origin, 0, 1, 0, rot, hangar, false);
                add(out, origin, -3, 1, 2, rot, depot, false);
                add(out, origin, -2, 1, 2, rot, chest, false);
                add(out, origin, 2, 1, 2, rot, chest, false);
                add(out, origin, 3, 1, 2, rot, telemetry, false);
                // Side structural arches (open front bay at z=-3 for drone launch)
                for (int y = 1; y <= 3; y++) {
                    for (int x : new int[]{-4, 4}) {
                        for (int z = -3; z <= 3; z++) {
                            if (Math.abs(z) == 3 || z == 0) {
                                add(out, origin, x, y, z, rot, beam, true);
                            } else if (y == 2) {
                                add(out, origin, x, y, z, rot, glass, false);
                            } else {
                                add(out, origin, x, y, z, rot, wall, true);
                            }
                        }
                    }
                    // Rear bulkhead
                    for (int x = -3; x <= 3; x++) {
                        add(out, origin, x, y, 3, rot, (Math.abs(x) == 2 && y == 2) ? glass : wall, !(Math.abs(x) == 2 && y == 2));
                    }
                }
                // Hangar canopy roof at y=4
                for (int x = -4; x <= 4; x++) {
                    for (int z = -3; z <= 3; z++) {
                        boolean beacon = (z == -3 && (Math.abs(x) == 3 || x == 0)) || (z == 0 && Math.abs(x) == 2);
                        boolean edge = Math.abs(x) == 4 || Math.abs(z) == 3;
                        if (beacon) {
                            add(out, origin, x, 4, z, rot, light, false);
                        } else if (edge) {
                            addState(out, origin, x, 4, z, rot, slabState(roof, SlabType.BOTTOM), true);
                        } else {
                            addState(out, origin, x, 4, z, rot, slabState(roof, SlabType.TOP), true);
                        }
                    }
                }
            }
            case 26 -> { // Вышка радара 5x9 (X: -2..2, Z: -2..2, Y: 0..8)
                // Reinforced base pad
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        if (edge && (x == 0 || z == 0)) {
                            Direction d = z == -2 ? Direction.SOUTH : (z == 2 ? Direction.NORTH : (x == -2 ? Direction.EAST : Direction.WEST));
                            addState(out, origin, x, 0, z, rot, stairState(stair, d, Half.BOTTOM, rot), true);
                        } else {
                            add(out, origin, x, 0, z, rot, (x == 0 && z == 0) ? cable : (edge ? beam : trim), !(x == 0 && z == 0));
                        }
                    }
                }
                // Lattice tower spine y=1..5
                for (int y = 1; y <= 5; y++) {
                    add(out, origin, 0, y, 0, rot, cable, false);
                    int r = y <= 3 ? 2 : 1;
                    for (int sx : new int[]{-r, r}) {
                        for (int sz : new int[]{-r, r}) {
                            add(out, origin, sx, y, sz, rot, beam, true);
                        }
                    }
                    if (y == 3) {
                        for (int x = -1; x <= 1; x++) {
                            add(out, origin, x, y, -1, rot, cornice, true);
                            add(out, origin, x, y, 1, rot, cornice, true);
                        }
                    }
                }
                // Telemetry console at base
                add(out, origin, 0, 1, -1, rot, telemetry, false);
                // Upper sensor deck at y=5 (5x5)
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        if (x == 0 && z == 0) continue;
                        addState(out, origin, x, 5, z, rot, edge ? slabState(slab, SlabType.TOP) : trim.defaultBlockState(), true);
                    }
                }
                // Corner safety rails & Sensor Radar mounted at y=6
                for (int sx : new int[]{-2, 2}) {
                    for (int sz : new int[]{-2, 2}) {
                        add(out, origin, sx, 6, sz, rot, cornice, true);
                        add(out, origin, sx, 7, sz, rot, light, false);
                    }
                }
                add(out, origin, 0, 6, 0, rot, radar, false);
                // Central high-gain mast extending to y=8
                add(out, origin, -2, 8, 0, rot, cornice, true);
                add(out, origin, 2, 8, 0, rot, cornice, true);
            }
            case 27 -> { // Транспортный терминал 5x5 (Outpost Teleporter)
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                        boolean cross = (x == 0 || z == 0) && !edge;
                        if (edge && (x == 0 || z == 0)) {
                            Direction d = z == -2 ? Direction.SOUTH : (z == 2 ? Direction.NORTH : (x == -2 ? Direction.EAST : Direction.WEST));
                            addState(out, origin, x, 0, z, rot, stairState(stair, d, Half.BOTTOM, rot), true);
                        } else {
                            add(out, origin, x, 0, z, rot, corner ? trim : (cross ? cable : wall), !cross);
                        }
                    }
                }
                // Center teleporter pad (safe fallback to Outpost Node if unregistered yet)
                add(out, origin, 0, 1, 0, rot, teleporter, false);
                add(out, origin, -1, 1, -1, rot, cap, false);
                add(out, origin, 1, 1, 1, rot, cap, false);
                add(out, origin, -1, 1, 1, rot, floorPlate, false);
                add(out, origin, 1, 1, -1, rot, floorPlate, false);
                // Corner energy pillars y=1..3
                for (int y = 1; y <= 3; y++) {
                    for (int sx : new int[]{-2, 2}) {
                        for (int sz : new int[]{-2, 2}) {
                            add(out, origin, sx, y, sz, rot, y == 3 ? trim : beam, true);
                        }
                    }
                }
                // Overhead ring frame y=4
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        if (!edge) continue;
                        if (x == 0 && z == 0) continue;
                        add(out, origin, x, 4, z, rot, (x == 0 || z == 0) ? light : slab, !(x == 0 || z == 0));
                    }
                }
            }
        }
        return out;
    }
}
