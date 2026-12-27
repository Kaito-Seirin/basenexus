package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.ConstructionScaffoldBlock;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.block.OutpostNodeBlockEntity;
import com.basenexus.block.PoleTier;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import com.basenexus.block.RelicGeneratorBlockEntity;
import com.basenexus.entity.NexusDroneEntity;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Рендерит в 3D мире:
 * 1) Объёмные лазерные лучи сборки/логистики от дронов Нексуса к целевым блокам.
 * 2) Провисающие воздушные провода ЛЭП (catenary) между точками wire_anchor опор LV/MV/HV (MST) и к постройкам (ближайшая опора).
 * 3) Визуальные шлейфы от реликтовых генераторов (<= 6 блоков от Ядра).
 */
public final class DroneLaserAndPowerLineRenderer {
    private static final ResourceLocation BEAM_TEX =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/shield_glass.png");
    private static final RenderType BEAM_TYPE = BeamRenderTypes.create(BEAM_TEX);
    private static final RenderType WIRE_TYPE =
            RenderType.entityCutoutNoCull(ResourceLocation.withDefaultNamespace("textures/misc/white.png"));
    private static final float WIRE_HALF_WIDTH = 0.015F;
    private static final List<BlockPos> CACHED_SCAFFOLDS = new ArrayList<>();
    private static long lastScaffoldScanTick = -100L;

    private DroneLaserAndPowerLineRenderer() {}

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        PoseStack ps = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buf.getBuffer(BEAM_TYPE);
        boolean drewBeams = false;
        boolean drewWires = false;
        boolean drewFrames = false;
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;

        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose pose = ps.last();

        Set<BlockPos> frameTargets = new LinkedHashSet<>();

        // 1. Real 3D volumetric laser beams from active Nexus Drones to their construction/ammo targets
        AABB droneBox = mc.player.getBoundingBox().inflate(96.0D);
        List<NexusDroneEntity> drones = mc.level.getEntitiesOfClass(NexusDroneEntity.class, droneBox);
        for (NexusDroneEntity drone : drones) {
            if (drone.isArkEvacActive()) {
                float cableLen = drone.getEvacCableLength();
                if (cableLen > 0.05F) {
                    float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
                    double sx = drone.xo + (drone.getX() - drone.xo) * pt;
                    double sy = drone.yo + (drone.getY() - drone.yo) * pt;
                    double sz = drone.zo + (drone.getZ() - drone.zo) * pt;
                    drawBeamQuadPair(vc, pose, sx, sy, sz, sx, sy - cableLen, sz, 0.04F, 0.25F, 0.90F, 1.0F, 0.90F, time * 1.5F, 0xF000F0);
                    drewBeams = true;
                }
            }
            BlockPos target = drone.getBeamTarget();
            if (target == null || target.equals(BlockPos.ZERO)) continue;
            if (drone.getRole() == NexusDroneEntity.Role.BUILDER) {
                frameTargets.add(target.immutable());
            }
            float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
            double sx = drone.xo + (drone.getX() - drone.xo) * pt;
            double sy = drone.yo + (drone.getY() - drone.yo) * pt + 0.18D;
            double sz = drone.zo + (drone.getZ() - drone.zo) * pt;
            double tx = target.getX() + 0.5D;
            double ty = target.getY() + 0.5D;
            double tz = target.getZ() + 0.5D;

            int col = drone.getBeamColor();
            float r = ((col >> 16) & 0xFF) / 255.0F;
            float g = ((col >> 8) & 0xFF) / 255.0F;
            float b = (col & 0xFF) / 255.0F;

            float pulseW = 0.085F + 0.02F * (float) Math.sin(time * 18.0F + drone.getId());
            drawBeamQuadPair(vc, pose, sx, sy, sz, tx, ty, tz, pulseW, r, g, b, 0.55F, time * 2.5F, 0xF000F0);
            drawBeamQuadPair(vc, pose, sx, sy, sz, tx, ty, tz, pulseW * 0.42F, 1.0F, 1.0F, 1.0F, 0.92F, time * 4.0F, 0xF000F0);
            drewBeams = true;
        }

