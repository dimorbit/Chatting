package org.polyfrost.chatting.test

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.polyfrost.chatting.chat.ChatMentions
import org.polyfrost.chatting.chat.ChatMentions.MessageSource

class ChatMentionsTest {

    @BeforeEach
    fun reset() {
        ChatMentions.syncConnection(null)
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
    fun `suppresses join notices without muting player chat`() {
        Assertions.assertFalse(ChatMentions.shouldPing("Steve has joined the game", "Steve", false))
        Assertions.assertFalse(ChatMentions.shouldPing("[MVP+] Steve joined the lobby!", "Steve", false))
        Assertions.assertFalse(ChatMentions.shouldPing(">>> [MVP++] Steve spooked into the lobby! <<<", "Steve", false))
        Assertions.assertTrue(ChatMentions.shouldPing("Steve was slain by Alex", "Steve", false))
        Assertions.assertTrue(ChatMentions.shouldPing("Steve has joined the game", "Steve", false, true))

        // Player chat mentioning join wording still pings the target player.
        Assertions.assertTrue(
            ChatMentions.shouldPing("Alex: Steve has joined our party every week", "Steve", false)
        )
        Assertions.assertTrue(
            ChatMentions.shouldPing("<Alex> Steve has joined", "Steve", false)
        )
        Assertions.assertTrue(
            ChatMentions.shouldPing("Steve has joined the game", "Steve", "", false, false, MessageSource.PLAYER)
        )
    }

    @Test
    fun `suppresses only local player echoes with expiry and chat commands`() {
        val t0 = 1_000L
        ChatMentions.onOutgoing("hi", t0)

        // Another player's message containing the same text in either word order or delimiter format must not be suppressed.
        Assertions.assertFalse(ChatMentions.consumeEcho("§7[MVP+] §bAlex§f: hi Steve", "Steve", "", t0 + 100L))
        Assertions.assertFalse(ChatMentions.consumeEcho("<Alex> Steve hi", "Steve", "", t0 + 120L))
        Assertions.assertFalse(ChatMentions.consumeEcho("[MVP+] Alex: Steve hi", "Steve", "", t0 + 140L))
        Assertions.assertFalse(ChatMentions.consumeEcho("Alex: <Steve> hi", "Steve", "", t0 + 160L))
        Assertions.assertFalse(ChatMentions.consumeEcho("Alex » Steve: hi", "Steve", "", t0 + 180L))
        Assertions.assertTrue(ChatMentions.consumeEcho("§7[MVP+] §bSteve§f: hi", "Steve", "", t0 + 200L))
        Assertions.assertFalse(ChatMentions.consumeEcho("§7[MVP+] §bSteve§f: hi", "Steve", "", t0 + 300L))

        // Channel labels and bracketed rank/guild tags do not impersonate the local player.
        ChatMentions.onOutgoing("hi Guild", t0)
        Assertions.assertFalse(ChatMentions.consumeEcho("Guild > Alex: hi Guild", "Guild", "", t0 + 50L))
        Assertions.assertTrue(ChatMentions.consumeEcho("Guild > Guild: hi Guild", "Guild", "", t0 + 60L))

        ChatMentions.onOutgoing("hi MVP", t0)
        Assertions.assertFalse(ChatMentions.consumeEcho("[MVP+] Alex [GM]: hi MVP", "MVP", "", t0 + 50L))
        Assertions.assertTrue(ChatMentions.consumeEcho("[MVP+] MVP: hi MVP", "MVP", "", t0 + 60L))

        // Overlapping queued payloads match the exact message body rather than a shorter prefix.
        ChatMentions.onOutgoing("hi", t0)
        ChatMentions.onOutgoing("hi there", t0 + 10L)
        Assertions.assertTrue(ChatMentions.consumeEcho("[MVP+] Steve: hi there", "Steve", "", t0 + 50L))
        Assertions.assertTrue(ChatMentions.consumeEcho("<Steve> hi", "Steve", "", t0 + 60L))

        // Expired pending echoes do not suppress later messages.
        ChatMentions.onOutgoing("old message", t0)
        Assertions.assertFalse(ChatMentions.consumeEcho("Steve: old message", "Steve", "", t0 + 10_000L))

        // Built-in chat tab commands extract the message payload while non-chat commands are ignored.
        ChatMentions.onOutgoing("/pc hello party", t0)
        ChatMentions.onOutgoing("/gc hello guild", t0 + 10L)
        ChatMentions.onOutgoing("/hub", t0 + 20L)
        Assertions.assertTrue(ChatMentions.consumeEcho("Party > [MVP+] Steve: hello party", "Steve", "", t0 + 50L))
        Assertions.assertTrue(ChatMentions.consumeEcho("Guild > [MVP+] Steve [GM]: hello guild", "Steve", "", t0 + 60L))
        Assertions.assertFalse(ChatMentions.consumeEcho("Steve: /hub", "Steve", "", t0 + 70L))

        // Whisper commands suppress only outgoing "To ..." echoes, not incoming "From ..." mentions.
        ChatMentions.onOutgoing("/r hey Steve", t0)
        Assertions.assertFalse(ChatMentions.consumeEcho("From [VIP] Alex: hey Steve", "Steve", "", t0 + 50L))
        Assertions.assertTrue(ChatMentions.consumeEcho("To [VIP] Alex: hey Steve", "Steve", "", t0 + 60L))

        // Nicked echoes match the tracked nick in the sender prefix.
        ChatMentions.onOutgoing("nicked hello", t0)
        Assertions.assertTrue(ChatMentions.consumeEcho("[VIP] Disguise99: nicked hello", "Steve", "Disguise99", t0 + 50L))
    }

    @Test
    fun `preserves sends on a new connection and resets across connections`() {
        val conn1 = Any()
        val conn2 = Any()

        ChatMentions.syncConnection(conn1)
        ChatMentions.updateNick("You are now nicked as FirstNick!")
        ChatMentions.onOutgoing("first hi", 1_000L)

        // Switching to a new connection before sending clears old state and preserves the new send.
        ChatMentions.syncConnection(conn2)
        Assertions.assertEquals("", ChatMentions.getNick())
        ChatMentions.onOutgoing("second hi", 2_000L)

        // Receiving on the same new connection keeps the pending echo intact.
        ChatMentions.syncConnection(conn2)
        Assertions.assertTrue(ChatMentions.consumeEcho("Steve: second hi", "Steve", "", 2_100L))
    }

    @Test
    fun `resolves presets and legacy sound ids`() {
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

        // Older config values using 1.8.9 sound IDs remain supported.
        Assertions.assertEquals("random.orb", ChatMentions.resolveSound("random.orb", "", true))
        Assertions.assertEquals("minecraft:entity.experience_orb.pickup", ChatMentions.resolveSound("random.orb", "", false))
        Assertions.assertEquals("mypack:ping", ChatMentions.resolveSound("Experience Orb", "  mypack:ping  ", true))
        Assertions.assertEquals("none", ChatMentions.resolveSound("Experience Orb", "none", false))

        // Legacy sound ID splitting preserves 1-character namespaces and rejects malformed IDs.
        Assertions.assertArrayEquals(arrayOf("a", "ping"), ChatMentions.splitLegacySoundId("a:ping"))
        Assertions.assertArrayEquals(arrayOf("minecraft", "random.orb"), ChatMentions.splitLegacySoundId("random.orb"))
        Assertions.assertNull(ChatMentions.splitLegacySoundId(":ping"))
        Assertions.assertNull(ChatMentions.splitLegacySoundId("pack:"))
        Assertions.assertNull(ChatMentions.splitLegacySoundId("a:b:c"))
        Assertions.assertNull(ChatMentions.splitLegacySoundId("bad sound"))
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
    fun `matches hypixel nick and ignores player chat spoofing`() {
        ChatMentions.updateNick("You are now nicked as Steve123!")
        Assertions.assertEquals("Steve123", ChatMentions.getNick())
        Assertions.assertTrue(ChatMentions.shouldPing("Steve123 was slain", "Alex", ChatMentions.getNick(), false, false))

        // Player chat cannot replace or reset the tracked nick.
        ChatMentions.updateNick("Bob: You are now nicked as FakeNick!")
        Assertions.assertEquals("Steve123", ChatMentions.getNick())
        ChatMentions.updateNick("Bob: Your nick has been reset!")
        Assertions.assertEquals("Steve123", ChatMentions.getNick())
        ChatMentions.updateNick("<Bob> you will be nicked as FakeNick.")
        Assertions.assertEquals("Steve123", ChatMentions.getNick())
        ChatMentions.updateNick("You are now nicked as FakeNick!", MessageSource.PLAYER)
        Assertions.assertEquals("Steve123", ChatMentions.getNick())

        ChatMentions.updateNick("When you join a game, you will be nicked as [MVP+] Disguise_1.")
        Assertions.assertEquals("Disguise_1", ChatMentions.getNick())

        ChatMentions.updateNick("Your nick has been reset!")
        Assertions.assertEquals("", ChatMentions.getNick())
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
