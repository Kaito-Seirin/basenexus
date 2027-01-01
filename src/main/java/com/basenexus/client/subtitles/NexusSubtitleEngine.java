package com.basenexus.client.subtitles;

import com.basenexus.BaseNexusMod;
import com.basenexus.config.BaseNexusConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Cinema subtitle & strict 2-channel anti-overlap speech queue for BaseNexus.
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Reading-speed pacing: {@code displayMs = max(audioDurationMs, ceil(charCount / 14.5 * 1000))},
 *       followed by a mandatory {@code 2000ms} post-line breathing gap before the next line dequeues.</li>
 *   <li>Two strict channels: Channel 1 ({@link Channel#PRIORITY}: FACILITY / PROTOMIND) and
 *       Channel 2 ({@link Channel#NPC}: GUARD / SCIENTIST / ambient NPCs).</li>
 *   <li>Never interrupts an unfinished line: a FACILITY announcement arriving mid-NPC line waits
 *       until that active NPC line finishes BOTH its audio duration AND subtitle reading window + 2s gap,
 *       then pauses all remaining queued NPC chatter until all pending FACILITY/PROTOMIND lines complete.</li>
 *   <li>V16.1: supports {@link #enqueueExternal(Speaker, Component, int)} for universal {@code .wav} PA
 *       announcements and {@link #enqueueWithCallsign(String, String, String)} for seamless
 *       {@code name_<callsign>} (~650ms) + main cue chaining with {@code %s} substitution.</li>
 * </ul>
 */
public final class NexusSubtitleEngine {
    public static final ResourceLocation SUBS_RESOURCE =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_subs.json");
    public static final double DEFAULT_CHARS_PER_SECOND = 14.5D;
    public static final long DEFAULT_POST_LINE_GAP_MS = 2000L;
    public static final long DEFAULT_CALLSIGN_PREFIX_MS = 650L;
    private static final int MAX_PRIORITY_QUEUE = 14;
    private static final int MAX_NPC_QUEUE = 8;

    public enum Channel {
        PRIORITY, // Channel 1: FACILITY / PROTOMIND
        NPC       // Channel 2: GUARD / SCIENTIST / NPC chatter
    }

    public enum Speaker {
        FACILITY("subtitle.basenexus.speaker.facility", "[FACILITY]", 0xFF2EE6FF, Channel.PRIORITY, false),
        PROTOMIND("subtitle.basenexus.speaker.protomind", "[PROTOMIND]", 0xFFFF3B4E, Channel.PRIORITY, true),
        CORRUPTED_AI("subtitle.basenexus.speaker.corrupted_ai", "[CORRUPTED AI // HIVE]", 0xFFFF1E42, Channel.PRIORITY, true),
        GUARD("subtitle.basenexus.speaker.guard", "[SECURITY]", 0xFFA6FF4D, Channel.NPC, false),
        SCIENTIST("subtitle.basenexus.speaker.scientist", "[SCIENTIST]", 0xFFFFB020, Channel.NPC, false);

        public final String langKey;
        public final String fallbackEn;
        public final int argbColor;
        public final Channel channel;
        public final boolean defaultGlitch;

        Speaker(String langKey, String fallbackEn, int argbColor, Channel channel, boolean defaultGlitch) {
            this.langKey = langKey;
            this.fallbackEn = fallbackEn;
            this.argbColor = argbColor;
            this.channel = channel;
            this.defaultGlitch = defaultGlitch;
        }

        public String localizedTag(boolean russian) {
            if (Language.getInstance().has(langKey)) {
                return Language.getInstance().getOrDefault(langKey);
            }
            return fallbackEn;
        }

        public static Speaker fromString(@Nullable String raw) {
            if (raw == null || raw.isBlank()) return FACILITY;
            return switch (raw.trim().toUpperCase(Locale.ROOT)) {
                case "CORRUPTED_AI", "HIVE", "HIVE_AI",
                     "\u0418\u0421\u041a\u0410\u0416\u0401\u041d\u041d\u042b\u0419 \u0418\u0418",
                     "\u0418\u0421\u041a\u0410\u0416\u0415\u041d\u041d\u042b\u0419 \u0418\u0418" -> CORRUPTED_AI;
                case "PROTOMIND", "CORRUPTED", "CORRUPTED_PROTOMIND", "INFECTED" -> PROTOMIND;
                case "GUARD", "SECURITY", "ESCORT", "VANGUARD", "\u041e\u0425\u0420\u0410\u041d\u0410" -> GUARD;
                case "SCIENTIST", "RESEARCH", "RESEARCHER",
                     "\u0423\u0427\u0401\u041d\u042b\u0419", "\u0423\u0427\u0415\u041d\u042b\u0419" -> SCIENTIST;
                default -> FACILITY;
            };
        }
    }

    public record SubtitleSegment(
            Speaker speaker,
            long offsetMs,
            long durationMs,
            boolean glitch,
            String textEn,
            String textRu
    ) {
        public String localizedText(boolean russian) {
            if (russian && !textRu.isEmpty()) return textRu;
            if (!textEn.isEmpty()) return textEn;
            return textRu;
        }
    }

    public record SubtitleCue(
            String id,
            Channel channel,
            @Nullable ResourceLocation soundId,
            @Nullable ResourceLocation prefixSoundId,
            long prefixDurationMs,
            long audioDurationMs,
            List<SubtitleSegment> segments
    ) {
        public SubtitleCue(String id, Channel channel, @Nullable ResourceLocation soundId,
                           long audioDurationMs, List<SubtitleSegment> segments) {
            this(id, channel, soundId, null, 0L, audioDurationMs, segments);
        }

        public int charCount(boolean russian) {
            int total = 0;
            for (SubtitleSegment seg : segments) {
                total += seg.localizedText(russian).length();
            }
            return total;
        }

        public long computeVisibleDurationMs(boolean russian, double charsPerSecond) {
            double cps = charsPerSecond > 0.1D ? charsPerSecond : DEFAULT_CHARS_PER_SECOND;
            long readingTotalMs = (long) Math.ceil((charCount(russian) / cps) * 1000.0D);
            long minEnd = Math.max(prefixDurationMs + audioDurationMs, readingTotalMs);
            if (!segments.isEmpty()) {
                SubtitleSegment last = segments.get(segments.size() - 1);
                long lastReadingMs = (long) Math.ceil((last.localizedText(russian).length() / cps) * 1000.0D);
                minEnd = Math.max(minEnd, prefixDurationMs + last.offsetMs() + Math.max(last.durationMs(), lastReadingMs));
            }
            return Math.max(1200L, minEnd);
        }
    }

    public record ActiveDisplay(
            String cueId,
            Speaker speaker,
            String tag,
            String text,
            int colorArgb,
            boolean glitch,
            long segElapsedMs,
            long cueElapsedMs,
            long cueVisibleMs,
            float alpha
    ) {}

    private static final Map<String, SubtitleCue> CATALOG = new HashMap<>();
    private static final Map<String, Long> CALLSIGN_DURATIONS_MS = new HashMap<>();
    private static final Deque<SubtitleCue> PRIORITY_QUEUE = new ArrayDeque<>();
    private static final Deque<SubtitleCue> NPC_QUEUE = new ArrayDeque<>();

    private static double charsPerSecond = DEFAULT_CHARS_PER_SECOND;
    private static long postLineGapMs = DEFAULT_POST_LINE_GAP_MS;
    private static boolean catalogLoaded = false;

    @Nullable
    private static SubtitleCue activeCue = null;
    private static boolean activeUseRussian = false;
    private static long activeVisibleMs = 0L;
    private static long activeElapsedMs = 0L;
    private static long lastFrameNanos = 0L;
    private static boolean inGap = false;
    private static long gapRemainingMs = 0L;
    private static boolean mainAudioStarted = false;

    @Nullable
    private static SimpleSoundInstance activeSoundInstance = null;

    private NexusSubtitleEngine() {}

    public static synchronized void reload() {
        CATALOG.clear();
        CALLSIGN_DURATIONS_MS.clear();
        catalogLoaded = true;
        charsPerSecond = DEFAULT_CHARS_PER_SECOND;
        postLineGapMs = DEFAULT_POST_LINE_GAP_MS;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) {
            catalogLoaded = false;
            return;
        }
        Optional<Resource> opt = mc.getResourceManager().getResource(SUBS_RESOURCE);
        if (opt.isEmpty()) {
            BaseNexusMod.LOGGER.warn("[BaseNexus] Missing subtitle catalog: {}", SUBS_RESOURCE);
            return;
        }

        try (InputStream is = opt.get().open();
             InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (root.has("readingCharsPerSecond")) {
                charsPerSecond = Math.max(4.0D, root.get("readingCharsPerSecond").getAsDouble());
            }
            if (root.has("postLineGapMs")) {
                postLineGapMs = Math.max(0L, root.get("postLineGapMs").getAsLong());
            }
            if (root.has("callsignDurationsMs") && root.get("callsignDurationsMs").isJsonObject()) {
                JsonObject durs = root.getAsJsonObject("callsignDurationsMs");
                for (Map.Entry<String, JsonElement> e : durs.entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        CALLSIGN_DURATIONS_MS.put(
                                e.getKey().trim().toLowerCase(Locale.ROOT),
                                Math.max(200L, e.getValue().getAsLong())
                        );
                    }
                }
            }
            if (root.has("cues") && root.get("cues").isJsonObject()) {
                JsonObject cuesObj = root.getAsJsonObject("cues");
                for (Map.Entry<String, JsonElement> entry : cuesObj.entrySet()) {
                    if (!entry.getValue().isJsonObject()) continue;
                    SubtitleCue cue = parseCue(entry.getKey(), entry.getValue().getAsJsonObject());
                    if (cue != null) {
                        CATALOG.put(cue.id(), cue);
                    }
                }
            }
            BaseNexusMod.LOGGER.info("[BaseNexus] Loaded {} subtitle cues (cps={}, gap={}ms).",
                    CATALOG.size(), charsPerSecond, postLineGapMs);
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.error("[BaseNexus] Failed parsing {}", SUBS_RESOURCE, t);
        }
    }

    @Nullable
    private static SubtitleCue parseCue(String id, JsonObject obj) {
        String soundRaw = obj.has("sound") ? obj.get("sound").getAsString().trim() : "";
        ResourceLocation soundId = soundRaw.isEmpty() ? null : ResourceLocation.tryParse(soundRaw);
        long audioDurationMs = obj.has("audioDurationMs") ? Math.max(0L, obj.get("audioDurationMs").getAsLong()) : 0L;

        List<SubtitleSegment> segments = new ArrayList<>();
        if (obj.has("segments") && obj.get("segments").isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray("segments");
            long rollingOffset = 0L;
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject so = el.getAsJsonObject();
                Speaker sp = Speaker.fromString(so.has("speaker") ? so.get("speaker").getAsString() : "FACILITY");
                long off = so.has("offsetMs") ? Math.max(0L, so.get("offsetMs").getAsLong()) : rollingOffset;
                long dur = so.has("durationMs") ? Math.max(0L, so.get("durationMs").getAsLong()) : 0L;
                boolean glitch = so.has("glitch") ? so.get("glitch").getAsBoolean() : sp.defaultGlitch;
                String en = so.has("en") ? so.get("en").getAsString() : "";
                String ru = so.has("ru") ? so.get("ru").getAsString() : en;
                if (!en.isEmpty() || !ru.isEmpty()) {
                    segments.add(new SubtitleSegment(sp, off, dur, glitch, en, ru));
                    rollingOffset = Math.max(rollingOffset, off + dur);
                }
            }
        } else {
            Speaker sp = Speaker.fromString(obj.has("speaker") ? obj.get("speaker").getAsString() : "FACILITY");
            String en = obj.has("en") ? obj.get("en").getAsString() : "";
            String ru = obj.has("ru") ? obj.get("ru").getAsString() : en;
            boolean glitch = obj.has("glitch") ? obj.get("glitch").getAsBoolean() : sp.defaultGlitch;
            if (!en.isEmpty() || !ru.isEmpty()) {
                segments.add(new SubtitleSegment(sp, 0L, audioDurationMs, glitch, en, ru));
            }
        }
        if (segments.isEmpty()) return null;

        Channel channel = segments.get(0).speaker().channel;
        if (obj.has("channel")) {
            String ch = obj.get("channel").getAsString().trim().toUpperCase(Locale.ROOT);
            channel = "NPC".equals(ch) ? Channel.NPC : Channel.PRIORITY;
        }
        for (SubtitleSegment seg : segments) {
            if (seg.speaker().channel == Channel.PRIORITY) {
                channel = Channel.PRIORITY;
                break;
            }
        }
        return new SubtitleCue(id, channel, soundId, null, 0L, audioDurationMs, Collections.unmodifiableList(segments));
    }

    private static void ensureLoaded() {
        if (!catalogLoaded) {
            reload();
        }
    }

    @Nullable
    private static SubtitleCue lookupCue(String cueId) {
        String trimmed = cueId.trim();
        SubtitleCue cue = CATALOG.get(trimmed);
        if (cue == null) {
            int colon = trimmed.indexOf(':');
            if (colon >= 0 && colon + 1 < trimmed.length()) {
                cue = CATALOG.get(trimmed.substring(colon + 1));
            }
        }
        return cue;
    }

    /**
     * Enqueues a catalog cue by ID (e.g. {@code "prologue_cryo_wake"}, {@code "prologue_decon_glitch"}).
     * Never interrupts the currently playing line or its 2.0s breathing gap.
     */
    public static synchronized boolean enqueue(String cueId) {
        return enqueue(cueId, false);
    }

    public static synchronized boolean enqueue(String cueId, boolean allowDuplicate) {
        if (cueId == null || cueId.isBlank()) return false;
        ensureLoaded();
        SubtitleCue cue = lookupCue(cueId);
        if (cue == null) {
            BaseNexusMod.LOGGER.debug("[BaseNexus] Unknown subtitle cue id: {}", cueId);
            return false;
        }
        return enqueueCueInternal(cue, allowDuplicate);
    }

    /**
     * Enqueues a catalog cue preceded seamlessly by a callsign voice clip ({@code name_<callsignKey>},
     * ~650ms by default) and formats {@code %s} placeholders in RU/EN text with {@code displayName}.
     */
    public static synchronized boolean enqueueWithCallsign(String cueId, @Nullable String callsignKey, @Nullable String displayName) {
        if (cueId == null || cueId.isBlank()) return false;
        ensureLoaded();
        SubtitleCue base = lookupCue(cueId);
        if (base == null) {
            BaseNexusMod.LOGGER.debug("[BaseNexus] Unknown callsign subtitle cue id: {}", cueId);
            return false;
        }

        String normKey = callsignKey == null ? "" : callsignKey.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        if (normKey.startsWith("name_")) {
            normKey = normKey.substring(5);
        }

        String defaultCallsign = Language.getInstance().has("subtitle.basenexus.default_callsign")
                ? Language.getInstance().getOrDefault("subtitle.basenexus.default_callsign")
                : "Specialist";
        String safeNameEn = (displayName != null && !displayName.isBlank()) ? displayName.trim() : "Specialist";
        String safeNameRu = (displayName != null && !displayName.isBlank()) ? displayName.trim() : defaultCallsign;

        ResourceLocation prefixSound = null;
        long prefixMs = 0L;
        Minecraft mc = Minecraft.getInstance();
        if (!normKey.isEmpty() && mc != null && mc.getSoundManager() != null) {
            ResourceLocation candidate = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "name_" + normKey);
            if (mc.getSoundManager().getSoundEvent(candidate) != null) {
                prefixSound = candidate;
                prefixMs = CALLSIGN_DURATIONS_MS.getOrDefault("name_" + normKey,
                        CALLSIGN_DURATIONS_MS.getOrDefault(normKey, DEFAULT_CALLSIGN_PREFIX_MS));
            }
        }

        List<SubtitleSegment> formattedSegs = new ArrayList<>(base.segments().size() + 1);
        boolean anyPlaceholder = false;
        for (SubtitleSegment seg : base.segments()) {
            if (seg.textEn().contains("%s") || seg.textRu().contains("%s")) {
                anyPlaceholder = true;
                break;
            }
        }
        if (anyPlaceholder) {
            for (SubtitleSegment seg : base.segments()) {
                String en = seg.textEn().replace("%s", safeNameEn);
                String ru = seg.textRu().replace("%s", safeNameRu);
                formattedSegs.add(new SubtitleSegment(seg.speaker(), seg.offsetMs(), seg.durationMs(), seg.glitch(), en, ru));
            }
        } else if (prefixSound != null && prefixMs > 0L) {
            Speaker leadSpeaker = base.segments().get(0).speaker();
            // Insert a timed callsign segment during [-prefixMs..0] relative to segClockMs (i.e. [0..prefixMs] real cue time).
            formattedSegs.add(new SubtitleSegment(leadSpeaker, 0L, prefixMs, false, safeNameEn + ".", safeNameRu + "."));
            for (SubtitleSegment seg : base.segments()) {
                formattedSegs.add(new SubtitleSegment(seg.speaker(), seg.offsetMs() + prefixMs, seg.durationMs(), seg.glitch(), seg.textEn(), seg.textRu()));
            }
        } else {
            for (int i = 0; i < base.segments().size(); i++) {
                SubtitleSegment seg = base.segments().get(i);
                if (i == 0 && displayName != null && !displayName.isBlank()) {
                    formattedSegs.add(new SubtitleSegment(seg.speaker(), seg.offsetMs(), seg.durationMs(), seg.glitch(),
                            safeNameEn + " — " + seg.textEn(), safeNameRu + " — " + seg.textRu()));
                } else {
                    formattedSegs.add(seg);
                }
            }
        }

        boolean leadingCallsignSeg = !anyPlaceholder && prefixSound != null && prefixMs > 0L;
        List<SubtitleSegment> finalSegs = formattedSegs;
        if (leadingCallsignSeg) {
            List<SubtitleSegment> relativeSegs = new ArrayList<>(formattedSegs.size());
            relativeSegs.add(new SubtitleSegment(formattedSegs.get(0).speaker(), -prefixMs, prefixMs, false,
                    formattedSegs.get(0).textEn(), formattedSegs.get(0).textRu()));
            for (int i = 1; i < formattedSegs.size(); i++) {
                SubtitleSegment s = formattedSegs.get(i);
                relativeSegs.add(new SubtitleSegment(s.speaker(), s.offsetMs() - prefixMs, s.durationMs(), s.glitch(), s.textEn(), s.textRu()));
            }
            finalSegs = relativeSegs;
        }
        SubtitleCue cue = new SubtitleCue(
                base.id() + (normKey.isEmpty() ? "" : "@" + normKey),
                base.channel(),
                base.soundId(),
                prefixSound,
                prefixMs,
                base.audioDurationMs(),
                Collections.unmodifiableList(finalSegs)
        );
        return enqueueCueInternal(cue, false);
    }

    /**
     * Enqueues a subtitle for audio played externally (e.g. {@code ClientSelfDestructVoice} {@code .wav} PA clips).
     * Never plays duplicate audio; strictly obeys the 2-channel anti-overlap queue + 2.0s breathing gap.
     */
    public static synchronized boolean enqueueExternal(Speaker speaker, Component text, int audioMs) {
        if (text == null) return false;
        String resolved = text.getString();
        if (resolved == null || resolved.isBlank()) return false;
        Speaker sp = speaker != null ? speaker : Speaker.FACILITY;
        long safeMs = Math.max(800L, audioMs);
        String id = "ext_" + Integer.toHexString(resolved.hashCode()) + "_" + System.nanoTime();
        SubtitleSegment seg = new SubtitleSegment(sp, 0L, safeMs, sp.defaultGlitch, resolved, resolved);
        SubtitleCue cue = new SubtitleCue(id, sp.channel, null, null, 0L, safeMs, List.of(seg));
        return enqueueCueInternal(cue, true);
    }

    /**
     * Enqueues an ad-hoc line directly through the strict 2-channel anti-overlap queue.
     */
    public static synchronized boolean enqueueCustom(
            Speaker speaker,
            String textEn,
            String textRu,
            @Nullable ResourceLocation soundId,
            long audioDurationMs
    ) {
        String id = "custom_" + UUID.randomUUID();
        String safeEn = textEn != null ? textEn : "";
        String safeRu = textRu != null ? textRu : safeEn;
        if (safeEn.isEmpty() && safeRu.isEmpty()) return false;
        SubtitleSegment seg = new SubtitleSegment(speaker, 0L, Math.max(0L, audioDurationMs), speaker.defaultGlitch, safeEn, safeRu);
        SubtitleCue cue = new SubtitleCue(id, speaker.channel, soundId, null, 0L, Math.max(0L, audioDurationMs), List.of(seg));
        return enqueueCueInternal(cue, true);
    }

    private static boolean enqueueCueInternal(SubtitleCue cue, boolean allowDuplicate) {
        if (!allowDuplicate && isQueuedOrActive(cue.id())) {
            return false;
        }
        if (cue.channel() == Channel.PRIORITY) {
            while (PRIORITY_QUEUE.size() >= MAX_PRIORITY_QUEUE) {
                PRIORITY_QUEUE.pollFirst();
            }
            PRIORITY_QUEUE.offerLast(cue);
        } else {
            while (NPC_QUEUE.size() >= MAX_NPC_QUEUE) {
                NPC_QUEUE.pollFirst();
            }
            NPC_QUEUE.offerLast(cue);
        }
        return true;
    }

    private static boolean isQueuedOrActive(String cueId) {
        if (activeCue != null && cueId.equals(activeCue.id())) return true;
        for (SubtitleCue q : PRIORITY_QUEUE) {
            if (cueId.equals(q.id())) return true;
        }
        for (SubtitleCue q : NPC_QUEUE) {
            if (cueId.equals(q.id())) return true;
        }
        return false;
    }

    public static synchronized boolean hasCue(String cueId) {
        ensureLoaded();
        return lookupCue(cueId) != null;
    }

    public static synchronized boolean isBusy() {
        return activeCue != null || inGap || !PRIORITY_QUEUE.isEmpty() || !NPC_QUEUE.isEmpty();
    }

    /**
     * Returns {@code true} while a subtitle line is actively displayed OR during its mandatory
     * post-line breathing gap. Used by {@code ClientSelfDestructVoice} to prevent audio overlap.
     */
    public static synchronized boolean isDisplayingOrInGap() {
        return activeCue != null || inGap;
    }

    /**
     * Clears queues & stops active audio (intended for world disconnect / logout only).
     */
    public static synchronized void clearAll() {
        PRIORITY_QUEUE.clear();
        NPC_QUEUE.clear();
        activeCue = null;
        activeVisibleMs = 0L;
        activeElapsedMs = 0L;
        inGap = false;
        gapRemainingMs = 0L;
        lastFrameNanos = 0L;
        mainAudioStarted = false;
        stopActiveSound();
    }

    /**
     * Advances the queue clock and returns the currently displayed subtitle state (or {@code null}
     * while idle or during the mandatory 2.0s post-line breathing gap).
     */
    @Nullable
    public static synchronized ActiveDisplay updateAndSnapshot() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            if (activeCue != null || !PRIORITY_QUEUE.isEmpty() || !NPC_QUEUE.isEmpty() || inGap) {
                clearAll();
            }
            return null;
        }

        long now = System.nanoTime();
        long deltaMs = 0L;
        if (lastFrameNanos != 0L && !mc.isPaused()) {
            deltaMs = Math.min(250L, Math.max(0L, (now - lastFrameNanos) / 1_000_000L));
        }
        lastFrameNanos = now;

        // 1. Advance currently active subtitle line (NEVER interrupt!)
        if (activeCue != null) {
            activeElapsedMs += deltaMs;

            // Chain main cue audio right after optional name_<callsign> prefix clip finishes.
            if (!mainAudioStarted && activeCue.prefixSoundId() != null && activeElapsedMs >= activeCue.prefixDurationMs()) {
                mainAudioStarted = true;
                playSoundEvent(mc, activeCue.soundId());
            }

            if (activeElapsedMs >= activeVisibleMs) {
                // Line finished BOTH audio duration and reading window -> enter mandatory post-line breathing gap.
                activeCue = null;
                activeSoundInstance = null;
                mainAudioStarted = false;
                inGap = postLineGapMs > 0L;
                gapRemainingMs = postLineGapMs;
            }
        } else if (inGap) {
            gapRemainingMs -= deltaMs;
            if (gapRemainingMs <= 0L) {
                inGap = false;
                gapRemainingMs = 0L;
            }
        }

        // 2. Dequeue next cue strictly after active line + 2.0s gap finish.
        //    Priority rule: ALWAYS drain Channel 1 (FACILITY/PROTOMIND) before resuming Channel 2 (NPC).
        if (activeCue == null && !inGap) {
            SubtitleCue next = !PRIORITY_QUEUE.isEmpty() ? PRIORITY_QUEUE.pollFirst() : NPC_QUEUE.pollFirst();
            if (next != null) {
                startCue(mc, next);
            }
        }

        if (activeCue == null) return null;

        long segClockMs = Math.max(0L, activeElapsedMs - activeCue.prefixDurationMs());
        List<SubtitleSegment> segs = activeCue.segments();
        SubtitleSegment currentSeg = segs.get(0);
        for (SubtitleSegment seg : segs) {
            if (segClockMs >= seg.offsetMs()) {
                currentSeg = seg;
            } else {
                break;
            }
        }

        long segElapsed = Math.max(0L, segClockMs - currentSeg.offsetMs());
        float alpha = 1.0F;
        if (activeElapsedMs < 180L) {
            alpha = activeElapsedMs / 180.0F;
        } else if (activeVisibleMs - activeElapsedMs < 240L) {
            alpha = Math.max(0.0F, (activeVisibleMs - activeElapsedMs) / 240.0F);
        }

        String tag = currentSeg.speaker().localizedTag(activeUseRussian);
        String text = currentSeg.localizedText(activeUseRussian);
        return new ActiveDisplay(
                activeCue.id(),
                currentSeg.speaker(),
                tag,
                text,
                currentSeg.speaker().argbColor,
                currentSeg.glitch(),
                segElapsed,
                activeElapsedMs,
                activeVisibleMs,
                alpha
        );
    }

    private static void startCue(Minecraft mc, SubtitleCue cue) {
        activeCue = cue;
        activeUseRussian = isRussianClient(mc);
        activeVisibleMs = cue.computeVisibleDurationMs(activeUseRussian, charsPerSecond);
        activeElapsedMs = 0L;
        inGap = false;
        gapRemainingMs = 0L;

        if (cue.prefixSoundId() != null && cue.prefixDurationMs() > 0L) {
            mainAudioStarted = false;
            playSoundEvent(mc, cue.prefixSoundId());
        } else {
            mainAudioStarted = true;
            playSoundEvent(mc, cue.soundId());
        }
    }

    private static boolean isRussianClient(Minecraft mc) {
        try {
            if (mc.options != null && mc.options.languageCode != null) {
                String code = mc.options.languageCode.toLowerCase(Locale.ROOT);
                if (code.startsWith("ru")) return true;
            }
        } catch (Throwable ignored) {}
        try {
            String cfg = BaseNexusConfig.VOICE_LANGUAGE.get();
            return cfg != null && cfg.equalsIgnoreCase("ru");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void playSoundEvent(Minecraft mc, @Nullable ResourceLocation soundId) {
        if (soundId == null) return;
        try {
            if (!BaseNexusConfig.VOICE_ANNOUNCEMENTS.get()) return;
            float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
            float master = mc.options.getSoundSourceVolume(SoundSource.MASTER);
            float voiceVol = Math.max(0.35F, mc.options.getSoundSourceVolume(SoundSource.VOICE));
            float vol = Math.max(0.0F, Math.min(1.0F, sfx * master * voiceVol));
            if (vol <= 0.01F) return;

            if (mc.getSoundManager().getSoundEvent(soundId) == null) {
                BaseNexusMod.LOGGER.debug("[BaseNexus] Subtitle sound {} not registered in sounds.json yet.", soundId);
                return;
            }
            SoundEvent ev = SoundEvent.createVariableRangeEvent(soundId);
            SimpleSoundInstance inst = SimpleSoundInstance.forUI(ev, 1.0F, vol);
            activeSoundInstance = inst;
            mc.getSoundManager().play(inst);
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.debug("[BaseNexus] Unable to play subtitle sound {}: {}", soundId, t.getMessage());
        }
    }

    private static void stopActiveSound() {
        SimpleSoundInstance inst = activeSoundInstance;
        activeSoundInstance = null;
        if (inst != null) {
            try {
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.getSoundManager() != null) {
                    mc.getSoundManager().stop(inst);
                }
            } catch (Throwable ignored) {}
        }
    }
}
