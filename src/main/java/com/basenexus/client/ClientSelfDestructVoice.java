package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.client.subtitles.NexusSubtitleEngine;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundSource;

import javax.sound.sampled.*;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/**
 * Client-side localized EN/RU PA voice announcer for Base Core self-destruct, diagnostics,
 * and Infected Core liquidation.
 *
 * <p>V18: routes {@code infected_*} / {@code anom_hive_*} / {@code anom_vivarium_*} clips to
 * {@link NexusSubtitleEngine.Speaker#CORRUPTED_AI} ({@code [ИСКАЖЁННЫЙ ИИ // УЛЕЙ]}) with real
 * pure-Java PCM pitch-drop (0.80×), subtle ring-modulation, soft-clip overdrive, and glitch stutter
 * so the Hive AI NEVER sounds like Allied A.R.I.A.
 */
public final class ClientSelfDestructVoice {
    private record QueuedVoice(String clipId, String langKey, byte[] wavBytes, float vol,
                               int durationMs, boolean corrupted) {}

    private static final int MAX_WAITING = 8;
    private static final double CORRUPTED_PITCH_RATIO = 0.80D;
    private static final LinkedBlockingDeque<QueuedVoice> QUEUE = new LinkedBlockingDeque<>(MAX_WAITING);

    private static volatile Clip activeClip;
    private static volatile String activeClipId;
    private static volatile CountDownLatch activeLatch;
    private static volatile long lastStopGeneration = 0L;

    static {
        Thread worker = new Thread(ClientSelfDestructVoice::runWorker, "BaseNexus-VoicePA-Worker");
        worker.setDaemon(true);
        worker.start();
    }

    private ClientSelfDestructVoice() {}

    public static void handleVoice(NexusPackets.SelfDestructVoicePayload payload) {
        if (!BaseNexusConfig.VOICE_ANNOUNCEMENTS.get()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;

        float sfx = BaseNexusConfig.NEXUS_SFX_VOLUME.get().floatValue();
        float master = mc.options.getSoundSourceVolume(SoundSource.MASTER);
        float records = mc.options.getSoundSourceVolume(SoundSource.RECORDS);
        float vol = Math.max(0.0F, Math.min(1.0F, sfx * master * Math.max(0.35F, records)));
        if (vol <= 0.01F) return;

        String key = payload.langKey();
        if ("stop".equals(key)) {
            lastStopGeneration++;
            QUEUE.clear();
            stopVoice();
            return;
        }
        int dot = key.lastIndexOf('.');
        String clipId = (dot >= 0 && dot + 1 < key.length()) ? key.substring(dot + 1) : key;

        String configuredLang = BaseNexusConfig.VOICE_LANGUAGE.get();
        String folder = "ru".equalsIgnoreCase(configuredLang) ? "ru" : "en";
        ResourceLocation resLoc = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "voice/" + folder + "/" + clipId + ".wav");

        Optional<Resource> opt = mc.getResourceManager().getResource(resLoc);
        if (opt.isEmpty() && !"en".equals(folder)) {
            resLoc = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "voice/en/" + clipId + ".wav");
            opt = mc.getResourceManager().getResource(resLoc);
        }
        if (opt.isEmpty()) return;

        byte[] wavBytes;
        try (var is = opt.get().open()) {
            wavBytes = is.readAllBytes();
        } catch (Throwable t) {
            return;
        }

        // Strict FIFO: never interrupt the currently playing clip.
        if (clipId.equals(activeClipId)) return;
        for (QueuedVoice qv : QUEUE) {
            if (clipId.equals(qv.clipId())) return;
        }

        boolean corrupted = isCorruptedClip(clipId);
        int baseDurationMs = computeWavDurationMs(wavBytes);
        int durationMs = corrupted
                ? (int) Math.min(35_000L, Math.ceil(baseDurationMs / CORRUPTED_PITCH_RATIO))
                : baseDurationMs;

