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

/**
 * Client-side localized RU/EN PA voice announcer for Base Core self-destruct.
 * Plays pre-rendered studio radio-filtered RU (Irina) / EN (Zira) WAV clips bundled inside the mod JAR
 * via Java Sound AudioSystem — 100% audible regardless of Minecraft's Narrator setting!
 */
public final class ClientSelfDestructVoice {
    private static volatile Clip activeClip;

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

        // Extract clip key: "basenexus.sd.voice.t15" -> "t15"
        String key = payload.langKey();
        if ("stop".equals(key)) {
            stopVoice();
            return;
        }
        int dot = key.lastIndexOf('.');
        String clipId = (dot >= 0 && dot + 1 < key.length()) ? key.substring(dot + 1) : key;

        String langCode = mc.options.languageCode != null ? mc.options.languageCode.toLowerCase() : "en_us";
        String folder = (langCode.startsWith("ru") || langCode.startsWith("uk") || langCode.startsWith("be")) ? "ru" : "en";
        ResourceLocation resLoc = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "voice/" + folder + "/" + clipId + ".wav");

        Optional<Resource> opt = mc.getResourceManager().getResource(resLoc);
        if (opt.isEmpty()) return;

        byte[] wavBytes;
        try (var is = opt.get().open()) {
            wavBytes = is.readAllBytes();
        } catch (Throwable t) {
            return;
        }

        Thread t = new Thread(() -> playClip(wavBytes, vol), "BaseNexus-VoicePA");
        t.setDaemon(true);
        t.start();
    }

    public static synchronized void stopVoice() {
        if (activeClip != null) {
            try {
                activeClip.stop();
                activeClip.close();
            } catch (Throwable ignored) {}
            activeClip = null;
        }
    }

    private static synchronized void playClip(byte[] wavBytes, float vol) {
        try {
            stopVoice();
            try (AudioInputStream ais = AudioSystem.getAudioInputStream(new BufferedInputStream(new ByteArrayInputStream(wavBytes)))) {
                Clip clip = AudioSystem.getClip();
                clip.open(ais);
                if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                    float dB = (float) (20.0D * Math.log10(Math.max(0.001F, vol)));
                    if (vol > 0.5F) dB += 4.0F;
                    gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), dB)));
                }
                clip.addLineListener(ev -> {
                    if (ev.getType() == LineEvent.Type.STOP) {
                        clip.close();
                    }
                });
                activeClip = clip;
                clip.start();
            }
        } catch (Throwable ignored) {
            // Gracefully ignore if audio device is unavailable
        }
    }
}