        // 2. Overhead sagging catenary power cables: Minimum Spanning Tree between poles + single nearest pole per building
        VertexConsumer wireVc = buf.getBuffer(WIRE_TYPE);
        List<BlockPos> allPolePositions = PowerRelayPoleBlockEntity.getAllPoles(mc.level);
        List<PowerRelayPoleBlockEntity> visiblePoles = new ArrayList<>();
        for (BlockPos p : allPolePositions) {
            if (p.distToCenterSqr(cam.x, cam.y, cam.z) <= 160.0D * 160.0D
                    && mc.level.getBlockEntity(p) instanceof PowerRelayPoleBlockEntity pole) {
                visiblePoles.add(pole);
            }
        }

        int n = visiblePoles.size();
        if (n >= 2) {
            List<PoleEdge> edges = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                PowerRelayPoleBlockEntity poleA = visiblePoles.get(i);
                BlockPos posA = poleA.getBlockPos();
                double rangeA = poleA.getTier().wireRange;
                for (int j = i + 1; j < n; j++) {
                    PowerRelayPoleBlockEntity poleB = visiblePoles.get(j);
                    BlockPos posB = poleB.getBlockPos();
                    double maxRange = Math.min(rangeA, poleB.getTier().wireRange);
                    double distSqr = posA.distSqr(posB);
                    if (distSqr <= maxRange * maxRange) {
                        edges.add(new PoleEdge(i, j, distSqr));
                    }
                }
            }
            edges.sort(Comparator.comparingDouble(e -> e.distSqr));

            int[] parent = new int[n];
            for (int i = 0; i < n; i++) parent[i] = i;

