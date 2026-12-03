// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.45.0 (B6): the watch's music controls work the phone's player, and the watch's music screen shows what plays.
 * Byte layouts from Gadgetbridge's music messages; on a real fenix 8 this is not confirmed yet.
 */
class GarminMusicTest {
    private val scheduler = ExecutorScheduler()
    private val watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    /** A pretend player: remembers every command and lets the test say what plays. */
    private class ListPlayer(private val answer: Boolean = true) : PhoneMusic {
        val commands = CopyOnWriteArrayList<MusicCommand>()
        var listener: ((NowPlaying) -> Unit)? = null
        var closed = false
        var first: NowPlaying = NowPlaying.NOTHING

        override fun perform(command: MusicCommand): Boolean {
            commands += command
            return answer
        }

        override fun watch(onChange: (NowPlaying) -> Unit): AutoCloseable {
            listener = onChange
            onChange(first)
            return AutoCloseable { closed = true }
        }
    }

    private fun connect(player: PhoneMusic?): GarminBleSession {
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-29T12:00:00Z") }, zone = { ZoneId.of("Europe/Brussels") }, log = { log += it },
        )
        session.music = player
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        settle()
        return session
    }

    private fun settle() {
        watch.drain()
        Thread.sleep(80)
        watch.drain()
    }

    private fun answersTo(type: Int) = watch.fromPhone.filter { it.type == GfdiType.RESPONSE && it.reader().short() == type }

    private fun updates() = watch.fromPhone.filter { it.type == GfdiType.MUSIC_CONTROL_ENTITY_UPDATE }

    /** The (entity, attribute) to text pairs in one entity update, read back the way Gadgetbridge parses one. */
    private fun fields(message: GfdiMessage): Map<Pair<Int, Int>, String> {
        val p = message.payload
        val out = LinkedHashMap<Pair<Int, Int>, String>()
        var i = 0
        while (i < p.size) {
            val len = p[i].toInt() and 0xFF
            val entity = p[i + 1].toInt()
            val attribute = p[i + 2].toInt()
            assertEquals(0, p[i + 3].toInt(), "the unknown byte stays 0")
            out[entity to attribute] = String(p, i + 4, len - 3, Charsets.UTF_8)
            i += 1 + len
        }
        return out
    }

    @Test
    fun `the command numbers are Gadgetbridge's order and never move`() {
        assertEquals(
            listOf("TOGGLE_PLAY_PAUSE", "NEXT", "PREVIOUS", "VOLUME_UP", "VOLUME_DOWN", "PLAY", "PAUSE", "SKIP_FORWARD", "SKIP_BACKWARD"),
            MusicCommand.entries.map { it.name },
        )
        val capabilities = GarminMusic.capabilities()
        assertEquals(GfdiType.RESPONSE, capabilities.type)
        assertContentEquals(
            byteArrayOf(0xB2.toByte(), 0x13, GfdiStatus.ACK.toByte(), 9, 0, 1, 2, 3, 4, 5, 6, 7, 8),
            capabilities.payload,
            "5042 little-endian, ACK, the count and every command",
        )
        assertEquals(MusicCommand.NEXT, GarminMusic.command(GfdiMessage.build(GfdiType.MUSIC_CONTROL) { byte(1) }))
        assertNull(GarminMusic.command(GfdiMessage.build(GfdiType.MUSIC_CONTROL) { byte(42) }))
        assertNull(GarminMusic.command(GfdiMessage.build(GfdiType.MUSIC_CONTROL) {}))
    }

    @Test
    fun `without music the watch hears what it always heard`() {
        val session = connect(null)
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL_CAPABILITIES) { byte(0) })
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL) { byte(0) })
        settle()
        assertEquals(listOf(GfdiStatus.ACK, 0), answersTo(GfdiType.MUSIC_CONTROL_CAPABILITIES).single().payload.drop(2).map { it.toInt() })
        assertEquals(GfdiStatus.UNSUPPORTED, answersTo(GfdiType.MUSIC_CONTROL).single().payload[2].toInt())
        assertTrue(updates().isEmpty(), "nothing about music goes to the watch")
        session.close()
    }

    @Test
    fun `a command from the watch reaches the player after its acknowledgement`() {
        val player = ListPlayer()
        val session = connect(player)
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL_CAPABILITIES) { byte(0) })
        settle()
        assertEquals(listOf(GfdiStatus.ACK, 9, 0, 1, 2, 3, 4, 5, 6, 7, 8), answersTo(GfdiType.MUSIC_CONTROL_CAPABILITIES).single().payload.drop(2).map { it.toInt() })

        for (n in listOf(0, 1, 2, 3, 4)) watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL) { byte(n) })
        settle()
        assertEquals(
            listOf(MusicCommand.TOGGLE_PLAY_PAUSE, MusicCommand.NEXT, MusicCommand.PREVIOUS, MusicCommand.VOLUME_UP, MusicCommand.VOLUME_DOWN),
            player.commands.toList(),
        )
        assertEquals(List(5) { GfdiStatus.ACK }, answersTo(GfdiType.MUSIC_CONTROL).map { it.payload[2].toInt() })
        assertTrue(log.any { it == "watch music: next" }, "the card's log names the command")

        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL) { byte(42) })
        settle()
        assertEquals(5, player.commands.size, "an unknown number does nothing on the phone")
        assertEquals(GfdiStatus.UNSUPPORTED, answersTo(GfdiType.MUSIC_CONTROL).last().payload[2].toInt())
        session.close()
    }

    @Test
    fun `the watch learns what plays, and only what changed after that`() {
        val player = ListPlayer()
        player.first = NowPlaying("Blue Monday", "New Order", "Power, Corruption & Lies", 448, playing = true, positionSec = 12.5, volumePercent = 40)
        val session = connect(player)

        val first = fields(updates().single())
        assertEquals("Blue Monday", first[2 to 2])
        assertEquals("New Order", first[2 to 0])
        assertEquals("Power, Corruption & Lies", first[2 to 1])
        assertEquals("448", first[2 to 3])
        assertEquals("1,1.0,12.500", first[0 to 1])
        assertEquals("0.40", first[0 to 2])

        player.listener!!(player.first)
        settle()
        assertEquals(1, updates().size, "the same thing again sends nothing")

        player.listener!!(player.first.copy(positionSec = 80.0))
        settle()
        assertEquals(1, updates().size, "the clock ticking on while it plays sends nothing; the watch counts itself")

        player.listener!!(player.first.copy(playing = false, positionSec = 81.0))
        settle()
        assertEquals(mapOf((0 to 1) to "0,0.0,81.000"), fields(updates().last()), "pausing sends only the playback line")

        player.listener!!(player.first.copy(playing = false, positionSec = 81.0, volumePercent = 55))
        settle()
        assertEquals(mapOf((0 to 2) to "0.55"), fields(updates().last()), "a volume change sends only the volume")

        player.listener!!(NowPlaying("Temptation", "New Order", null, 419, playing = true, positionSec = 0.0, volumePercent = 55))
        settle()
        val next = fields(updates().last())
        assertEquals("Temptation", next[2 to 2])
        assertEquals("", next[2 to 1], "an unknown album is sent empty, so the old one does not linger")
        assertEquals("1,1.0,0.000", next[0 to 1])
        assertFalse(next.containsKey(0 to 2))

        assertTrue(log.none { "Blue Monday" in it || "Temptation" in it || "New Order" in it }, "titles never go in the log")
        assertTrue(log.any { it == "music on the phone: playing" })
        session.close()
        assertTrue(player.closed, "the session stops following the player when it ends")
    }

    @Test
    fun `the watch learns the name of the player, once, and an empty one when it goes away`() {
        val player = ListPlayer()
        player.first = NowPlaying("Blue Monday", "New Order", null, 448, playing = true, positionSec = 1.0, player = "Spotify")
        val session = connect(player)

        val first = fields(updates().single())
        assertEquals("Spotify", first[0 to 0], "entity player, attribute name")
        assertEquals("Blue Monday", first[2 to 2])

        player.listener!!(player.first.copy(positionSec = 30.0))
        settle()
        assertEquals(1, updates().size, "the same player again sends nothing")

        val temptation = player.first.copy(title = "Temptation", positionSec = 0.0)
        player.listener!!(temptation)
        settle()
        assertFalse(fields(updates().last()).containsKey(0 to 0), "a new track on the same player does not send the name again")

        player.listener!!(temptation.copy(player = "Poweramp"))
        settle()
        assertEquals(mapOf((0 to 0) to "Poweramp"), fields(updates().last()), "another app sends only its name")

        player.listener!!(NowPlaying.NOTHING)
        settle()
        assertEquals("", fields(updates().last())[0 to 0], "no player any more: the old name must not linger")
        assertTrue(log.none { "Spotify" in it || "Poweramp" in it }, "the name never goes in the log")
        session.close()
    }

    @Test
    fun `a player without a known name sends no name at all`() {
        val player = ListPlayer()
        player.first = NowPlaying("Blue Monday", "New Order", null, 448, playing = true)
        val session = connect(player)
        assertFalse(fields(updates().single()).containsKey(0 to 0))
        session.close()
    }

    @Test
    fun `the name of the player is cut like any other text`() {
        val long = "é".repeat(100)
        val message = GarminMusic.update(NowPlaying("x", player = long), null)!!
        val name = fields(message)[0 to 0]!!
        assertTrue(name.toByteArray(Charsets.UTF_8).size <= GarminMusic.MAX_TEXT_BYTES)
        assertTrue(name.all { it == 'é' }, "no character is split")
    }

    @Test
    fun `asking for the capabilities again gets the whole picture again`() {
        val player = ListPlayer()
        player.first = NowPlaying("Song", "Band", "Record", 200, playing = true, positionSec = 3.0, volumePercent = 50)
        val session = connect(player)
        assertEquals(1, updates().size)
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL_CAPABILITIES) { byte(0) })
        settle()
        assertEquals(2, updates().size)
        assertEquals(6, fields(updates().last()).size, "track, playback and volume once more")
        session.close()
    }

    @Test
    fun `music switched on while the connection is up works without a new connection`() {
        val session = connect(null)
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL_CAPABILITIES) { byte(0) })
        settle()
        assertEquals(
            listOf(GfdiStatus.ACK, 0),
            answersTo(GfdiType.MUSIC_CONTROL_CAPABILITIES).last().payload.drop(2).map { it.toInt() },
        )

        val player = ListPlayer()
        player.first = NowPlaying("Song", "Band", "Record", 200, playing = true, positionSec = 3.0, volumePercent = 50)
        session.switchMusic(player)
        settle()
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL_CAPABILITIES) { byte(0) })
        settle()
        assertEquals(
            listOf(GfdiStatus.ACK, 9, 0, 1, 2, 3, 4, 5, 6, 7, 8),
            answersTo(GfdiType.MUSIC_CONTROL_CAPABILITIES).last().payload.drop(2).map { it.toInt() },
        )
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL) { byte(1) })
        settle()
        assertEquals(listOf(MusicCommand.NEXT), player.commands)
        session.close()
    }

    @Test
    fun `a player that throws never costs the watch its answer or the link`() {
        val player = object : PhoneMusic {
            override fun perform(command: MusicCommand): Boolean = error("the app had a bad moment")
            override fun watch(onChange: (NowPlaying) -> Unit): AutoCloseable = error("no media sessions")
        }
        val session = connect(player)
        watch.say(GfdiMessage.build(GfdiType.MUSIC_CONTROL) { byte(2) })
        settle()
        assertEquals(GfdiStatus.ACK, answersTo(GfdiType.MUSIC_CONTROL).single().payload[2].toInt())
        assertTrue(log.any { "could not follow" in it })
        assertEquals(80, session.awaitBattery(2_000), "the session still answers afterwards")
        session.close()
    }

    @Test
    fun `long text is cut without splitting a character`() {
        assertEquals(5, GarminMusic.cut("short").size)
        val long = "é".repeat(100) // 200 bytes
        val cut = GarminMusic.cut(long)
        assertEquals(GarminMusic.MAX_TEXT_BYTES, cut.size)
        assertEquals("é".repeat(64), String(cut, Charsets.UTF_8))
        val odd = "a" + "é".repeat(100) // the 128th byte would be half an é
        val cutOdd = GarminMusic.cut(odd)
        assertEquals(127, cutOdd.size)
        assertEquals("a" + "é".repeat(63), String(cutOdd, Charsets.UTF_8))
        val update = GarminMusic.update(NowPlaying(title = long), null)!!
        assertEquals("é".repeat(64), fields(update)[2 to 2], "the length byte and the text agree after the cut")
    }
}
