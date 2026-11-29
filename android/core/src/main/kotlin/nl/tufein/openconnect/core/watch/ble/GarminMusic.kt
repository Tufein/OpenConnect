/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * The byte layouts follow Gadgetbridge's MusicControlCapabilitiesMessage, MusicControlMessage and
 * MusicControlEntityUpdateMessage, and the playback text its GarminSupport.sendMusicState,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 Daniele Gobbetti, José Rebelo and other Gadgetbridge contributors.
 */
package nl.tufein.openconnect.core.watch.ble

import java.util.Locale

/**
 * v1.45.0 (B6): what the watch's music controls can ask the phone. The order is the wire value: the watch sends the
 * position in this list (Gadgetbridge's GarminMusicControlCommand), so never reorder it.
 */
enum class MusicCommand {
    TOGGLE_PLAY_PAUSE,
    NEXT,
    PREVIOUS,
    VOLUME_UP,
    VOLUME_DOWN,
    PLAY,
    PAUSE,
    SKIP_FORWARD,
    SKIP_BACKWARD,
}

/** What plays on the phone, as the watch's music screen shows it. Every field may be unknown. */
data class NowPlaying(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    /** Length of the track in whole seconds. */
    val durationSec: Int? = null,
    val playing: Boolean = false,
    /** Where the track is, in seconds, at the moment this was read. */
    val positionSec: Double = 0.0,
    /** The phone's media volume, 0..100. */
    val volumePercent: Int? = null,
    /** v1.52.0: the name of the app that plays ("Spotify"), as the watch's music screen shows it; null when unknown. */
    val player: String? = null,
) {
    companion object {
        /** Nothing plays (no player, or the switch was turned off): the watch shows an empty, paused screen. */
        val NOTHING = NowPlaying()
    }
}

/**
 * The phone's music player as the watch sees it. The app's version uses Android's media keys and media sessions; the
 * tests use a list. [perform] and [watch] are called on the thread that delivers the watch's packets.
 */
interface PhoneMusic {
    /** Does what the watch asked; false when there was nothing to do it with. Must not block. */
    fun perform(command: MusicCommand): Boolean

    /** Starts telling [onChange] what plays: once at once, then after every change. Close the result to stop. */
    fun watch(onChange: (NowPlaying) -> Unit): AutoCloseable
}

object GarminMusic {
    /** Text the watch shows is cut to this many UTF-8 bytes (Gadgetbridge allows 252; a watch screen shows far less). */
    const val MAX_TEXT_BYTES = 128

    private const val PLAYER = 0
    private const val TRACK = 2
    private const val PLAYER_NAME = 0
    private const val PLAYER_PLAYBACK_INFO = 1
    private const val PLAYER_VOLUME = 2
    private const val TRACK_ARTIST = 0
    private const val TRACK_ALBUM = 1
    private const val TRACK_TITLE = 2
    private const val TRACK_DURATION = 3

    /** The answer to the watch's "which music commands can you do": ACK and every command in [MusicCommand]. */
    fun capabilities(): GfdiMessage = GfdiMessage.response(GfdiType.MUSIC_CONTROL_CAPABILITIES) {
        byte(MusicCommand.entries.size)
        MusicCommand.entries.forEach { byte(it.ordinal) }
    }

    /** The command in a MUSIC_CONTROL message, or null for an empty message or a number this app does not know. */
    fun command(message: GfdiMessage): MusicCommand? =
        message.payload.firstOrNull()?.let { MusicCommand.entries.getOrNull(it.toInt() and 0xFF) }

    /**
     * The entity update that brings the watch from [before] to [now]: the track's four fields when the track changed,
     * the name of the player when it changed (v1.52.0; sent empty when the player went away, so the old name does not
     * linger), the playback line when playing or pausing, a seek while paused or a new track, the volume when it changed.
     * Null when nothing the watch shows changed, so a player that reports the same thing ten times sends it once.
     */
    fun update(now: NowPlaying, before: NowPlaying?): GfdiMessage? {
        val fields = ArrayList<Triple<Int, Int, String>>()
        val trackChanged = before == null || now.title != before.title || now.artist != before.artist ||
            now.album != before.album || now.durationSec != before.durationSec
        if (trackChanged) {
            fields += Triple(TRACK, TRACK_ARTIST, now.artist.orEmpty())
            fields += Triple(TRACK, TRACK_ALBUM, now.album.orEmpty())
            fields += Triple(TRACK, TRACK_TITLE, now.title.orEmpty())
            fields += Triple(TRACK, TRACK_DURATION, (now.durationSec ?: 0).toString())
        }
        if (now.player != before?.player) fields += Triple(PLAYER, PLAYER_NAME, now.player.orEmpty())
        if (trackChanged || before == null || now.playing != before.playing || jumped(now, before)) {
            fields += Triple(PLAYER, PLAYER_PLAYBACK_INFO, playbackInfo(now))
        }
        if (now.volumePercent != null && now.volumePercent != before?.volumePercent) {
            fields += Triple(PLAYER, PLAYER_VOLUME, String.format(Locale.ROOT, "%.2f", now.volumePercent.coerceIn(0, 100) / 100f))
        }
        if (fields.isEmpty()) return null
        return GfdiMessage.build(GfdiType.MUSIC_CONTROL_ENTITY_UPDATE) {
            for ((entity, attribute, text) in fields) {
                val bytes = cut(text)
                byte(bytes.size + 3) // the three bytes that follow, then the text
                byte(entity)
                byte(attribute)
                byte(0) // unknown, always 0 in Gadgetbridge
                bytes(bytes)
            }
        }
    }

    /** "playing,rate,position": `1,1.0,12.500` while playing, `0,0.0,…` while paused, as Gadgetbridge writes it. */
    fun playbackInfo(now: NowPlaying): String =
        String.format(Locale.ROOT, "%d,%.1f,%.3f", if (now.playing) 1 else 0, if (now.playing) 1.0f else 0f, now.positionSec.coerceAtLeast(0.0))

    /**
     * A seek while paused: the position moved more than five seconds although nothing plays. While a track plays the
     * watch moves its own clock on from the last playback line, so a position that only ticks on is not sent again.
     */
    private fun jumped(now: NowPlaying, before: NowPlaying): Boolean =
        !now.playing && kotlin.math.abs(now.positionSec - before.positionSec) > 5.0

    /** [text] as UTF-8, cut to [MAX_TEXT_BYTES] without splitting a character. */
    fun cut(text: String): ByteArray {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= MAX_TEXT_BYTES) return bytes
        var end = MAX_TEXT_BYTES
        // step back over continuation bytes (10xxxxxx) so the cut lands before a character starts
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
        return bytes.copyOf(end)
    }
}
