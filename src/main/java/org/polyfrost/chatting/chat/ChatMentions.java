package org.polyfrost.chatting.chat;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.polyfrost.chatting.config.ChattingConfig;

import java.lang.ref.WeakReference;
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

    private static final Logger LOGGER = LogManager.getLogger("Chatting");

    public static final String DEFAULT_LEGACY_SOUND = "random.orb";
    public static final String DEFAULT_MODERN_SOUND = "minecraft:entity.experience_orb.pickup";

    // Join phrases: case-sensitive literals checked after the name match.
    private static final String[] JOIN_LINES = {
        "spooked into the lobby!", "joined the lobby!", "has joined"
    };

    // Classic §[0-9A-FK-OR] color codes removed before matching.
    private static final Pattern STRIP_COLOR = Pattern.compile("(?i)§[0-9A-FK-OR]");

    private static final Pattern NICK_SET =
        Pattern.compile("You are now nicked as ([A-Za-z0-9_]{3,16})!");
    private static final Pattern NICK_WILL =
        Pattern.compile("you will be nicked as (?:\\[[^\\]]+\\]\\s*)?([A-Za-z0-9_]{3,16})\\.");

    // One-shot sent message text for own-echo suppression.
    private static String pendingSent;
    private static String nick = "";
    private static WeakReference<Object> lastConnection = new WeakReference<>(null);
    private static String lastWarnedSound;

    private ChatMentions() {
    }

    public static void resetSession() {
        nick = "";
        pendingSent = null;
    }

    public static void updateNick(String text) {
        String plain = stripColor(text);
        Matcher matcher = NICK_SET.matcher(plain);
        if (matcher.find()) {
            nick = matcher.group(1);
            return;
        }
        matcher = NICK_WILL.matcher(plain);
        if (matcher.find()) {
            nick = matcher.group(1);
            return;
        }
        if (plain.contains("Your nick has been reset!")) nick = "";
    }

    public static String getNick() {
        return nick;
    }

    public static void onOutgoing(String message) {
        if (message == null || message.isEmpty()) return;
        pendingSent = message;
    }

    public static boolean consumeEcho(String text) {
        String pending = pendingSent;
        if (pending == null || pending.isEmpty()) return false;
        if (!stripColor(text).contains(pending)) return false;
        pendingSent = null;
        return true;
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
                return legacy ? "random.orb" : "minecraft:entity.experience_orb.pickup";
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

    public static String resolveSound(String preset, String custom) {
        return resolveSound(preset, custom, isLegacy());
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

    public static boolean mentions(String text, String name) {
        return mentions(text, name, false);
    }

    public static boolean isJoinLine(String text) {
        String plain = stripColor(text);
        for (String line : JOIN_LINES) {
            if (plain.contains(line)) return true;
        }
        return false;
    }

    public static boolean shouldPing(String text, String name, String nick, boolean exactMatch, boolean pingJoins) {
        boolean matched = mentions(text, name, exactMatch)
            || (nick != null && !nick.isEmpty() && mentions(text, nick, exactMatch));
        return matched && (pingJoins || !isJoinLine(text));
    }

    public static boolean shouldPing(String text, String name, boolean exactMatch, boolean pingJoins) {
        return shouldPing(text, name, "", exactMatch, pingJoins);
    }

    public static boolean shouldPing(String text, String name, boolean exactMatch) {
        return shouldPing(text, name, exactMatch, false);
    }

    public static void onMessage(Component component) {
        Minecraft mc = Minecraft.getInstance();
        Object connection = mc.getConnection();
        if (connection != lastConnection.get()) {
            resetSession();
            lastConnection = new WeakReference<>(connection);
        }

        var player = mc.player;
        if (player == null) return;

        String text = component.getString();
        if (ChattingConfig.INSTANCE.isHypixel()) {
            updateNick(text);
        }

        if (!ChattingConfig.INSTANCE.getPlaySoundOnMention()) {
            pendingSent = null;
            return;
        }
        if (consumeEcho(text)) return;

        //? if >=1.21.10 {
        String name = player.getGameProfile().name();
        //?} else {
        /*String name = player.getGameProfile().getName();
        *///?}
        if (!shouldPing(text, name, getNick(),
            ChattingConfig.INSTANCE.getChatPingExactMatch(),
            ChattingConfig.INSTANCE.getChatPingJoins())) return;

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
        if (soundId == null || soundId.isEmpty()) return null;
        int colon = soundId.indexOf(':');
        if (colon >= 0) {
            if (soundId.indexOf(':', colon + 1) >= 0) return null;
            if (colon == soundId.length() - 1) return null;
        }
        for (int i = 0; i < soundId.length(); i++) {
            if (Character.isWhitespace(soundId.charAt(i))) return null;
        }
        return new Identifier(soundId);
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
