package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V28.1 Auto-catcher for {@code *.e4mc.link} relay URLs and local LAN hosted ports from client chat
 * (including {@code COPY_TO_CLIPBOARD} click events & nested siblings), plus automatic snap-back to
 * {@link PrologueLobbyScreen} after vanilla {@code ShareToLanScreen} closes to {@code null}.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class E4mcLinkCatcherClient {
    private static final Pattern E4MC_PATTERN =
            Pattern.compile("([a-zA-Z0-9-]+\\.e4mc\\.link(?::\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LAN_PORT_PATTERN =
            Pattern.compile("(?i)(?:hosted on port|local game hosted on port|publish\\.started|"
                    + "\u043e\u0442\u043a\u0440\u044b\u0442 \u0434\u043b\u044f \u0441\u0435\u0442\u0438|"
                    + "\u043f\u043e\u0440\u0442\u0443?)\\D{0,18}(\\d{4,5})");

    private static String capturedAddress = "";
    private static boolean capturedIsE4mc = false;

    private E4mcLinkCatcherClient() {}

    public static String getCapturedAddress() {
        return capturedAddress;
    }

    public static boolean hasAddress() {
        return !capturedAddress.isEmpty();
    }

    public static boolean isE4mc() {
        return capturedIsE4mc && hasAddress();
    }

    public static void clear() {
        capturedAddress = "";
        capturedIsE4mc = false;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!PrologueLobbyScreen.isLobbyActive()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) return;
        // Vanilla ShareToLanScreen sets screen=null after publishing; snap straight back into the Lobby.
        if (mc.screen == null) {
            mc.setScreen(new PrologueLobbyScreen());
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        PrologueLobbyScreen.resetClientState();
    }

    @SubscribeEvent
    public static void onSystemChat(ClientChatReceivedEvent.System event) {
        if (event != null && event.getMessage() != null) {
            inspectComponent(event.getMessage());
        }
    }

    @SubscribeEvent
    public static void onChat(ClientChatReceivedEvent event) {
        if (event != null && event.getMessage() != null) {
            inspectComponent(event.getMessage());
        }
    }

    private static void inspectComponent(@Nullable Component comp) {
        if (comp == null) return;
        inspect(comp.getString());
        ClickEvent click = comp.getStyle().getClickEvent();
        if (click != null && click.getValue() != null) {
            inspect(click.getValue());
        }
        for (Component sibling : comp.getSiblings()) {
            inspectComponent(sibling);
        }
    }

    private static void inspect(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return;
        Matcher e4mc = E4MC_PATTERN.matcher(raw);
        if (e4mc.find()) {
            capturedAddress = e4mc.group(1).toLowerCase(Locale.ROOT);
            capturedIsE4mc = true;
            return;
        }
        // Only fall back to localhost:<port> if no e4mc.link has been captured yet
        if (!capturedIsE4mc) {
            Matcher lan = LAN_PORT_PATTERN.matcher(raw);
            if (lan.find()) {
                String port = lan.group(1);
                capturedAddress = "localhost:" + port;
                capturedIsE4mc = false;
            }
        }
    }
}
