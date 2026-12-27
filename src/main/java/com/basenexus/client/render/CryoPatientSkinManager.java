package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.HttpTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * V18 Cryo Patient Skin Compositor (ZERO z-fighting, 100% PubertyMod v1.5 native compatible).
 *
 * <p>P0 Head Fix (V18): Mojang/SkinRestorer/OfflineSkins/Ely.by runtime skins often live inside
 * {@link DynamicTexture} or {@link HttpTexture} rather than {@code ResourceManager}. This compositor:
 * <ol>
 *   <li>Reads pixels via {@code DynamicTexture.getPixels()} (copying — never closing the live buffer!).</li>
 *   <li>Falls back to {@code ResourceManager.getResource(tex)}.</li>
 *   <li>Falls back to {@code HttpTexture}'s cached disk file via safe reflection.</li>
 *   <li>If source pixels are STILL unavailable OR the resulting head lacks opaque pixels,
 *       returns {@code original} untouched — NEVER emits a transparent {@code 0x00000000} head!</li>
 * </ol>
 */
public final class CryoPatientSkinManager {
    private static final class CachedSkin {
        final ResourceLocation sourceTex;
        final ResourceLocation dynamicId;
        final DynamicTexture texture;

        CachedSkin(ResourceLocation sourceTex, ResourceLocation dynamicId, DynamicTexture texture) {
            this.sourceTex = sourceTex;
            this.dynamicId = dynamicId;
            this.texture = texture;
        }
    }

    private static final Map<UUID, CachedSkin> CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> RETRY_AFTER_MS = new ConcurrentHashMap<>();
    private static final long RETRY_BACKOFF_MS = 1500L;

    private static Field httpTextureFileField;
    private static boolean httpFieldLookedUp = false;

    private CryoPatientSkinManager() {}

    public static PlayerSkin getCryoSkin(UUID uuid, PlayerSkin original) {
        if (original == null || original.texture() == null) return original;
        CachedSkin cached = CACHE.get(uuid);
        if (cached != null && cached.sourceTex.equals(original.texture())) {
            return withTexture(original, cached.dynamicId);
        }

        // Throttle retries when async HTTP skin downloads haven't finished yet.
        long now = System.currentTimeMillis();
        Long retryAt = RETRY_AFTER_MS.get(uuid);
        if (retryAt != null && now < retryAt) {
            return original;
        }

        NativeImage built = buildCryoImage(original);
        if (built == null) {
            RETRY_AFTER_MS.put(uuid, now + RETRY_BACKOFF_MS);
            return original;
        }
        RETRY_AFTER_MS.remove(uuid);

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getTextureManager() == null) {
            built.close();
            return original;
        }

