package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.Method;

/**
 * Zero-hard-dependency Lost Cities + Spore aftermath chunk coupling (V24 #220).
 *
 * <p>Registers onto {@code mcjty.lostcities.api.LostCityEvent$PostGenCityChunkEvent} strictly
 * when {@code lostcities} is loaded. HARD SAFETY RULE (#216 #2): mutates blocks strictly inside
 * the single {@link ChunkAccess} provided by the event (NO neighbor chunk reads/writes,
 * NO entity spawning, NO {@code getServer()} calls during chunkgen!).</p>
 */
public final class LostCitiesSporeCompat {
    private static boolean registered = false;

    private LostCitiesSporeCompat() {}

    @SuppressWarnings("unchecked")
    public static void registerIfPresent() {
        if (registered || !ModList.get().isLoaded("lostcities")) return;
        try {
            Class<? extends Event> eventClass = (Class<? extends Event>)
                    Class.forName("mcjty.lostcities.api.LostCityEvent$PostGenCityChunkEvent");
            Method getChunkAccess = eventClass.getMethod("getChunkAccess");
            Method getChunkX = eventClass.getMethod("getChunkX");
            Method getChunkZ = eventClass.getMethod("getChunkZ");

            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, eventClass, event -> {
                try {
                    Object caObj = getChunkAccess.invoke(event);
                    if (!(caObj instanceof ChunkAccess chunk)) return;
                    int cx = ((Number) getChunkX.invoke(event)).intValue();
                    int cz = ((Number) getChunkZ.invoke(event)).intValue();
                    decorateCityChunk(chunk, cx, cz);
                } catch (Throwable ignored) {
                }
            });
            registered = true;
            BaseNexusMod.LOGGER.info("BaseNexus: LostCities PostGenCityChunkEvent hook registered (single-chunk safe mode).");
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.warn("BaseNexus: Could not bind LostCities API ({}); skipping city decay coupling.", t.toString());
        }
    }

    /**
     * Strictly single-chunk deterministic quarantine dressing (no neighbor reads, no entities!).
     */
    private static void decorateCityChunk(ChunkAccess chunk, int cx, int cz) {
        int seed = cx * 73428767 ^ cz * 912931;
        // ~33% of city chunks show visible Spore/quarantine scorch patches
        if (Math.floorMod(seed, 3) != 0) return;

        int minY = chunk.getMinBuildHeight() + 1;
        int maxY = Math.min(chunk.getMaxBuildHeight() - 2, chunk.getMinBuildHeight() + 140);
        int baseX = cx << 4;
        int baseZ = cz << 4;

        BlockState slag = BaseNexusMod.VITRIFIED_CRATER_SLAG_BLOCK.get().defaultBlockState();
        BlockState scorched = BaseNexusMod.SCORCHED_MYCELIUM_BLOCK.get().defaultBlockState();
        BlockState charred = BaseNexusMod.CHARRED_FLESH_CRUST_BLOCK.get().defaultBlockState();
        BlockState ash = BaseNexusMod.EMBER_ASH_LAYER_BLOCK.get().defaultBlockState();

        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
        boolean heavy = Math.floorMod(seed >> 3, 4) == 0;

        for (int lx = 2; lx < 14; lx += 2) {
            for (int lz = 2; lz < 14; lz += 2) {
                int h = Math.abs((baseX + lx) * 31 + (baseZ + lz) * 17 ^ seed);
                if ((h & 3) == 0) continue;

                // Scan downward from typical Lost Cities surface band inside this chunk only
                int scanTop = Math.min(maxY, 96);
                int scanBot = Math.max(minY, 56);
                for (int y = scanTop; y >= scanBot; y--) {
                    mp.set(baseX + lx, y, baseZ + lz);
                    BlockState st = chunk.getBlockState(mp);
                    if (st.isAir() || st.is(Blocks.BEDROCK) || !st.getFluidState().isEmpty()) continue;
                    above.set(baseX + lx, y + 1, baseZ + lz);
                    if (!chunk.getBlockState(above).isAir()) break;
                    if (st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.STONE) || st.is(Blocks.COBBLESTONE)
                            || st.is(Blocks.STONE_BRICKS) || st.is(Blocks.DEEPSLATE_BRICKS)
                            || st.is(Blocks.GRAY_CONCRETE) || st.is(Blocks.LIGHT_GRAY_CONCRETE)
                            || st.is(Blocks.POLISHED_ANDESITE) || st.is(Blocks.BLACK_CONCRETE)) {
                        BlockState repl = heavy
                                ? ((h % 5 == 0) ? slag : (h % 2 == 0 ? scorched : charred))
                                : ((h % 3 == 0) ? scorched : charred);
                        chunk.setBlockState(mp, repl, false);
                        if ((h % 7 == 0) && y + 1 < chunk.getMaxBuildHeight()) {
                            chunk.setBlockState(above, ash, false);
                        }
                    }
                    break;
                }
            }
        }
    }
}
