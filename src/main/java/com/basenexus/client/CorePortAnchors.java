package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.InfectedCoreBlock;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.NexusDummyBlockEntity;
import com.basenexus.block.OutpostNodeBlock;
import com.basenexus.block.OutpostNodeBlockEntity;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import com.basenexus.block.RelicGeneratorBlockEntity;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.io.Reader;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Exact Port Anchor Registry (client-only):
 * Reads bone pivot coordinates (port_fe_n/s/e/w, port_kinetic, port_coolant, port_data, wire_anchor*)
 * directly from GeckoLib .geo.json models and caches them per ResourceLocation and per BlockPos/tier/facing.
 * Replaces hardcoded (0.5, 0.75, 0.5) / (0.5, 0.85, 0.5) cable/tether attachment points.
 */
public final class CorePortAnchors {
    public static final String[] FE_PORT_CANDIDATES = {
            "port_fe_n", "port_fe_s", "port_fe_e", "port_fe_w", "port_fe", "wire_anchor", "wire_anchor_l", "wire_anchor_r"
    };
    public static final String[] OUTPOST_PORT_CANDIDATES = {
            "port_fe_n", "port_fe_s", "port_fe_e", "port_fe_w", "wire_anchor"
    };

    private static final ResourceLocation[] CORE_GEOS = {
            geo("geo/block/base_core_t0.geo.json"),
            geo("geo/block/base_core_t1.geo.json"),
            geo("geo/block/base_core_t2.geo.json"),
            geo("geo/block/base_core_t3.geo.json"),
            geo("geo/block/base_core_t4.geo.json"),
            geo("geo/block/base_core_t5.geo.json")
    };
    private static final ResourceLocation[] INFECTED_GEOS = {
            geo("geo/block/infected_core_t0.geo.json"),
            geo("geo/block/infected_core_t1.geo.json"),
            geo("geo/block/infected_core_t2.geo.json"),
            geo("geo/block/infected_core_t3.geo.json"),
            geo("geo/block/infected_core_t4.geo.json"),
            geo("geo/block/infected_core_t5.geo.json")
    };
    private static final ResourceLocation OUTPOST_INTACT_GEO = geo("geo/block/outpost_node.geo.json");
    private static final ResourceLocation OUTPOST_CORRUPTED_GEO = geo("geo/block/outpost_node_corrupted.geo.json");
    private static final ResourceLocation TELEPORTER_GEO = geo("geo/block/outpost_teleporter.geo.json");

    private static final PowerRelayPoleModel POLE_MODEL = new PowerRelayPoleModel();
    private static final RelicGeneratorModel RELIC_MODEL = new RelicGeneratorModel();

    private static final Map<ResourceLocation, Map<String, Vec3>> GEO_PORT_CACHE = new ConcurrentHashMap<>();
    private static final Map<AnchorKey, Vec3> WORLD_ANCHOR_CACHE = new ConcurrentHashMap<>();
    private static final int MAX_WORLD_CACHE_SIZE = 2048;

    private record AnchorKey(BlockPos pos, ResourceLocation geo, Direction facing, double yShift, String portName) {}

    private CorePortAnchors() {}

