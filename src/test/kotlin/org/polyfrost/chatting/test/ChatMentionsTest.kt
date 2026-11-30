package org.polyfrost.chatting.test

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.polyfrost.chatting.chat.ChatMentions

class ChatMentionsTest {

    @BeforeEach
    fun reset() {
        ChatMentions.resetSession()
    }

    @Test
    fun `matches substring and exact mentions`() {
        // Default mode: case-sensitive substring.
        Assertions.assertTrue(ChatMentions.mentions("Steve123 joined the game!", "Steve", false))
        Assertions.assertTrue(ChatMentions.mentions("xSteve was slain", "Steve", false))
        Assertions.assertFalse(ChatMentions.mentions("Alex was killed by steve", "Steve", false))
        Assertions.assertFalse(ChatMentions.mentions("anything", "", false))

        // Exact mode: (^|\W)name(\W|$), still case-sensitive.
        Assertions.assertTrue(ChatMentions.mentions("Steve was slain", "Steve", true))
        Assertions.assertFalse(ChatMentions.mentions("Steve123 was slain", "Steve", true))
        Assertions.assertFalse(ChatMentions.mentions("steve was slain", "Steve", true))

        // Color codes are stripped before matching.
        Assertions.assertTrue(ChatMentions.mentions("§bSteve§r§f: hi", "Steve", true))
        Assertions.assertTrue(ChatMentions.mentions("§bSteve§r§f: hi", "Steve", false))
    }

    @Test
    fun `suppresses join lines and our own echo`() {
        Assertions.assertFalse(ChatMentions.shouldPing("Steve has joined the game", "Steve", false))
        Assertions.assertFalse(ChatMentions.shouldPing("Steve joined the lobby!", "Steve", false))
        Assertions.assertFalse(ChatMentions.shouldPing("Steve spooked into the lobby!", "Steve", false))
        Assertions.assertTrue(ChatMentions.shouldPing("Steve was slain by Alex", "Steve", false))
        Assertions.assertTrue(ChatMentions.shouldPing("Steve has joined the game", "Steve", false, true))

        ChatMentions.onOutgoing("hello there")
        Assertions.assertTrue(ChatMentions.consumeEcho("§7[MVP+] §bSteve§f: hello there"))
        Assertions.assertFalse(ChatMentions.consumeEcho("§7[MVP+] §bSteve§f: hello there"))

        // Empty outgoing strings do not clobber a recorded message.
        ChatMentions.onOutgoing("second message")
        ChatMentions.onOutgoing("")
        Assertions.assertTrue(ChatMentions.consumeEcho("Steve: second message"))
    }

    @Test
    fun `resolves presets for legacy and modern versions`() {
        Assertions.assertEquals("random.orb", ChatMentions.resolveSound("Experience Orb", "", true))
        Assertions.assertEquals("random.levelup", ChatMentions.resolveSound("Level Up", "", true))
        Assertions.assertEquals("random.successful_hit", ChatMentions.resolveSound("Arrow Hit", "", true))
        Assertions.assertEquals("random.click", ChatMentions.resolveSound("Click", "", true))
        Assertions.assertEquals("note.pling", ChatMentions.resolveSound("Pling", "", true))
        Assertions.assertEquals("none", ChatMentions.resolveSound("None", "", true))

        Assertions.assertEquals("minecraft:entity.experience_orb.pickup", ChatMentions.resolveSound("Experience Orb", "", false))
        Assertions.assertEquals("minecraft:entity.player.levelup", ChatMentions.resolveSound("Level Up", "", false))
        Assertions.assertEquals("minecraft:entity.arrow.hit_player", ChatMentions.resolveSound("Arrow Hit", "", false))
        Assertions.assertEquals("minecraft:ui.button.click", ChatMentions.resolveSound("Click", "", false))
        Assertions.assertEquals("minecraft:block.note_block.pling", ChatMentions.resolveSound("Pling", "", false))
        Assertions.assertEquals("none", ChatMentions.resolveSound("None", "", false))

        // Legacy 1.8.9 sound IDs stored in older configs remain supported.
        Assertions.assertEquals("random.orb", ChatMentions.resolveSound("random.orb", "", true))
        Assertions.assertEquals("minecraft:entity.experience_orb.pickup", ChatMentions.resolveSound("random.orb", "", false))
        Assertions.assertEquals("mypack:ping", ChatMentions.resolveSound("Experience Orb", "  mypack:ping  ", true))
        Assertions.assertEquals("none", ChatMentions.resolveSound("Experience Orb", "none", false))
    }

    @Test
    fun `falls back to preset or default when custom sound id is unregistered`() {
        val registeredLegacy = setOf("random.orb", "note.pling", "mypack:ping")
        val warned = mutableListOf<String>()

        Assertions.assertEquals(
            "mypack:ping",
            ChatMentions.resolvePlayableSound("Pling", "mypack:ping", true, registeredLegacy::contains, warned::add),
        )
        Assertions.assertTrue(warned.isEmpty())

        // Invalid custom ID falls back to the selected preset when registered.
        Assertions.assertEquals(
            "note.pling",
            ChatMentions.resolvePlayableSound("Pling", "bad:sound", true, registeredLegacy::contains, warned::add),
        )
        Assertions.assertEquals(listOf("bad:sound"), warned)

        // Invalid custom ID with preset "None" falls back to the version default.
        warned.clear()
        Assertions.assertEquals(
            "random.orb",
            ChatMentions.resolvePlayableSound("None", "bad:sound", true, registeredLegacy::contains, warned::add),
        )
        Assertions.assertEquals(listOf("bad:sound"), warned)

        // Explicit "none" produces no sound and no warning.
        warned.clear()
        Assertions.assertNull(
            ChatMentions.resolvePlayableSound("None", "", true, registeredLegacy::contains, warned::add),
        )
        Assertions.assertTrue(warned.isEmpty())
    }

    @Test
    fun `matches and resets the current hypixel nick`() {
        ChatMentions.updateNick("You are now nicked as Steve123!")
        Assertions.assertEquals("Steve123", ChatMentions.getNick())
        Assertions.assertTrue(ChatMentions.shouldPing("Steve123 was slain", "Steve", "Steve123", false, false))

        ChatMentions.updateNick("you will be nicked as [MVP+] Alex_1.")
        Assertions.assertEquals("Alex_1", ChatMentions.getNick())

        ChatMentions.updateNick("Your nick has been reset!")
        Assertions.assertEquals("", ChatMentions.getNick())

        ChatMentions.updateNick("You are now nicked as TempNick!")
        ChatMentions.onOutgoing("echo me")
        ChatMentions.resetSession()
        Assertions.assertEquals("", ChatMentions.getNick())
        Assertions.assertFalse(ChatMentions.consumeEcho("TempNick: echo me"))
    }

    @Test
    fun `bedwars practice death block`() {
        Assertions.assertTrue(
            ChatMentions.shouldPing(
                "JuliusNovachrono was hit into the void by ccfr.",
                "JuliusNovachrono",
                false,
            )
        )
        Assertions.assertTrue(
            ChatMentions.shouldPing(
                "JuliusNovachrono now has 1 life",
                "JuliusNovachrono",
                false,
            )
        )
        Assertions.assertFalse(
            ChatMentions.shouldPing(
                "Respawn in 3 seconds!",
                "JuliusNovachrono",
                false,
            )
        )
    }
}
