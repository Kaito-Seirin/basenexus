package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundSource;

import javax.sound.sampled.*;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/**
 * Client-side localized EN/RU PA voice announcer for Base Core self-destruct & live diagnostics.
 * Defaults to English ('en') and supports switching to Russian ('ru') in mod config.
 * Uses a strict non-interrupting FIFO queue: a new voice clip will NOT start until the previous one finishes.
 */
public final class ClientSelfDestructVoice {
    private record QueuedVoice(String clipId, byte[] wavBytes, float vol) {}

    private static final int MAX_WAITING = 8;
    private static final LinkedBlockingDeque<QueuedVoice> QUEUE = new LinkedBlockingDeque<>(MAX_WAITING);

    private static volatile Clip activeClip;
    private static volatile String activeClipId;
    private static volatile CountDownLatch activeLatch;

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
            // Fallback to English if a Russian placeholder clip is missing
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
        QueuedVoice item = new QueuedVoice(clipId, wavBytes, vol);
        while (!QUEUE.offerLast(item)) {
            QUEUE.pollFirst();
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
                if (!QUEUE.isEmpty()) {
                    Thread.sleep(150L);
                }
            } catch (InterruptedException ignored) {
            } catch (Throwable ignored) {
            }
        }
    }

    private static void playBlocking(QueuedVoice item) {
        CountDownLatch latch = new CountDownLatch(1);
        activeLatch = latch;
        activeClipId = item.clipId();
        try (AudioInputStream ais = AudioSystem.getAudioInputStream(new BufferedInputStream(new ByteArrayInputStream(item.wavBytes())))) {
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
            latch.await(30L, TimeUnit.SECONDS);
            clip.close();
        } catch (Throwable ignored) {
            // Gracefully ignore if audio device is unavailable
        } finally {
            activeClip = null;
            activeClipId = null;
            activeLatch = null;
        }
    }
}
