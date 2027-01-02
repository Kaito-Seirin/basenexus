package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V28.1 Auto-catcher for {@code *.e4mc.link} relay URLs (including multi-subdomain relays like
 * {@code foo.de.e4mc.link}) and local LAN ports.
 *
 * <p>Polls {@link ChatComponent}'s {@link GuiMessage} history directly every 10 ticks while in the
 * Lobby because both vanilla {@code ShareToLanScreen} and E4MC call {@code chat.addMessage(...)}
 * directly, bypassing {@link ClientChatReceivedEvent}.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class E4mcLinkCatcherClient {
    private static final Pattern E4MC_PATTERN =
            Pattern.compile("([a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*\\.e4mc\\.link(?::\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LAN_PORT_PATTERN =
            Pattern.compile("(?i)(?:hosted on port|local game hosted on port|publish\\.started|"
                    + "\u043f\u043e\u0440\u0442 \u043b\u043e\u043a\u0430\u043b\u044c\u043d\u043e\u0433\u043e \u0441\u0435\u0440\u0432\u0435\u0440\u0430|"
                    + "\u043e\u0442\u043a\u0440\u044b\u0442 \u0434\u043b\u044f \u0441\u0435\u0442\u0438|"
                    + "\u043f\u043e\u0440\u0442\u0443?)\\D{0,24}(\\d{4,5})");

    private static String capturedAddress = "";
    private static boolean capturedIsE4mc = false;
    private static int chatScanCooldown = 0;

    private static boolean chatFieldSearched = false;
    @Nullable
    private static Field chatMessagesField = null;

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
        chatScanCooldown = 0;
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

        if (capturedIsE4mc) return;

        if (chatScanCooldown <= 0) {
            chatScanCooldown = 10;
            scanChatHistory(mc);
            // Immediate LAN fallback until E4MC posts its relay domain
            if (!hasAddress() && mc.hasSingleplayerServer() && mc.getSingleplayerServer() != null
                    && mc.getSingleplayerServer().isPublished()) {
                int port = mc.getSingleplayerServer().getPort();
                if (port > 0) {
                    capturedAddress = "localhost:" + port;
                    capturedIsE4mc = false;
                }
            }
        } else {
            chatScanCooldown--;
        }
    }

    private static void scanChatHistory(Minecraft mc) {
        if (mc.gui == null) return;
        ChatComponent chat = mc.gui.getChat();
        if (chat == null) return;
        try {
            if (!chatFieldSearched) {
                chatFieldSearched = true;
                try {
                    Field f = ChatComponent.class.getDeclaredField("allMessages");
                    f.setAccessible(true);
                    chatMessagesField = f;
                } catch (Throwable ignored) {
                    chatMessagesField = null;
                }
            }
            List<?> list = null;
            if (chatMessagesField != null && chatMessagesField.get(chat) instanceof List<?> found) {
                list = found;
            } else {
                // Mapping-agnostic fallback: locate any List<?> holding GuiMessage elements
                for (Field f : ChatComponent.class.getDeclaredFields()) {
                    if (!List.class.isAssignableFrom(f.getType())) continue;
                    f.setAccessible(true);
                    if (f.get(chat) instanceof List<?> cand && !cand.isEmpty() && cand.get(0) instanceof GuiMessage) {
                        chatMessagesField = f;
                        list = cand;
                        break;
                    }
                }
            }
            if (list == null || list.isEmpty()) return;
            // ChatComponent keeps newest messages at index 0
            int limit = Math.min(16, list.size());
            for (int i = 0; i < limit; i++) {
                Object el = list.get(i);
                if (el instanceof GuiMessage gm && gm.content() != null) {
                    inspectComponent(gm.content());
                    if (capturedIsE4mc) return;
                }
            }
        } catch (Throwable ignored) {
            // Leave fallback LAN address intact if ChatComponent internals are altered by another mod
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