        QueuedVoice item = new QueuedVoice(clipId, key, wavBytes, vol, durationMs, corrupted);
        while (!QUEUE.offerLast(item)) {
            QUEUE.pollFirst();
        }
    }

    private static boolean isCorruptedClip(String clipId) {
        if (clipId == null) return false;
        String low = clipId.toLowerCase(Locale.ROOT);
        return low.startsWith("infected_")
                || low.startsWith("anom_hive_")
                || low.startsWith("anom_vivarium_")
                || low.contains("protomind")
                || low.contains("hive");
    }

    private static int computeWavDurationMs(byte[] wavBytes) {
        try (AudioInputStream ais = AudioSystem.getAudioInputStream(
                new BufferedInputStream(new ByteArrayInputStream(wavBytes)))) {
            long frameLength = ais.getFrameLength();
            AudioFormat fmt = ais.getFormat();
            float frameRate = fmt != null ? fmt.getFrameRate() : -1.0F;
            if (frameLength > 0L && frameRate > 0.0F) {
                return (int) Math.max(800L, Math.min(30_000L, Math.ceil((frameLength / (double) frameRate) * 1000.0D)));
            }
            if (fmt != null && fmt.getSampleRate() > 0.0F && fmt.getFrameSize() > 0) {
                double estMs = (wavBytes.length / (double) (fmt.getSampleRate() * fmt.getFrameSize())) * 1000.0D;
                return (int) Math.max(800L, Math.min(30_000L, Math.ceil(estMs)));
            }
        } catch (Throwable ignored) {}
        return 3500;
    }

    /**
     * Pure-Java PCM distortion for Infected Core / Hive AI clips:
     * 0.80× lower pitch resampling + subtle 34Hz ring-mod tremor + soft-clip overdrive + sparse stutter.
     */
    private static AudioInputStream openDistortedStream(byte[] wavBytes) throws Exception {
        AudioInputStream raw = AudioSystem.getAudioInputStream(
                new BufferedInputStream(new ByteArrayInputStream(wavBytes)));
        AudioFormat base = raw.getFormat();
        AudioFormat pcmFmt = new AudioFormat(
                AudioFormat.Encoding.PCM_SIGNED,
                base.getSampleRate(),
                16,
                base.getChannels(),
                base.getChannels() * 2,
                base.getSampleRate(),
                false
        );
        byte[] srcBytes;
        try (AudioInputStream pcm = AudioSystem.isConversionSupported(pcmFmt, base)
                ? AudioSystem.getAudioInputStream(pcmFmt, raw) : raw) {
            pcmFmt = pcm.getFormat();
            srcBytes = pcm.readAllBytes();
        }
        if (pcmFmt.getSampleSizeInBits() != 16 || pcmFmt.getEncoding() != AudioFormat.Encoding.PCM_SIGNED) {
            return AudioSystem.getAudioInputStream(new BufferedInputStream(new ByteArrayInputStream(wavBytes)));
        }

        int channels = Math.max(1, pcmFmt.getChannels());
        int frameSize = channels * 2;
        int srcFrames = srcBytes.length / frameSize;
        if (srcFrames < 32) {
            return new AudioInputStream(new ByteArrayInputStream(srcBytes), pcmFmt, srcFrames);
        }

        int outFrames = (int) Math.floor(srcFrames / CORRUPTED_PITCH_RATIO);
        byte[] dstBytes = new byte[outFrames * frameSize];
        double sampleRate = pcmFmt.getSampleRate();
        int glitchPeriod = Math.max(1, (int) (sampleRate * 1.85D));
        int glitchLen = Math.max(1, (int) (sampleRate * 0.055D));
        boolean bigEndian = pcmFmt.isBigEndian();

        for (int of = 0; of < outFrames; of++) {
            double srcPos = of * CORRUPTED_PITCH_RATIO;
            int idx0 = Math.min(srcFrames - 1, (int) srcPos);
            int idx1 = Math.min(srcFrames - 1, idx0 + 1);
            double frac = srcPos - idx0;

            // Subtle brief digital stutter every ~1.85s
            int phase = of % glitchPeriod;
            boolean crush = phase < glitchLen;
            if (crush) {
                idx0 = (idx0 / 4) * 4;
                idx1 = idx0;
            }

            double ringMod = 0.78D + 0.22D * Math.sin(2.0D * Math.PI * 34.0D * of / sampleRate);
            double subPulse = 0.90D + 0.10D * Math.sin(2.0D * Math.PI * 5.2D * of / sampleRate);

            for (int ch = 0; ch < channels; ch++) {
                double s0 = readSample16(srcBytes, idx0 * frameSize + ch * 2, bigEndian) / 32768.0D;
                double s1 = readSample16(srcBytes, idx1 * frameSize + ch * 2, bigEndian) / 32768.0D;
                double s = s0 + (s1 - s0) * frac;
                if (crush) {
                    s = Math.round(s * 14.0D) / 14.0D;
                }
                // Warm menacing overdrive + ring mod
                s = Math.tanh(s * 1.65D * ringMod * subPulse) * 0.92D;
                int outVal = Math.max(-32767, Math.min(32767, (int) Math.round(s * 32767.0D)));
                writeSample16(dstBytes, of * frameSize + ch * 2, outVal, bigEndian);
            }
        }
        return new AudioInputStream(new ByteArrayInputStream(dstBytes), pcmFmt, outFrames);
    }

    private static int readSample16(byte[] buf, int off, boolean bigEndian) {
        int lo = bigEndian ? (buf[off + 1] & 0xFF) : (buf[off] & 0xFF);
        int hi = bigEndian ? buf[off] : buf[off + 1];
        return (hi << 8) | lo;
    }

    private static void writeSample16(byte[] buf, int off, int val, boolean bigEndian) {
        if (bigEndian) {
            buf[off] = (byte) ((val >> 8) & 0xFF);
            buf[off + 1] = (byte) (val & 0xFF);
        } else {
            buf[off] = (byte) (val & 0xFF);
            buf[off + 1] = (byte) ((val >> 8) & 0xFF);
        }
    }

    public static void stopVoice() {
        Clip clip = activeClip;
        activeClip = null;
        activeClipId = null;
        if (clip != null) {
            try {
                clip.stop();
                clip.close();
            } catch (Throwable ignored) {}
        }
        CountDownLatch latch = activeLatch;
        if (latch != null) {
            latch.countDown();
        }
    }

    private static void runWorker() {
        while (true) {
            try {
                QueuedVoice next = QUEUE.take();
                playBlocking(next);
            } catch (InterruptedException ignored) {
            } catch (Throwable ignored) {
            }
        }
    }

    private static void playBlocking(QueuedVoice item) {
        long gen = lastStopGeneration;

        // Wait cleanly until any currently visible subtitle (intercom OGG or previous WAV) + 2.0s gap finish.
        long waitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(18L);
        while (System.nanoTime() < waitDeadline) {
            if (gen != lastStopGeneration) return;
            Minecraft mcCheck = Minecraft.getInstance();
            if (mcCheck == null || mcCheck.level == null || mcCheck.player == null) return;
            if (!NexusSubtitleEngine.isDisplayingOrInGap()) break;
            try {
                Thread.sleep(50L);
            } catch (InterruptedException e) {
                return;
            }
        }
        if (gen != lastStopGeneration) return;

        // Push universal subtitle onto the client thread in lockstep with audio start.
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null && mc.player != null && item.langKey() != null && !item.langKey().isBlank()) {
            final String lk = item.langKey();
            final int dur = item.durationMs();
            final NexusSubtitleEngine.Speaker sp = item.corrupted()
                    ? NexusSubtitleEngine.Speaker.CORRUPTED_AI
                    : NexusSubtitleEngine.Speaker.FACILITY;
            mc.execute(() -> NexusSubtitleEngine.enqueueExternal(sp, Component.translatable(lk), dur));
        }

        CountDownLatch latch = new CountDownLatch(1);
        activeLatch = latch;
        activeClipId = item.clipId();
        AudioInputStream ais = null;
        try {
            if (item.corrupted()) {
                try {
                    ais = openDistortedStream(item.wavBytes());
                } catch (Throwable ignored) {
                    ais = AudioSystem.getAudioInputStream(
                            new BufferedInputStream(new ByteArrayInputStream(item.wavBytes())));
                }
            } else {
                ais = AudioSystem.getAudioInputStream(
                        new BufferedInputStream(new ByteArrayInputStream(item.wavBytes())));
            }
            Clip clip = AudioSystem.getClip();
            clip.open(ais);
            if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                float dB = (float) (20.0D * Math.log10(Math.max(0.001F, item.vol())));
                if (item.vol() > 0.5F) dB += 4.0F;
                gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), dB)));
            }
            clip.addLineListener(ev -> {
                if (ev.getType() == LineEvent.Type.STOP || ev.getType() == LineEvent.Type.CLOSE) {
                    latch.countDown();
                }
            });
            activeClip = clip;
            clip.start();
            long awaitSec = Math.max(30L, (item.durationMs() / 1000L) + 5L);
            latch.await(awaitSec, TimeUnit.SECONDS);
            clip.close();
        } catch (Throwable ignored) {
            // Gracefully ignore if audio device is unavailable
        } finally {
            if (ais != null) {
                try { ais.close(); } catch (Throwable ignored) {}
            }
            activeClip = null;
            activeClipId = null;
            activeLatch = null;
        }

        try {
            Thread.sleep(150L);
        } catch (InterruptedException ignored) {}
    }
}