            for (PoleEdge edge : edges) {
                int ra = findRoot(parent, edge.a);
                int rb = findRoot(parent, edge.b);
                if (ra == rb) continue;
                parent[ra] = rb;

                PowerRelayPoleBlockEntity poleA = visiblePoles.get(edge.a);
                PowerRelayPoleBlockEntity poleB = visiblePoles.get(edge.b);
                PoleTier tierA = poleA.getTier();
                PoleTier tierB = poleB.getTier();
                double dist = Math.sqrt(edge.distSqr);
                double sag = Math.min(3.5D, 0.35D + dist * 0.045D);

                boolean lineEnergized = poleA.getTrippedCooldownTicks() <= 0 && poleB.getTrippedCooldownTicks() <= 0;
                if (tierA.dualAnchor && tierB.dualAnchor) {
                    Vec3 aL = getPoleAnchor(poleA, "wire_anchor_l", -0.85D);
                    Vec3 bL = getPoleAnchor(poleB, "wire_anchor_l", -0.85D);
                    Vec3 aR = getPoleAnchor(poleA, "wire_anchor_r", 0.85D);
                    Vec3 bR = getPoleAnchor(poleB, "wire_anchor_r", 0.85D);
                    drawCatenary(wireVc, pose, aL, bL, sag, WIRE_HALF_WIDTH, 0.20F, 0.22F, 0.26F, 1.0F, 0.0F, 0x00B000B0);
                    drawCatenary(wireVc, pose, aR, bR, sag, WIRE_HALF_WIDTH, 0.20F, 0.22F, 0.26F, 1.0F, 0.0F, 0x00B000B0);
                    if (lineEnergized) {
                        double phaseL = wirePhase(aL, bL);
                        drewBeams |= drawCatenaryPulse(vc, pose, cam, aL, bL, sag, WIRE_HALF_WIDTH, 0.22F, 0.86F, 1.0F, time, 0.42D, phaseL);
                        drewBeams |= drawCatenaryPulse(vc, pose, cam, aR, bR, sag, WIRE_HALF_WIDTH, 0.22F, 0.86F, 1.0F, time, 0.42D, phaseL + 0.5D);
                    }
                } else {
                    Vec3 pA = getPoleAnchor(poleA, tierA.dualAnchor ? "wire_anchor_l" : "wire_anchor", 0.0D);
                    Vec3 pB = getPoleAnchor(poleB, tierB.dualAnchor ? "wire_anchor_l" : "wire_anchor", 0.0D);
                    drawCatenary(wireVc, pose, pA, pB, sag, WIRE_HALF_WIDTH, 0.26F, 0.24F, 0.22F, 1.0F, 0.0F, 0x00B000B0);
                    if (lineEnergized) {
                        drewBeams |= drawCatenaryPulse(vc, pose, cam, pA, pB, sag, WIRE_HALF_WIDTH, 0.35F, 0.82F, 1.0F, time, 0.38D, wirePhase(pA, pB));
                    }
                }
                drewWires = true;
            }
        }

        // 2b. Pole-to-building drop-lines: each powered building connects only to its single nearest pole
        if (n > 0) {
            Map<BlockPos, Integer> nearestPoleForTarget = new HashMap<>();
            Map<BlockPos, Double> bestDistForTarget = new HashMap<>();
            for (int i = 0; i < n; i++) {
                PowerRelayPoleBlockEntity poleA = visiblePoles.get(i);
                BlockPos posA = poleA.getBlockPos();
                for (BlockPos target : poleA.getCachedDropTargets()) {
                    double d2 = posA.distSqr(target);
                    Double prev = bestDistForTarget.get(target);
                    if (prev == null || d2 < prev) {
                        bestDistForTarget.put(target, d2);
                        nearestPoleForTarget.put(target, i);
                    }
                }
            }
            for (Map.Entry<BlockPos, Integer> entry : nearestPoleForTarget.entrySet()) {
                BlockPos target = entry.getKey();
                PowerRelayPoleBlockEntity poleA = visiblePoles.get(entry.getValue());
                Vec3 anchorA = CorePortAnchors.getPoleAnchor(poleA, poleA.getTier().dualAnchor ? "wire_anchor_l" : "wire_anchor", 0.0D);
                Vec3 dst = CorePortAnchors.resolveDropTargetAnchor(mc.level, target, anchorA);
                drawCatenary(wireVc, pose, anchorA, dst, 0.45D, WIRE_HALF_WIDTH, 0.42F, 0.26F, 0.17F, 1.0F, 0.0F, 0x00B000B0);
                if (poleA.getTrippedCooldownTicks() <= 0) {
                    drewBeams |= drawCatenaryPulse(vc, pose, cam, anchorA, dst, 0.45D, WIRE_HALF_WIDTH, 0.95F, 0.74F, 0.28F, time, 0.52D, wirePhase(anchorA, dst));
                }
                drewWires = true;
            }
        }

        // 3. Free visual tether cables from near-core Relic Generators (<= 6 blocks) to Core (exact .geo.json port anchor)
        for (BlockPos relicPos : RelicGeneratorBlockEntity.getAllRelics(mc.level)) {
            if (relicPos.distToCenterSqr(cam.x, cam.y, cam.z) > 128.0D * 128.0D) continue;
            if (!(mc.level.getBlockEntity(relicPos) instanceof RelicGeneratorBlockEntity relic)) continue;
            BlockPos corePos = relic.getTetherCorePos();
            if (corePos == null) continue;
            Vec3 src = CorePortAnchors.getRelicAnchor(relic);
            Vec3 dst = CorePortAnchors.resolveDropTargetAnchor(mc.level, corePos, src);
            drawCatenary(wireVc, pose, src, dst, 0.35D, WIRE_HALF_WIDTH, 0.38F, 0.28F, 0.20F, 1.0F, 0.0F, 0x00B000B0);
            drewBeams |= drawCatenaryPulse(vc, pose, cam, src, dst, 0.35D, WIRE_HALF_WIDTH, 0.30F, 0.92F, 0.78F, time, 0.56D, wirePhase(src, dst));
            drewWires = true;
        }

        // 3b. Autonomous Outpost Crystal mini-grid tether links to nearby relic generators & turrets
        for (OutpostNodeBlockEntity node : InfectedCoreRegistry.getOutpostNodes(mc.level)) {
            if (node.isCorrupted() || !node.isActive()) continue;
            BlockPos np = node.getBlockPos();
            if (np.distToCenterSqr(cam.x, cam.y, cam.z) > 128.0D * 128.0D) continue;
            for (BlockPos rp : node.getLinkedRelicPositions()) {
                Vec3 dst = CorePortAnchors.resolveDropTargetAnchor(mc.level, rp, Vec3.atCenterOf(np));
                Vec3 src = CorePortAnchors.getOutpostAnchor(node, dst);
                drawCatenary(wireVc, pose, src, dst, 0.30D, WIRE_HALF_WIDTH, 0.25F, 0.45F, 0.55F, 1.0F, 0.0F, 0x00B000B0);
                drewBeams |= drawCatenaryPulse(vc, pose, cam, src, dst, 0.30D, WIRE_HALF_WIDTH, 0.22F, 0.90F, 1.0F, time, 0.50D, wirePhase(src, dst));
                drewWires = true;
            }
            for (BlockPos tp : node.getLinkedTurretPositions()) {
                Vec3 dst = CorePortAnchors.resolveDropTargetAnchor(mc.level, tp, Vec3.atCenterOf(np));
                Vec3 src = CorePortAnchors.getOutpostAnchor(node, dst);
                drawCatenary(wireVc, pose, src, dst, 0.25D, WIRE_HALF_WIDTH * 0.85F, 0.45F, 0.35F, 0.20F, 1.0F, 0.0F, 0x00B000B0);
                drewBeams |= drawCatenaryPulse(vc, pose, cam, src, dst, 0.25D, WIRE_HALF_WIDTH * 0.85F, 1.0F, 0.72F, 0.20F, time, 0.62D, wirePhase(src, dst));
                drewWires = true;
            }
        }

        // 1b. Technological Construction Frame (glowing cyan wireframe + corner struts) around scaffolds & welded blocks
        long gameTick = mc.level.getGameTime();
        if (Math.abs(gameTick - lastScaffoldScanTick) >= 5L) {
            lastScaffoldScanTick = gameTick;
            CACHED_SCAFFOLDS.clear();
            BlockPos center = mc.player.blockPosition();
            for (BlockPos bp : BlockPos.betweenClosed(center.offset(-18, -8, -18), center.offset(18, 8, 18))) {
                if (mc.level.isLoaded(bp) && mc.level.getBlockState(bp).getBlock() instanceof ConstructionScaffoldBlock) {
                    CACHED_SCAFFOLDS.add(bp.immutable());
                    if (CACHED_SCAFFOLDS.size() >= 256) break;
                }
            }
        }
        frameTargets.addAll(CACHED_SCAFFOLDS);
        if (!frameTargets.isEmpty()) {
            VertexConsumer lineVc = buf.getBuffer(RenderType.lines());
            for (BlockPos bp : frameTargets) {
                if (bp.distToCenterSqr(cam.x, cam.y, cam.z) > 64.0D * 64.0D) continue;
                float phase = time * 4.5F + (bp.getX() * 0.35F + bp.getY() * 0.5F + bp.getZ() * 0.35F);
                float pulse = 0.58F + 0.34F * (float) Math.sin(phase);
                LevelRenderer.renderLineBox(ps, lineVc,
                        bp.getX() - 0.012D, bp.getY() - 0.012D, bp.getZ() - 0.012D,
                        bp.getX() + 1.012D, bp.getY() + 1.012D, bp.getZ() + 1.012D,
                        0.05F, 0.90F, 1.0F, pulse);
                drawTechCornerStruts(vc, pose, bp, pulse, time);
                drewFrames = true;
                drewBeams = true;
            }
        }

        ps.popPose();
        if (drewBeams) {
            buf.endBatch(BEAM_TYPE);
        }
        if (drewWires) {
            buf.endBatch(WIRE_TYPE);
        }
        if (drewFrames) {
            buf.endBatch(RenderType.lines());
        }
    }

    private static void drawTechCornerStruts(VertexConsumer vc, PoseStack.Pose pose, BlockPos pos, float pulse, float time) {
        double x0 = pos.getX() - 0.015D;
        double y0 = pos.getY() - 0.015D;
        double z0 = pos.getZ() - 0.015D;
        double x1 = pos.getX() + 1.015D;
        double y1 = pos.getY() + 1.015D;
        double z1 = pos.getZ() + 1.015D;
        double len = 0.24D;
        float halfW = 0.014F;
        float r = 0.08F;
        float g = 0.95F;
        float b = 1.0F;
        float alpha = Math.min(1.0F, pulse + 0.15F);
        float vOff = time * 1.6F;

        for (int cx = 0; cx <= 1; cx++) {
            double x = cx == 0 ? x0 : x1;
            double sx = cx == 0 ? len : -len;
            for (int cy = 0; cy <= 1; cy++) {
                double y = cy == 0 ? y0 : y1;
                double sy = cy == 0 ? len : -len;
                for (int cz = 0; cz <= 1; cz++) {
                    double z = cz == 0 ? z0 : z1;
                    double sz = cz == 0 ? len : -len;
                    drawBeamQuadPair(vc, pose, x, y, z, x + sx, y, z, halfW, r, g, b, alpha, vOff, 0xF000F0);
                    drawBeamQuadPair(vc, pose, x, y, z, x, y + sy, z, halfW, r, g, b, alpha, vOff, 0xF000F0);
                    drawBeamQuadPair(vc, pose, x, y, z, x, y, z + sz, halfW, r, g, b, alpha, vOff, 0xF000F0);
                }
            }
        }
    }

    private record PoleEdge(int a, int b, double distSqr) {}

    private static int findRoot(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static Vec3 getPoleAnchor(PowerRelayPoleBlockEntity pole, String boneName, double fallbackXOffset) {
        return CorePortAnchors.getPoleAnchor(pole, boneName, fallbackXOffset);
    }

    private static final double PULSE_MAX_DIST_SQR = 64.0D * 64.0D;
    private static final int CATENARY_SEGS = 8;

    private static void drawCatenary(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b,
                                     double maxSag, float halfW, float r, float g, float bl, float alpha, float vOff, int light) {
        for (int s = 0; s < CATENARY_SEGS; s++) {
            double t0 = s / (double) CATENARY_SEGS;
            double t1 = (s + 1) / (double) CATENARY_SEGS;
            double sag0 = -Math.sin(t0 * Math.PI) * maxSag;
            double sag1 = -Math.sin(t1 * Math.PI) * maxSag;
            drawBeamQuadPair(vc, pose,
                    a.x + (b.x - a.x) * t0, a.y + (b.y - a.y) * t0 + sag0, a.z + (b.z - a.z) * t0,
                    a.x + (b.x - a.x) * t1, a.y + (b.y - a.y) * t1 + sag1, a.z + (b.z - a.z) * t1,
                    halfW, r, g, bl, alpha, vOff, light);
        }
    }

    /**
     * Рисует лёгкий бегущий светящийся импульс тока вдоль готовой линии catenary,
     * только если камера находится в пределах {@code <= 64} блоков от отрезка.
     */
    private static boolean drawCatenaryPulse(VertexConsumer beamVc, PoseStack.Pose pose, Vec3 cam,
                                             Vec3 a, Vec3 b, double maxSag, float baseHalfW,
                                             float r, float g, float bl, float time, double speed, double phaseOffset) {
        if (distanceToSegmentSqr(cam, a, b) > PULSE_MAX_DIST_SQR) {
            return false;
        }
        double dist = a.distanceTo(b);
        if (dist < 1.25D) {
            return false;
        }
        int pulseCount = dist > 26.0D ? 2 : 1;
        double pulseLenT = Math.max(0.045D, Math.min(0.14D, 1.45D / dist));
        boolean drew = false;
        for (int i = 0; i < pulseCount; i++) {
            double head = (time * speed + phaseOffset + i / (double) pulseCount) % 1.0D;
            if (head < 0.0D) head += 1.0D;
            double tStart = Math.max(0.0D, head - pulseLenT);
            double tEnd = Math.min(1.0D, head);
            if (tEnd - tStart < 0.008D) continue;

            float edgeFade = (float) Math.sin(head * Math.PI);
            float haloAlpha = 0.34F * edgeFade;
            float coreAlpha = 0.72F * edgeFade;
            if (coreAlpha < 0.03F) continue;

            double tMid = (tStart + tEnd) * 0.5D;
            Vec3 p0 = sampleCatenaryPoint(a, b, maxSag, tStart);
            Vec3 p1 = sampleCatenaryPoint(a, b, maxSag, tMid);
            Vec3 p2 = sampleCatenaryPoint(a, b, maxSag, tEnd);
            float vOff = time * 1.4F;

            drawBeamQuadPair(beamVc, pose, p0.x, p0.y, p0.z, p1.x, p1.y, p1.z, baseHalfW * 1.85F, r, g, bl, haloAlpha, vOff, 0xF000F0);
            drawBeamQuadPair(beamVc, pose, p1.x, p1.y, p1.z, p2.x, p2.y, p2.z, baseHalfW * 1.85F, r, g, bl, haloAlpha, vOff, 0xF000F0);
            drawBeamQuadPair(beamVc, pose, p0.x, p0.y, p0.z, p1.x, p1.y, p1.z, baseHalfW * 1.15F, 0.88F, 0.96F, 1.0F, coreAlpha, vOff, 0xF000F0);
            drawBeamQuadPair(beamVc, pose, p1.x, p1.y, p1.z, p2.x, p2.y, p2.z, baseHalfW * 1.15F, 0.88F, 0.96F, 1.0F, coreAlpha, vOff, 0xF000F0);
            drew = true;
        }
        return drew;
    }

    private static Vec3 sampleCatenaryPoint(Vec3 a, Vec3 b, double maxSag, double t) {
        double clamped = Math.max(0.0D, Math.min(1.0D, t));
        double scaled = clamped * CATENARY_SEGS;
        int s = Math.min(CATENARY_SEGS - 1, (int) scaled);
        double localT = scaled - s;
        double t0 = s / (double) CATENARY_SEGS;
        double t1 = (s + 1) / (double) CATENARY_SEGS;
        double sag0 = -Math.sin(t0 * Math.PI) * maxSag;
        double sag1 = -Math.sin(t1 * Math.PI) * maxSag;
        double sag = sag0 + (sag1 - sag0) * localT;
        return new Vec3(
                a.x + (b.x - a.x) * clamped,
                a.y + (b.y - a.y) * clamped + sag,
                a.z + (b.z - a.z) * clamped
        );
    }

    private static double distanceToSegmentSqr(Vec3 p, Vec3 a, Vec3 b) {
        double abx = b.x - a.x;
        double aby = b.y - a.y;
        double abz = b.z - a.z;
        double lenSq = abx * abx + aby * aby + abz * abz;
        if (lenSq < 1e-6D) return p.distanceToSqr(a);
        double t = ((p.x - a.x) * abx + (p.y - a.y) * aby + (p.z - a.z) * abz) / lenSq;
        t = Math.max(0.0D, Math.min(1.0D, t));
        double cx = a.x + abx * t;
        double cy = a.y + aby * t;
        double cz = a.z + abz * t;
        double dx = p.x - cx;
        double dy = p.y - cy;
        double dz = p.z - cz;
        return dx * dx + dy * dy + dz * dz;
    }

    private static double wirePhase(Vec3 a, Vec3 b) {
        double h = (a.x * 0.13D + a.z * 0.17D + b.x * 0.07D + b.z * 0.11D) % 1.0D;
        return h < 0.0D ? h + 1.0D : h;
    }

    private static void drawBeamQuadPair(VertexConsumer vc, PoseStack.Pose pose,
                                         double x0, double y0, double z0,
                                         double x1, double y1, double z1,
                                         float halfW, float r, float g, float b, float a, float vOff, int light) {
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4) return;
        double ux, uy, uz;
        if (Math.abs(dy / len) < 0.9D) {
            ux = -dz; uy = 0.0; uz = dx;
        } else {
            ux = 1.0; uy = 0.0; uz = 0.0;
        }
        double uLen = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux = ux / uLen * halfW; uy = uy / uLen * halfW; uz = uz / uLen * halfW;

        double vx = (dy * uz - dz * uy) / len;
        double vy = (dz * ux - dx * uz) / len;
        double vz = (dx * uy - dy * ux) / len;

        emitRibbon(vc, pose, x0, y0, z0, x1, y1, z1, ux, uy, uz, r, g, b, a, vOff, light);
        emitRibbon(vc, pose, x0, y0, z0, x1, y1, z1, vx, vy, vz, r, g, b, a, vOff, light);
    }

    private static void emitRibbon(VertexConsumer vc, PoseStack.Pose pose,
                                   double x0, double y0, double z0,
                                   double x1, double y1, double z1,
                                   double ox, double oy, double oz,
                                   float r, float g, float b, float a, float vOff, int light) {
        vc.addVertex(pose.pose(), (float) (x0 - ox), (float) (y0 - oy), (float) (z0 - oz)).setColor(r, g, b, a).setUv(0, vOff).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), (float) (x0 + ox), (float) (y0 + oy), (float) (z0 + oz)).setColor(r, g, b, a).setUv(1, vOff).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), (float) (x1 + ox), (float) (y1 + oy), (float) (z1 + oz)).setColor(r, g, b, a).setUv(1, vOff + 2.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose.pose(), (float) (x1 - ox), (float) (y1 - oy), (float) (z1 - oz)).setColor(r, g, b, a).setUv(0, vOff + 2.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
    }

    private static final class BeamRenderTypes extends RenderStateShard {
        private BeamRenderTypes(String name, Runnable setup, Runnable clear) { super(name, setup, clear); }

        static RenderType create(ResourceLocation tex) {
            RenderType.CompositeState state = RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setLightmapState(NO_LIGHTMAP)
                    .setOverlayState(OVERLAY)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false);
            return RenderType.create("basenexus_beam", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, true, state);
        }
    }
}