    private static ResourceLocation geo(String path) {
        return ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, path);
    }

    public static ResourceLocation getCoreGeo(int tier) {
        return CORE_GEOS[Math.max(0, Math.min(CORE_GEOS.length - 1, tier))];
    }

    public static ResourceLocation getInfectedCoreGeo(int tier) {
        return INFECTED_GEOS[Math.max(0, Math.min(INFECTED_GEOS.length - 1, tier))];
    }

    public static ResourceLocation getOutpostGeo(boolean corrupted) {
        return corrupted ? OUTPOST_CORRUPTED_GEO : OUTPOST_INTACT_GEO;
    }

    public static ResourceLocation getTeleporterGeo() {
        return TELEPORTER_GEO;
    }

    public static void clearCache() {
        GEO_PORT_CACHE.clear();
        WORLD_ANCHOR_CACHE.clear();
    }

    public static Map<String, Vec3> getAllPortLocalOffsets(ResourceLocation geoLoc) {
        return GEO_PORT_CACHE.computeIfAbsent(geoLoc, CorePortAnchors::parseGeoPorts);
    }

    @Nullable
    public static Vec3 getPortLocalOffset(ResourceLocation geoLoc, String portName) {
        return getAllPortLocalOffsets(geoLoc).get(portName);
    }

    public static int getLoadedPortCount(ResourceLocation geoLoc) {
        return getAllPortLocalOffsets(geoLoc).size();
    }

    public static int getTotalCachedPorts() {
        int sum = 0;
        for (Map<String, Vec3> m : GEO_PORT_CACHE.values()) {
            sum += m.size();
        }
        return sum;
    }

    private static Map<String, Vec3> parseGeoPorts(ResourceLocation geoLoc) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return Collections.emptyMap();
        Optional<Resource> resOpt = mc.getResourceManager().getResource(geoLoc);
        if (resOpt.isEmpty()) return Collections.emptyMap();

        Map<String, Vec3> ports = new HashMap<>();
        try (Reader reader = resOpt.get().openAsReader()) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            JsonArray geos = root.getAsJsonArray("minecraft:geometry");
            if (geos == null || geos.isEmpty()) return Collections.emptyMap();
            JsonObject geoObj = geos.get(0).getAsJsonObject();
            JsonArray bones = geoObj.getAsJsonArray("bones");
            if (bones == null) return Collections.emptyMap();

            for (JsonElement elem : bones) {
                if (!elem.isJsonObject()) continue;
                JsonObject bone = elem.getAsJsonObject();
                String name = bone.has("name") ? bone.get("name").getAsString() : "";
                if (isAnchorBone(name) && bone.has("pivot")) {
                    Vec3 local = pivotToLocal(bone.getAsJsonArray("pivot"));
                    if (local != null) ports.put(name, local);
                }
                if (bone.has("locators") && bone.get("locators").isJsonObject()) {
                    JsonObject locators = bone.getAsJsonObject("locators");
                    for (Map.Entry<String, JsonElement> entry : locators.entrySet()) {
                        String locName = entry.getKey();
                        if (!isAnchorBone(locName)) continue;
                        JsonElement val = entry.getValue();
                        JsonArray arr = val.isJsonArray() ? val.getAsJsonArray()
                                : (val.isJsonObject() && val.getAsJsonObject().has("offset")
                                ? val.getAsJsonObject().getAsJsonArray("offset") : null);
                        Vec3 local = pivotToLocal(arr);
                        if (local != null) ports.put(locName, local);
                    }
                }
            }
        } catch (Throwable ignored) {
            return Collections.emptyMap();
        }
        return ports.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(ports);
    }

    private static boolean isAnchorBone(String name) {
        return name.startsWith("port_") || name.startsWith("wire_anchor") || name.equals("crystal");
    }

    @Nullable
    private static Vec3 pivotToLocal(@Nullable JsonArray arr) {
        if (arr == null || arr.size() < 3) return null;
        double px = arr.get(0).getAsDouble();
        double py = arr.get(1).getAsDouble();
        double pz = arr.get(2).getAsDouble();
        // Matches GeckoLib block renderer orientation: -X/16, +Y/16, +Z/16
        return new Vec3(-px / 16.0D, py / 16.0D, pz / 16.0D);
    }

    private static Vec3 rotateLocal(Vec3 local, Direction facing) {
        return switch (facing) {
            case SOUTH -> new Vec3(-local.x, local.y, -local.z);
            case WEST -> new Vec3(local.z, local.y, -local.x);
            case EAST -> new Vec3(-local.z, local.y, local.x);
            default -> local;
        };
    }

    public static Vec3 getPortWorldPos(ResourceLocation geoLoc, BlockPos origin, Direction facing,
                                       double yShift, String portName, Vec3 fallbackLocal) {
        if (WORLD_ANCHOR_CACHE.size() > MAX_WORLD_CACHE_SIZE) {
            WORLD_ANCHOR_CACHE.clear();
        }
        AnchorKey key = new AnchorKey(origin.immutable(), geoLoc, facing, yShift, portName);
        Vec3 cached = WORLD_ANCHOR_CACHE.get(key);
        if (cached != null) return cached;

        Vec3 local = getPortLocalOffset(geoLoc, portName);
        boolean found = local != null;
        Vec3 useLocal = found ? local : fallbackLocal;
        Vec3 rot = rotateLocal(useLocal, facing);
        Vec3 world = new Vec3(origin.getX() + 0.5D + rot.x, origin.getY() + yShift + rot.y, origin.getZ() + 0.5D + rot.z);
        if (found) {
            WORLD_ANCHOR_CACHE.put(key, world);
        }
        return world;
    }

    public static Vec3 getNearestPortWorldPos(ResourceLocation geoLoc, BlockPos origin, Direction facing,
                                              double yShift, Vec3 fromWorldPos, Vec3 fallbackLocal,
                                              String... candidatePortNames) {
        Map<String, Vec3> map = getAllPortLocalOffsets(geoLoc);
        Vec3 best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (String name : candidatePortNames) {
            Vec3 local = map.get(name);
            if (local == null) continue;
            Vec3 candidate = getPortWorldPos(geoLoc, origin, facing, yShift, name, local);
            double d = candidate.distanceToSqr(fromWorldPos);
            if (d < bestDistSq) {
                bestDistSq = d;
                best = candidate;
            }
        }
        if (best != null) return best;
        Vec3 rot = rotateLocal(fallbackLocal, facing);
        return new Vec3(origin.getX() + 0.5D + rot.x, origin.getY() + yShift + rot.y, origin.getZ() + 0.5D + rot.z);
    }

    public static Vec3 getCorePortAnchor(BaseCoreBlockEntity core, String portName) {
        int tier = core.getTier();
        double yShift = tier >= 1 ? -1.0D : 0.0D;
        return getPortWorldPos(getCoreGeo(tier), core.getBlockPos(), Direction.NORTH, yShift,
                portName, new Vec3(0.0D, tier >= 1 ? 1.5D : 0.85D, 0.0D));
    }

    public static Vec3 getBestCoreFeAnchor(BaseCoreBlockEntity core, Vec3 fromWorldPos) {
        int tier = core.getTier();
        double yShift = tier >= 1 ? -1.0D : 0.0D;
        Vec3 fallback = new Vec3(0.0D, tier >= 1 ? 1.35D : 0.85D, 0.0D);
        return getNearestPortWorldPos(getCoreGeo(tier), core.getBlockPos(), Direction.NORTH, yShift,
                fromWorldPos, fallback, FE_PORT_CANDIDATES);
    }

    public static Vec3 getOutpostAnchor(OutpostNodeBlockEntity node, Vec3 fromWorldPos) {
        Direction facing = node.getBlockState().hasProperty(OutpostNodeBlock.FACING)
                ? node.getBlockState().getValue(OutpostNodeBlock.FACING)
                : Direction.NORTH;
        ResourceLocation geoLoc = getOutpostGeo(node.isCorrupted());
        if (!GEO_PORT_CACHE.containsKey(geoLoc) && node.isCorrupted() && getAllPortLocalOffsets(geoLoc).isEmpty()) {
            geoLoc = OUTPOST_INTACT_GEO;
        }
        return getNearestPortWorldPos(geoLoc, node.getBlockPos(), facing, 0.0D,
                fromWorldPos, new Vec3(0.0D, 1.25D, 0.0D), OUTPOST_PORT_CANDIDATES);
    }

    public static Vec3 getInfectedCoreAnchor(InfectedCoreBlockEntity core, Vec3 fromWorldPos) {
        Direction facing = core.getBlockState().hasProperty(InfectedCoreBlock.FACING)
                ? core.getBlockState().getValue(InfectedCoreBlock.FACING)
                : Direction.NORTH;
        return getNearestPortWorldPos(getInfectedCoreGeo(core.getTier()), core.getBlockPos(), facing, 0.0D,
                fromWorldPos, new Vec3(0.0D, 1.2D, 0.0D), "port_data", "wire_anchor", "crystal");
    }

    public static Vec3 getPoleAnchor(PowerRelayPoleBlockEntity pole, String boneName, double fallbackXOffset) {
        BlockPos pos = pole.getBlockPos();
        try {
            ResourceLocation geoLoc = POLE_MODEL.getModelResource(pole);
            Vec3 local = getPortLocalOffset(geoLoc, boneName);
            if (local == null && !boneName.equals("wire_anchor")) {
                local = getPortLocalOffset(geoLoc, "wire_anchor");
            }
            if (local != null) {
                return new Vec3(pos.getX() + 0.5D + local.x, pos.getY() + local.y, pos.getZ() + 0.5D + local.z);
            }
        } catch (Throwable ignored) {}
        return new Vec3(pos.getX() + 0.5D + fallbackXOffset, pos.getY() + pole.getTier().fallbackAnchorY, pos.getZ() + 0.5D);
    }

    public static Vec3 getRelicAnchor(RelicGeneratorBlockEntity relic) {
        BlockPos pos = relic.getBlockPos();
        try {
            ResourceLocation geoLoc = RELIC_MODEL.getModelResource(relic);
            Vec3 local = getPortLocalOffset(geoLoc, "wire_anchor");
            if (local == null) local = getPortLocalOffset(geoLoc, "port_fe");
            if (local != null) {
                return new Vec3(pos.getX() + 0.5D + local.x, pos.getY() + local.y, pos.getZ() + 0.5D + local.z);
            }
        } catch (Throwable ignored) {}
        return new Vec3(pos.getX() + 0.5D, pos.getY() + 1.25D, pos.getZ() + 0.5D);
    }

    /**
     * Resolves an exact world-space attachment point for any power drop-line or tether target.
     * Transparently follows {@link NexusDummyBlockEntity} to its master multiblock entity and picks
     * the closest matching socket bone from GeckoLib .geo.json.
     */
    public static Vec3 resolveDropTargetAnchor(Level level, BlockPos targetPos, Vec3 fromWorldPos) {
        if (level != null && level.isLoaded(targetPos)) {
            BlockEntity be = level.getBlockEntity(targetPos);
            if (be instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                BlockEntity master = dummy.getMasterBlockEntity();
                if (master != null) {
                    be = master;
                }
            }
            if (be instanceof BaseCoreBlockEntity core) {
                return getBestCoreFeAnchor(core, fromWorldPos);
            }
            if (be instanceof OutpostNodeBlockEntity node) {
                return getOutpostAnchor(node, fromWorldPos);
            }
            if (be instanceof RelicGeneratorBlockEntity relic) {
                return getRelicAnchor(relic);
            }
            if (be instanceof PowerRelayPoleBlockEntity pole) {
                return getPoleAnchor(pole, pole.getTier().dualAnchor ? "wire_anchor_l" : "wire_anchor", 0.0D);
            }
            if (be instanceof InfectedCoreBlockEntity inf) {
                return getInfectedCoreAnchor(inf, fromWorldPos);
            }
        }
        return new Vec3(targetPos.getX() + 0.5D, targetPos.getY() + 0.75D, targetPos.getZ() + 0.5D);
    }
}
