// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch

import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.TestData
import nl.tufein.openconnect.core.formats.Fit
import nl.tufein.openconnect.core.formats.Formats
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * v1.64.0 (B10): a Garmin watch writes its heart-rate settings into every activity file (`zones_target`, `user_profile`,
 * `time_in_zone`). Cercis's own export has none of those messages, so these tests add them to an exported file the way a
 * watch would and read them back.
 */
class WatchHeartProfileTest {
    private val start = Instant.parse("2026-11-29T07:30:00Z")

    /** An exported run with [extra] FIT records added at the end of its data; the data size and both CRCs are put right. */
    private fun runWith(extra: ByteArray, at: Instant = start, id: String = "garmin:1001"): ByteArray {
        val file = Formats.export(TestData.activity(id = id, start = at), "fit").bytes
        val header = file[0].toInt() and 0xFF
        val size = ByteBuffer.wrap(file, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val out = file.copyOfRange(0, header + size) + extra + ByteArray(2)
        ByteBuffer.wrap(out, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(size + extra.size)
        val headerCrc = Fit.crc16(out, 0, 12)
        out[12] = headerCrc.toByte()
        out[13] = (headerCrc shr 8).toByte()
        val crc = Fit.crc16(out, 0, out.size - 2)
        out[out.size - 2] = crc.toByte()
        out[out.size - 1] = (crc shr 8).toByte()
        return out
    }

    private val enum = 0x00
    private val uint8 = 0x02
    private val uint16 = 0x84

    /** A definition and one data message of [global] on local message 9; each field is (number, base type, value), little endian. */
    private fun message(global: Int, vararg fields: Triple<Int, Int, Long>): ByteArray {
        fun size(base: Int) = if (base == uint16) 2 else 1
        val b = ByteArrayOutputStream()
        b.write(0x40 or 9)
        b.write(0)
        b.write(0)
        b.write(global and 0xFF)
        b.write(global shr 8)
        b.write(fields.size)
        for ((num, base, _) in fields) {
            b.write(num)
            b.write(size(base))
            b.write(base)
        }
        b.write(9)
        for ((_, base, value) in fields) repeat(size(base)) { i -> b.write(((value shr (8 * i)) and 0xFF).toInt()) }
        return b.toByteArray()
    }

    private fun f(num: Int, base: Int, value: Long) = Triple(num, base, value)

    @Test
    fun `the zones' maximum, the threshold, the resting heart rate and how the zones are worked out come from the file`() {
        val file = runWith(
            message(7, f(1, uint8, 186), f(2, uint8, 171), f(5, enum, 1)) +
                message(3, f(8, uint8, 47), f(11, uint8, 190)),
        )
        assertEquals(
            WatchHeartProfile(maxHr = 186, thresholdHr = 171, restingHr = 47, calc = HrZoneCalc.PERCENT_MAX_HR, from = start, device = "fenix 8"),
            WatchHeartProfiles.read(file, start, "fenix 8"),
            "the zones' own maximum wins over the profile's default",
        )
    }

    @Test
    fun `without the zones the session's time in zones gives them, not a lap's, and then the profile's default`() {
        val lapAndSession = runWith(
            message(216, f(0, uint16, 19), f(11, uint8, 170)) +
                message(216, f(0, uint16, 18), f(10, enum, 2), f(11, uint8, 183), f(12, uint8, 49), f(13, uint8, 165)),
        )
        assertEquals(
            WatchHeartProfile(maxHr = 183, thresholdHr = 165, restingHr = 49, calc = HrZoneCalc.PERCENT_HRR, from = start),
            WatchHeartProfiles.read(lapAndSession, start),
        )

        val profileOnly = runWith(message(3, f(8, uint8, 52), f(11, uint8, 188)))
        assertEquals(WatchHeartProfile(maxHr = 188, restingHr = 52, from = start), WatchHeartProfiles.read(profileOnly, start, " "))
    }

    @Test
    fun `values no heart has are left out, and without a believable maximum there is no profile`() {
        // 0xFF is FIT's "no value" for a uint8; 250 is past what Cercis takes as a maximum
        assertNull(WatchHeartProfiles.read(runWith(message(7, f(1, uint8, 0xFF)) + message(3, f(11, uint8, 250))), start))
        assertNull(WatchHeartProfiles.read(Formats.export(TestData.activity(), "fit").bytes, start), "Cercis's own export has no settings")

        val odd = WatchHeartProfiles.read(
            runWith(message(7, f(1, uint8, 40), f(2, uint8, 200), f(5, enum, 9)) + message(3, f(8, uint8, 10), f(11, uint8, 191))),
            start,
        )
        assertEquals(WatchHeartProfile(maxHr = 191, from = start), odd, "a maximum of 40, a threshold above the maximum, a resting 10 and an unknown way are dropped")
    }

    @Test
    fun `the newer activity's profile wins, whichever comes first`() {
        val older = WatchHeartProfile(maxHr = 186, from = start)
        val newer = WatchHeartProfile(maxHr = 184, from = start.plusSeconds(86_400))
        assertEquals(newer, WatchHeartProfiles.newer(older, newer))
        assertEquals(newer, WatchHeartProfiles.newer(newer, older))
        assertEquals(older, WatchHeartProfiles.newer(null, older))
        assertEquals(older, WatchHeartProfiles.newer(older, null))
        assertNull(WatchHeartProfiles.newer(null, null))
    }

    @Test
    fun `the settings line reads back the same, and a damaged one gives nothing`() {
        val full = WatchHeartProfile(186, 171, 47, HrZoneCalc.PERCENT_LTHR, Instant.parse("2026-11-29T07:30:00.250Z"), "fenix 8 | Pro")
        assertEquals(full, WatchHeartProfiles.decode(WatchHeartProfiles.encode(full)))
        val bare = WatchHeartProfile(maxHr = 190, from = start)
        assertEquals(bare, WatchHeartProfiles.decode(WatchHeartProfiles.encode(bare)))
        assertEquals("1|190||||${start.toEpochMilli()}|", WatchHeartProfiles.encode(bare))

        for (bad in listOf(null, "", "2|186||||1|", "1|40||||1|", "1|186||||soon|", "1|186|||")) {
            assertNull(WatchHeartProfiles.decode(bad), "$bad")
        }
        assertEquals(WatchHeartProfile(maxHr = 186, from = Instant.ofEpochMilli(1)), WatchHeartProfiles.decode("1|186|250|5|NOPE|1| "))
    }

    @Test
    fun `a watch sync reports the profile of the newest activity it read, and nothing when it read none`() {
        val day1 = Instant.parse("2026-11-28T07:00:00Z")
        val day2 = Instant.parse("2026-11-29T07:00:00Z")
        val source = InMemoryWatchSource(
            "Garmin",
            mapOf(
                // the sync reads A before B, so the newer run comes first: the order of the files must not matter
                "Activity/A.FIT" to runWith(message(7, f(1, uint8, 184)), day2, id = "garmin:2"),
                "Activity/B.FIT" to runWith(message(7, f(1, uint8, 186)), day1, id = "garmin:1"),
            ),
        )
        val repo = InMemoryRepository()
        val report = WatchSyncService(ZoneOffset.UTC).sync(source, repo)
        assertEquals(2, report.activitiesAdded)
        assertEquals(WatchHeartProfile(maxHr = 184, from = day2, device = "Garmin"), report.heartProfile)

        assertNull(WatchSyncService(ZoneOffset.UTC).sync(source, repo).heartProfile, "files already read are not read again")
    }
}
