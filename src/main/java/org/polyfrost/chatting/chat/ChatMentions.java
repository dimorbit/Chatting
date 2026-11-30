package org.polyfrost.chatting.chat;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.polyfrost.chatting.config.ChattingConfig;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

//? if >=1.21.11 {
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
//?} elif > 1.8.9 {
/*import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
*///?} else {
/*import net.minecraft.client.sound.instance.AbstractSoundInstance;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.resources.Identifier;
*///?}

public final class ChatMentions {

    public enum MessageSource {
        UNKNOWN,
        PLAYER,
        SERVER_SYSTEM
    }

    private static final class PendingEcho {
        final String text;
        final boolean whisper;
        final long timestampMs;

        PendingEcho(String text, boolean whisper, long timestampMs) {
            this.text = text;
            this.whisper = whisper;
            this.timestampMs = timestampMs;
        }
    }

    private static final Logger LOGGER = LogManager.getLogger("Chatting");

    public static final String DEFAULT_LEGACY_SOUND = "random.orb";
    public static final String DEFAULT_MODERN_SOUND = "minecraft:entity.experience_orb.pickup";

    static final long ECHO_TTL_MS = 5_000L;
    private static final int MAX_PENDING_ECHOES = 8;

    // Join phrases: case-sensitive literals checked on non-chat notices after the name match.
    private static final String[] JOIN_LINES = {
        "spooked into the lobby!", "joined the lobby!", "has joined"
    };

    // Classic §[0-9A-FK-OR] color codes removed before matching.
    private static final Pattern STRIP_COLOR = Pattern.compile("(?i)§[0-9A-FK-OR]");
    private static final Pattern VANILLA_CHAT_PREFIX = Pattern.compile("^<[^>]+>\\s");

    private static final Pattern NICK_SET =
        Pattern.compile("^You are now nicked as ([A-Za-z0-9_]{3,16})!$");
    private static final Pattern NICK_WILL =
        Pattern.compile("^(?:.*\\b)?[Yy]ou will be nicked as (?:\\[[^\\]]+\\]\\s*)?([A-Za-z0-9_]{3,16})\\.$");