        if (cached != null) {
            mc.getTextureManager().release(cached.dynamicId);
        }
        ResourceLocation dynId = ResourceLocation.fromNamespaceAndPath(
                BaseNexusMod.MOD_ID, "dynamic/cryo_patient_" + uuid.toString().replace("-", ""));
        DynamicTexture dyn = new DynamicTexture(built);
        mc.getTextureManager().register(dynId, dyn);
        CACHE.put(uuid, new CachedSkin(original.texture(), dynId, dyn));
        return withTexture(original, dynId);
    }

    public static void clear(UUID uuid) {
        RETRY_AFTER_MS.remove(uuid);
        CachedSkin old = CACHE.remove(uuid);
        if (old != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getTextureManager() != null) {
                mc.execute(() -> mc.getTextureManager().release(old.dynamicId));
            }
        }
    }

    public static void clearAll() {
        RETRY_AFTER_MS.clear();
        Minecraft mc = Minecraft.getInstance();
        for (CachedSkin old : CACHE.values()) {
            if (mc != null && mc.getTextureManager() != null) {
                mc.execute(() -> mc.getTextureManager().release(old.dynamicId));
            }
        }
        CACHE.clear();
    }

    private static PlayerSkin withTexture(PlayerSkin orig, ResourceLocation tex) {
        return new PlayerSkin(tex, orig.textureUrl(), orig.capeTexture(), orig.elytraTexture(), orig.model(), orig.secure());
    }

    private static NativeImage buildCryoImage(PlayerSkin original) {
        boolean isSlim = original.model() == PlayerSkin.Model.SLIM;
        NativeImage src = readSourceSkin(original.texture());
        // P0 HEAD FIX: NEVER generate a cryo skin without verified source pixels (avoids blank transparent head!).
        if (src == null) {
            return null;
        }

        NativeImage out = new NativeImage(64, 64, true);

        // ABGR packed colors for NativeImage.setPixelRGBA(x, y, abgr)!
        int skinR = isSlim ? 242 : 224;
        int skinG = isSlim ? 210 : 182;
        int skinB = isSlim ? 194 : 152;
        int skinBase = rgba(skinR, skinG, skinB, 255);
        int skinHi   = rgba(Math.min(255, skinR + 12), Math.min(255, skinG + 10), Math.min(255, skinB + 10), 255);
        int skinMid  = rgba(Math.max(0, skinR - 18), Math.max(0, skinG - 20), Math.max(0, skinB - 18), 255);
        int skinShd  = rgba(Math.max(0, skinR - 38), Math.max(0, skinG - 42), Math.max(0, skinB - 38), 255);

        // 1. Head & Hat (guaranteed non-null source pixels!)
        if (!isSlim && looksLikeHelmetedGuard(src)) {
            // Bare face + short dark hair during cryo wakeup (original helmet returns at locker!)
            int hairD = rgba(36, 34, 40, 255);
            int hairM = rgba(52, 48, 58, 255);
            int hairH = rgba(70, 66, 78, 255);
            fill(out, 0, 0, 32, 16, hairD);
            for (int x = 8; x < 16; x++) out.setPixelRGBA(x, 7, hairM);
            fill(out, 8, 8, 16, 16, skinBase);
            fill(out, 8, 8, 16, 10, hairD);
            out.setPixelRGBA(9, 10, hairD);
            out.setPixelRGBA(14, 10, hairD);
            out.setPixelRGBA(10, 9, hairH);
            out.setPixelRGBA(13, 9, hairH);
            for (int y = 11; y < 16; y++) {
                out.setPixelRGBA(8, y, skinMid);
                out.setPixelRGBA(15, y, skinMid);
            }
            out.setPixelRGBA(9, 11, rgba(38, 34, 38, 255));
            out.setPixelRGBA(10, 11, rgba(38, 34, 38, 255));
            out.setPixelRGBA(13, 11, rgba(38, 34, 38, 255));
            out.setPixelRGBA(14, 11, rgba(38, 34, 38, 255));
            out.setPixelRGBA(9, 12, rgba(242, 246, 250, 255));
            out.setPixelRGBA(10, 12, rgba(58, 84, 120, 255));
            out.setPixelRGBA(13, 12, rgba(58, 84, 120, 255));
            out.setPixelRGBA(14, 12, rgba(242, 246, 250, 255));
            out.setPixelRGBA(11, 14, skinShd);
            out.setPixelRGBA(12, 14, skinShd);
        } else {
            copyRect(src, out, 0, 0, 64, 16);
        }

        // Extra P0 safety gate: ensure the front face [8..16, 8..16] is genuinely opaque before continuing.
        if (!headHasVisiblePixels(out)) {
            src.close();
            out.close();
            return null;
        }

        int aw = isSlim ? 3 : 4;

        // 2. Base skin body/arms/legs with crisp pixel shading
        fill(out, 16, 20, 40, 32, skinBase);
        fill(out, 20, 16, 36, 20, skinBase);
        for (int y = 20; y < 32; y++) {
            out.setPixelRGBA(20, y, skinMid);
            out.setPixelRGBA(27, y, skinMid);
            out.setPixelRGBA(32, y, skinMid);
            out.setPixelRGBA(39, y, skinMid);
            out.setPixelRGBA(16, y, skinShd);
            out.setPixelRGBA(19, y, skinMid);
            out.setPixelRGBA(28, y, skinMid);
            out.setPixelRGBA(31, y, skinShd);
        }
        out.setPixelRGBA(21, 20, skinMid);
        out.setPixelRGBA(26, 20, skinMid);
        out.setPixelRGBA(22, 21, skinHi);
        out.setPixelRGBA(25, 21, skinHi);
        out.setPixelRGBA(23, 27, skinMid);
        out.setPixelRGBA(24, 27, skinMid);

        fill(out, 40, 20, 40 + 8 + aw * 2, 32, skinBase);
        fill(out, 44, 16, 44 + aw * 2, 20, skinBase);
        fill(out, 32, 52, 32 + 8 + aw * 2, 64, skinBase);
        fill(out, 36, 48, 36 + aw * 2, 52, skinBase);
        for (int y = 20; y < 32; y++) {
            out.setPixelRGBA(44, y, skinHi);
            out.setPixelRGBA(44 + aw - 1, y, skinMid);
            out.setPixelRGBA(36, y + 32, skinHi);
            out.setPixelRGBA(36 + aw - 1, y + 32, skinMid);
        }

        fill(out, 0, 20, 16, 32, skinBase);
        fill(out, 4, 16, 12, 20, skinBase);
        fill(out, 16, 52, 32, 64, skinBase);
        fill(out, 20, 48, 28, 52, skinBase);
        for (int y = 20; y < 32; y++) {
            out.setPixelRGBA(4, y, skinMid);
            out.setPixelRGBA(7, y, skinShd);
            out.setPixelRGBA(20, y + 32, skinShd);
            out.setPixelRGBA(23, y + 32, skinMid);
        }
        out.setPixelRGBA(5, 26, skinHi);
        out.setPixelRGBA(6, 26, skinHi);
        out.setPixelRGBA(21, 58, skinHi);
        out.setPixelRGBA(22, 58, skinHi);

        // 3. Tasteful shaded underwear (crimson athletic set vs guard black compression briefs)
        if (isSlim) {
            int cDark = rgba(96, 16, 26, 255);
            int cMain = rgba(154, 26, 42, 255);
            int cHi   = rgba(196, 52, 66, 255);
            int cTrim = rgba(68, 12, 20, 255);
            fill(out, 20, 22, 28, 25, cMain);
            fill(out, 20, 22, 28, 23, cTrim);
            out.setPixelRGBA(21, 23, cHi);
            out.setPixelRGBA(22, 23, cHi);
            out.setPixelRGBA(25, 23, cHi);
            out.setPixelRGBA(26, 23, cHi);
            fill(out, 20, 25, 28, 26, cDark);
            out.setPixelRGBA(21, 20, cDark);
            out.setPixelRGBA(21, 21, cMain);
            out.setPixelRGBA(26, 20, cDark);
            out.setPixelRGBA(26, 21, cMain);
            fill(out, 16, 23, 20, 25, cMain);
            fill(out, 28, 23, 32, 25, cMain);
            fill(out, 32, 22, 40, 25, cMain);
            fill(out, 32, 25, 40, 26, cDark);
            out.setPixelRGBA(33, 20, cDark);
            out.setPixelRGBA(33, 21, cMain);
            out.setPixelRGBA(38, 20, cDark);
            out.setPixelRGBA(38, 21, cMain);
            fill(out, 16, 29, 40, 32, cMain);
            fill(out, 16, 29, 40, 30, cTrim);
            out.setPixelRGBA(22, 30, cHi);
            out.setPixelRGBA(25, 30, cHi);
            fill(out, 0, 20, 16, 21, cMain);
            fill(out, 16, 52, 32, 53, cMain);
        } else {
            int bDark = rgba(22, 24, 30, 255);
            int bMain = rgba(36, 42, 50, 255);
            int bBand = rgba(76, 90, 108, 255);
            fill(out, 16, 29, 40, 32, bMain);
            fill(out, 16, 29, 40, 30, bBand);
            fill(out, 0, 20, 16, 22, bMain);
            fill(out, 16, 52, 32, 54, bMain);
            out.setPixelRGBA(4, 22, bDark);
            out.setPixelRGBA(23, 54, bDark);
        }

        // Cyan biometric ankle cryo-band
        fill(out, 0, 29, 16, 30, rgba(46, 230, 255, 230));

        // 4. Outer Layer: Open, flowing, sheer icy-cyan clinical cryo-robe
        int gSheer = rgba(118, 206, 228, 108);
        int gFold  = rgba(82, 168, 198, 134);
        int gLapel = rgba(168, 232, 246, 164);
        int gBadge = rgba(46, 230, 255, 235);

        for (int y = 36; y < 48; y++) {
            out.setPixelRGBA(20, y, (y % 3 == 0) ? gFold : gSheer);
            out.setPixelRGBA(21, y, (y < 45) ? gLapel : gSheer);
            out.setPixelRGBA(26, y, (y < 45) ? gLapel : gSheer);
            out.setPixelRGBA(27, y, (y % 3 == 1) ? gFold : gSheer);
        }
        out.setPixelRGBA(26, 39, gBadge);
        out.setPixelRGBA(27, 39, gBadge);

        fill(out, 16, 36, 20, 48, gSheer);
        fill(out, 28, 36, 32, 48, gSheer);
        fill(out, 32, 36, 40, 48, gSheer);
        for (int y = 36; y < 48; y++) {
            out.setPixelRGBA(35, y, gFold);
            out.setPixelRGBA(36, y, gFold);
        }
        // 3/4 sheer sleeves
        fill(out, 40, 36, 40 + 8 + aw * 2, 44, gSheer);
        fill(out, 48, 52, 48 + 8 + aw * 2, 60, gSheer);
        for (int x = 44; x < 44 + aw; x++) out.setPixelRGBA(x, 43, gLapel);
        for (int x = 52; x < 52 + aw; x++) out.setPixelRGBA(x, 59, gLapel);
        // Open gown hem panels on outer sides of thighs
        for (int y = 36; y < 43; y++) {
            out.setPixelRGBA(4, y, gLapel);
            out.setPixelRGBA(5, y, gSheer);
            out.setPixelRGBA(0, y, gSheer);
            out.setPixelRGBA(1, y, gFold);
        }
        for (int y = 52; y < 59; y++) {
            out.setPixelRGBA(2, y, gSheer);
            out.setPixelRGBA(3, y, gLapel);
            out.setPixelRGBA(6, y, gSheer);
            out.setPixelRGBA(7, y, gLapel);
        }

        // 5. Preserve shoulder hair strands on slim female skins (strictly upper corners only!)
        if (isSlim) {
            int[][] hairCoords = {
                    {20,20},{20,21},{20,22},{20,23},{20,24},{21,20},{21,21},{21,22},
                    {26,20},{26,21},{26,22},{27,20},{27,21},{27,22},{27,23},{27,24}
            };
            for (int[] c : hairCoords) {
                int abgr = src.getPixelRGBA(c[0], c[1]);
                if (((abgr >>> 24) & 0xFF) > 128) {
                    out.setPixelRGBA(c[0], c[1] + 16, abgr);
                }
            }
        }

        src.close();
        return out;
    }

    private static boolean headHasVisiblePixels(NativeImage img) {
        int opaque = 0;
        for (int x = 8; x < 16; x++) {
            for (int y = 8; y < 16; y++) {
                if (((img.getPixelRGBA(x, y) >>> 24) & 0xFF) >= 200) {
                    opaque++;
                }
            }
        }
        return opaque >= 32;
    }

    private static boolean looksLikeHelmetedGuard(NativeImage img) {
        // Detects dark helmet + bright green/lime visor on face region (s2022786 guard skin!)
        int dark = 0;
        int lime = 0;
        for (int x = 8; x < 16; x++) {
            for (int y = 8; y < 16; y++) {
                int abgr = img.getPixelRGBA(x, y);
                int r = abgr & 0xFF;
                int g = (abgr >>> 8) & 0xFF;
                int b = (abgr >>> 16) & 0xFF;
                if (r < 45 && g < 45 && b < 45) dark++;
                if (g > 140 && r > 110 && b < 110) lime++;
            }
        }
        return dark >= 24 && lime >= 4;
    }

    private static NativeImage readSourceSkin(ResourceLocation tex) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return null;

        // 1. DynamicTexture (Mojang/SkinRestorer/OfflineSkins/Ely.by runtime skins!)
        try {
            if (mc.getTextureManager() != null) {
                AbstractTexture abs = mc.getTextureManager().getTexture(tex);
                if (abs instanceof DynamicTexture dynTex) {
                    NativeImage pixels = dynTex.getPixels();
                    NativeImage copy = clone64x64(pixels);
                    if (copy != null) return copy;
                }
                // 2. HttpTexture cached skin file fallback (vanilla CDN / CustomSkinLoader)
                if (abs instanceof HttpTexture httpTex) {
                    NativeImage fromHttp = readHttpTextureFile(httpTex);
                    if (fromHttp != null) return fromHttp;
                }
            }
        } catch (Throwable ignored) {}

        // 3. Built-in / ResourcePack textures via ResourceManager
        try {
            if (mc.getResourceManager() != null) {
                Optional<Resource> res = mc.getResourceManager().getResource(tex);
                if (res.isPresent()) {
                    try (InputStream is = res.get().open()) {
                        NativeImage im = NativeImage.read(is);
                        if (im.getWidth() == 64 && im.getHeight() == 64) {
                            return im;
                        }
                        NativeImage converted = clone64x64(im);
                        im.close();
                        if (converted != null) return converted;
                    }
                }
            }
        } catch (Throwable ignored) {}

        return null;
    }

    private static NativeImage clone64x64(NativeImage src) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        if (w != 64 || (h != 64 && h != 32)) return null;
        NativeImage dst = new NativeImage(64, 64, true);
        for (int x = 0; x < 64; x++) {
            for (int y = 0; y < h; y++) {
                dst.setPixelRGBA(x, y, src.getPixelRGBA(x, y));
            }
        }
        return dst;
    }

    private static NativeImage readHttpTextureFile(HttpTexture httpTex) {
        try {
            if (!httpFieldLookedUp) {
                httpFieldLookedUp = true;
                for (Field f : HttpTexture.class.getDeclaredFields()) {
                    if (f.getType() == File.class) {
                        f.setAccessible(true);
                        httpTextureFileField = f;
                        break;
                    }
                }
            }
            if (httpTextureFileField != null) {
                Object val = httpTextureFileField.get(httpTex);
                if (val instanceof File file && file.isFile() && file.length() > 0L) {
                    try (FileInputStream fis = new FileInputStream(file)) {
                        NativeImage im = NativeImage.read(fis);
                        if (im.getWidth() == 64 && im.getHeight() == 64) return im;
                        NativeImage conv = clone64x64(im);
                        im.close();
                        return conv;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void copyRect(NativeImage src, NativeImage dst, int x0, int y0, int x1, int y1) {
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                dst.setPixelRGBA(x, y, src.getPixelRGBA(x, y));
            }
        }
    }

    private static void fill(NativeImage img, int x0, int y0, int x1, int y1, int abgr) {
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                if (x >= 0 && x < 64 && y >= 0 && y < 64) {
                    img.setPixelRGBA(x, y, abgr);
                }
            }
        }
    }

    private static int rgba(int r, int g, int b, int a) {
        return ((a & 0xFF) << 24) | ((b & 0xFF) << 16) | ((g & 0xFF) << 8) | (r & 0xFF);
    }
}