    private static final Pattern CHANNEL_CHAT_CMD =
        Pattern.compile("^/(?:ac|achat|pc|pchat|gc|gchat|oc|ochat|shout)\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern REPLY_CMD =
        Pattern.compile("^/(?:r|reply)\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHISPER_CMD =
        Pattern.compile("^/(?:msg|w|tell|t)\\s+\\S+\\s+(.+)$", Pattern.CASE_INSENSITIVE);

    private static final Deque<PendingEcho> PENDING_ECHOES = new ArrayDeque<>();
    private static String nick = "";
    private static WeakReference<Object> lastConnection = new WeakReference<>(null);
    private static String lastWarnedSound;

    private ChatMentions() {
    }

    public static void resetSession() {
        nick = "";
        PENDING_ECHOES.clear();
    }

    public static void syncConnection(Object connection) {
        if (connection != lastConnection.get()) {
            resetSession();
            lastConnection = new WeakReference<>(connection);
        }
    }

    public static boolean isLikelyPlayerChat(String plain) {
        return plain.contains(": ") || VANILLA_CHAT_PREFIX.matcher(plain).find();
    }

    public static void updateNick(String text, MessageSource source) {
        if (source == MessageSource.PLAYER) return;
        String plain = stripColor(text).trim();
        if (plain.isEmpty() || isLikelyPlayerChat(plain)) return;
        Matcher matcher = NICK_SET.matcher(plain);
        if (matcher.matches()) {
            nick = matcher.group(1);
            return;
        }
        matcher = NICK_WILL.matcher(plain);
        if (matcher.matches()) {
            nick = matcher.group(1);
            return;
        }
        if ("Your nick has been reset!".equals(plain)) nick = "";
    }

    public static void updateNick(String text) {
        updateNick(text, MessageSource.UNKNOWN);
    }

    public static String getNick() {
        return nick;
    }

    public static void onOutgoing(String message, long nowMs) {
        if (message == null) return;
        String trimmed = message.trim();
        if (trimmed.isEmpty()) return;

        String payload;
        boolean whisper = false;
        if (trimmed.startsWith("/")) {
            Matcher channel = CHANNEL_CHAT_CMD.matcher(trimmed);
            if (channel.matches()) {
                payload = channel.group(1).trim();
            } else {
                Matcher reply = REPLY_CMD.matcher(trimmed);
                if (reply.matches()) {
                    payload = reply.group(1).trim();
                    whisper = true;
                } else {
                    Matcher whisperMatcher = WHISPER_CMD.matcher(trimmed);
                    if (whisperMatcher.matches()) {
                        payload = whisperMatcher.group(1).trim();
                        whisper = true;
                    } else {
                        return;
                    }
                }
            }
            if (payload.isEmpty()) return;
        } else {
            payload = trimmed;
        }

        pruneExpiredEchoes(nowMs);
        while (PENDING_ECHOES.size() >= MAX_PENDING_ECHOES) {
            PENDING_ECHOES.removeFirst();
        }
        PENDING_ECHOES.addLast(new PendingEcho(payload, whisper, nowMs));
    }

    public static void onOutgoing(String message) {
        onOutgoing(message, System.currentTimeMillis());
    }

    public static void recordOutgoing(String message) {
        Minecraft mc = Minecraft.getInstance();
        syncConnection(mc.getConnection());
        if (!ChattingConfig.INSTANCE.getPlaySoundOnMention()) return;
        onOutgoing(message, System.currentTimeMillis());
    }

    private static final Pattern BRACKET_TAG = Pattern.compile("\\[[^\\]]*\\]");

    public static String[] splitChatSenderAndBody(String plain) {
        if (plain == null || plain.isEmpty()) return null;
        int colon = plain.indexOf(": ");
        int guillemet = plain.indexOf(" » ");
        int angleOpen = plain.indexOf('<');
        int angleClose = angleOpen >= 0 ? plain.indexOf("> ", angleOpen + 1) : -1;
        int anglePos = angleClose > angleOpen + 1 ? angleOpen : -1;

        int earliest = Integer.MAX_VALUE;
        int kind = 0;
        if (anglePos >= 0 && anglePos < earliest) {
            earliest = anglePos;
            kind = 1;
        }
        if (colon > 0 && colon < earliest) {
            earliest = colon;
            kind = 2;
        }
        if (guillemet > 0 && guillemet < earliest) {
            kind = 3;
        }

        switch (kind) {
            case 1:
                return new String[] {plain.substring(angleOpen + 1, angleClose), plain.substring(angleClose + 2)};
            case 2:
                return new String[] {plain.substring(0, colon), plain.substring(colon + 2)};
            case 3:
                return new String[] {plain.substring(0, guillemet), plain.substring(guillemet + 3)};
            default:
                return null;
        }
    }

    public static boolean consumeEcho(String text, String name, String currentNick, long nowMs) {
        pruneExpiredEchoes(nowMs);
        if (PENDING_ECHOES.isEmpty()) return false;

        String plain = stripColor(text);
        String[] parts = splitChatSenderAndBody(plain);
        if (parts == null) return false;
        String sender = parts[0];
        String body = parts[1].trim();

        Iterator<PendingEcho> it = PENDING_ECHOES.iterator();
        while (it.hasNext()) {
            PendingEcho entry = it.next();
            if (!body.equals(entry.text)) continue;
            if (!isLocalSenderPrefix(sender, name, currentNick, entry.whisper)) {
                continue;
            }
            it.remove();
            return true;
        }
        return false;
    }

    public static boolean consumeEcho(String text, String name, String currentNick) {
        return consumeEcho(text, name, currentNick, System.currentTimeMillis());
    }

    private static boolean isLocalSenderPrefix(String prefix, String name, String currentNick, boolean whisper) {
        if (whisper && (prefix.startsWith("To ") || prefix.startsWith("You whisper to "))) {
            return true;
        }
        int channel = prefix.lastIndexOf(" > ");
        String actor = channel >= 0 ? prefix.substring(channel + 3) : prefix;
        actor = BRACKET_TAG.matcher(actor).replaceAll(" ").trim();
        return mentions(actor, name, true)
            || (currentNick != null && !currentNick.isEmpty() && mentions(actor, currentNick, true));
    }

    private static void pruneExpiredEchoes(long nowMs) {
        while (!PENDING_ECHOES.isEmpty() && nowMs - PENDING_ECHOES.peekFirst().timestampMs > ECHO_TTL_MS) {
            PENDING_ECHOES.removeFirst();
        }
    }

    public static String stripColor(String text) {
        return STRIP_COLOR.matcher(text).replaceAll("");
    }

    public static String defaultSound(boolean legacy) {
        return legacy ? DEFAULT_LEGACY_SOUND : DEFAULT_MODERN_SOUND;
    }

    public static String resolvePreset(String preset, boolean legacy) {
        if (preset == null) return defaultSound(legacy);
        String key = preset.trim().toLowerCase(Locale.ROOT);
        switch (key) {
            case "experience orb":
            case "random.orb":
                return defaultSound(legacy);
            case "level up":
            case "random.levelup":
                return legacy ? "random.levelup" : "minecraft:entity.player.levelup";
            case "arrow hit":
            case "random.successful_hit":
                return legacy ? "random.successful_hit" : "minecraft:entity.arrow.hit_player";
            case "click":
            case "random.click":
                return legacy ? "random.click" : "minecraft:ui.button.click";
            case "pling":
            case "note.pling":
                return legacy ? "note.pling" : "minecraft:block.note_block.pling";
            case "none":
                return "none";
            default:
                return defaultSound(legacy);
        }
    }

    public static String resolveSound(String preset, String custom, boolean legacy) {
        if (custom != null) {
            String trimmed = custom.trim();
            if (!trimmed.isEmpty()) {
                return "none".equalsIgnoreCase(trimmed) ? "none" : trimmed;
            }
        }
        return resolvePreset(preset, legacy);
    }

    public static String resolvePlayableSound(
        String preset,
        String custom,
        boolean legacy,
        Predicate<String> isRegistered,
        Consumer<String> onInvalid
    ) {
        String candidate = resolveSound(preset, custom, legacy);
        if ("none".equals(candidate)) return null;
        if (isRegistered.test(candidate)) return candidate;

        if (onInvalid != null) onInvalid.accept(candidate);

        String fallback = resolvePreset(preset, legacy);
        if (!"none".equals(fallback) && !fallback.equals(candidate) && isRegistered.test(fallback)) {
            return fallback;
        }

        String def = defaultSound(legacy);
        if (!def.equals(candidate) && !def.equals(fallback) && isRegistered.test(def)) {
            return def;
        }
        return null;
    }

    public static boolean mentions(String text, String name, boolean exactMatch) {
        if (name == null || name.isEmpty()) return false;
        String plain = stripColor(text);
        // Default mode (exactMatch = false) is a case-sensitive substring test.
        if (!exactMatch) return plain.contains(name);
        // Exact mode: (^|\W)name(\W|$), deliberately case-sensitive.
        return Pattern.compile("(^|\\W)" + Pattern.quote(name) + "(\\W|$)").matcher(plain).find();
    }

    public static boolean isJoinLine(String text, MessageSource source) {
        if (source == MessageSource.PLAYER) return false;
        String plain = stripColor(text);
        if (isLikelyPlayerChat(plain)) return false;
        for (String line : JOIN_LINES) {
            if (plain.contains(line)) return true;
        }
        return false;
    }

    public static boolean isJoinLine(String text) {
        return isJoinLine(text, MessageSource.UNKNOWN);
    }

    public static boolean shouldPing(
        String text,
        String name,
        String currentNick,
        boolean exactMatch,
        boolean pingJoins,
        MessageSource source
    ) {
        boolean matched = mentions(text, name, exactMatch)
            || (currentNick != null && !currentNick.isEmpty() && mentions(text, currentNick, exactMatch));
        return matched && (pingJoins || !isJoinLine(text, source));
    }

    public static boolean shouldPing(String text, String name, String currentNick, boolean exactMatch, boolean pingJoins) {
        return shouldPing(text, name, currentNick, exactMatch, pingJoins, MessageSource.UNKNOWN);
    }

    public static boolean shouldPing(String text, String name, boolean exactMatch, boolean pingJoins) {
        return shouldPing(text, name, "", exactMatch, pingJoins, MessageSource.UNKNOWN);
    }

    public static boolean shouldPing(String text, String name, boolean exactMatch) {
        return shouldPing(text, name, exactMatch, false);
    }

    public static void onMessage(Component component, MessageSource source) {
        Minecraft mc = Minecraft.getInstance();
        syncConnection(mc.getConnection());

        var player = mc.player;
        if (player == null) return;

        String text = component.getString();
        if (ChattingConfig.INSTANCE.isHypixel()) {
            updateNick(text, source);
        }

        if (!ChattingConfig.INSTANCE.getPlaySoundOnMention()) {
            PENDING_ECHOES.clear();
            return;
        }

        //? if >=1.21.10 {
        String name = player.getGameProfile().name();
        //?} else {
        /*String name = player.getGameProfile().getName();
        *///?}
        String currentNick = getNick();
        if (consumeEcho(text, name, currentNick)) return;

        if (!shouldPing(text, name, currentNick,
            ChattingConfig.INSTANCE.getChatPingExactMatch(),
            ChattingConfig.INSTANCE.getChatPingJoins(),
            source)) return;

        float volume = ChattingConfig.INSTANCE.getChatPingVolume() / 100f;
        if (volume <= 0f) return;

        String sound = resolvePlayableSound(
            ChattingConfig.INSTANCE.getChatPingSound(),
            ChattingConfig.INSTANCE.getChatPingSoundCustom(),
            isLegacy(),
            id -> isSoundRegistered(mc, id),
            ChatMentions::warnInvalidSound
        );
        if (sound == null) return;
        playSound(mc, sound, volume);
    }

    public static void onMessage(Component component) {
        onMessage(component, MessageSource.UNKNOWN);
    }

    public static String[] splitLegacySoundId(String soundId) {
        if (soundId == null || soundId.isEmpty()) return null;
        for (int i = 0; i < soundId.length(); i++) {
            if (Character.isWhitespace(soundId.charAt(i))) return null;
        }
        int colon = soundId.indexOf(':');
        if (colon < 0) {
            return new String[] {"minecraft", soundId};
        }
        if (colon == 0 || colon == soundId.length() - 1 || soundId.indexOf(':', colon + 1) >= 0) {
            return null;
        }
        return new String[] {soundId.substring(0, colon), soundId.substring(colon + 1)};
    }

    private static void warnInvalidSound(String invalidSound) {
        if (invalidSound.equals(lastWarnedSound)) return;
        lastWarnedSound = invalidSound;
        LOGGER.warn("[Chatting] Mention ping sound '{}' is not registered; falling back to preset/default sound.", invalidSound);
    }

    private static boolean isLegacy() {
        //? if = 1.8.9 {
        /*return true;
        *///?} else {
        return false;
        //?}
    }

    //? if >=1.21.11 {
    private static boolean isSoundRegistered(Minecraft mc, String soundId) {
        Identifier id = Identifier.tryParse(soundId);
        return id != null && mc.getSoundManager().getSoundEvent(id) != null;
    }

    private static void playSound(Minecraft mc, String soundId, float volume) {
        Identifier id = Identifier.tryParse(soundId);
        if (id == null) return;
        mc.getSoundManager().play(new SimpleSoundInstance(
            id, SoundSource.MASTER, volume, 1.0F,
            SoundInstance.createUnseededRandom(),
            false, 0, SoundInstance.Attenuation.NONE,
            0.0, 0.0, 0.0, true
        ));
    }
    //?} elif > 1.8.9 {
    /*private static boolean isSoundRegistered(Minecraft mc, String soundId) {
        ResourceLocation id = ResourceLocation.tryParse(soundId);
        return id != null && mc.getSoundManager().getSoundEvent(id) != null;
    }

    private static void playSound(Minecraft mc, String soundId, float volume) {
        ResourceLocation id = ResourceLocation.tryParse(soundId);
        if (id == null) return;
        mc.getSoundManager().play(new SimpleSoundInstance(
            id, SoundSource.MASTER, volume, 1.0F,
            SoundInstance.createUnseededRandom(),
            false, 0, SoundInstance.Attenuation.NONE,
            0.0, 0.0, 0.0, true
        ));
    }
    *///?} else {
    /*private static Identifier parseLegacySoundId(String soundId) {
        String[] parts = splitLegacySoundId(soundId);
        return parts == null ? null : new Identifier(parts[0], parts[1]);
    }

    private static boolean isSoundRegistered(Minecraft mc, String soundId) {
        Identifier id = parseLegacySoundId(soundId);
        return id != null && mc.getSoundManager().get(id) != null;
    }

    private static void playSound(Minecraft mc, String soundId, float volume) {
        Identifier id = parseLegacySoundId(soundId);
        if (id == null) return;
        mc.getSoundManager().play(new PingSound(id, volume));
    }

    private static final class PingSound extends AbstractSoundInstance {
        PingSound(Identifier location, float volume) {
            super(location);
            this.volume = volume;
            this.pitch = 1.0F;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }
    }
    *///?}
}
