package nl.tufein.openconnect.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.formats.Formats
import nl.tufein.openconnect.core.watch.HrZoneCalc
import nl.tufein.openconnect.core.watch.InMemoryWatchSource
import nl.tufein.openconnect.core.watch.WatchHeartProfile
import nl.tufein.openconnect.core.watch.ble.GarminCrc
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * v1.64.0 (B10): a sync hands the heart-rate settings of the newest activity file to the app, which keeps them for the
 * Zones tab. The activity file is Cercis's own export with a `zones_target` message added, as a Garmin watch writes one.
 */
class WatchHeartProfileSyncTest {
    private val start = Instant.parse("2026-11-29T07:30:00Z")
    private val repo = InMemoryRepository()
    private val forerunner = WatchInfo("usb-1", "Forerunner 265")

    /** A 20-minute run exported as FIT, with a `zones_target` (maximum, threshold, way of working out) added at the end. */
    private fun runFile(maxHr: Int, thresholdHr: Int, calc: Int): ByteArray {
        val track = (0 until 20).map { TrackPoint(time = start.plusSeconds(60L * it), hr = 140 + it) }
        val run = Activity(id = "import:1", sport = Sport.RUNNING, startTime = start, durationS = 1_140.0, distanceM = 4_000.0, track = track)
        val file = Formats.export(run, "fit").bytes
        val extra = ByteArrayOutputStream().apply {
            // definition on local message 9: zones_target (7) little endian with fields 1, 2 (uint8) and 5 (enum)
            write(byteArrayOf(0x49, 0, 0, 7, 0, 3, 1, 1, 2, 2, 1, 2, 5, 1, 0))
            write(byteArrayOf(9, maxHr.toByte(), thresholdHr.toByte(), calc.toByte()))
        }.toByteArray()
        val header = file[0].toInt() and 0xFF
        val size = ByteBuffer.wrap(file, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val out = file.copyOfRange(0, header + size) + extra + ByteArray(2)
        ByteBuffer.wrap(out, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(size + extra.size)
        // a FIT file has the same checksum as Garmin's Bluetooth messages
        val headerCrc = GarminCrc.compute(out, 0, 12)
        out[12] = headerCrc.toByte()
        out[13] = (headerCrc shr 8).toByte()
        val crc = GarminCrc.compute(out, 0, out.size - 2)
        out[out.size - 2] = crc.toByte()
        out[out.size - 1] = (crc shr 8).toByte()
        return out
    }

    private fun controller(files: Map<String, ByteArray>, onHeartProfile: (WatchHeartProfile) -> Unit) = WatchController(
        repo = repo,
        usb = FakeUsb(listOf(forerunner)) { OpenedWatch(InMemoryWatchSource("Forerunner 265", files)) {} },
        ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined),
        io = Dispatchers.Unconfined,
        zone = { ZoneOffset.UTC },
        onHeartProfile = onHeartProfile,
    )

    @Test
    fun `a sync passes on what the watch wrote into the run, once, and the run is stored as before`() {
        val got = ArrayList<WatchHeartProfile>()
        val c = controller(mapOf("Activity/A.FIT" to runFile(maxHr = 186, thresholdHr = 171, calc = 1))) { got += it }
        c.syncUsb(forerunner)

        assertIs<SyncStatus.Done>(c.state.value.sync)
        assertEquals(1, repo.listActivities().size)
        assertEquals(
            listOf(WatchHeartProfile(maxHr = 186, thresholdHr = 171, calc = HrZoneCalc.PERCENT_MAX_HR, from = start, device = "Forerunner 265")),
            got,
        )

        c.syncUsb(forerunner)
        assertEquals(1, got.size, "a second sync reads nothing new, so there is nothing to pass on")
    }

    @Test
    fun `a listener that fails costs the sync nothing, and a run without settings passes nothing`() {
        val failing = controller(mapOf("Activity/A.FIT" to runFile(maxHr = 186, thresholdHr = 171, calc = 2))) { error("the settings could not be written") }
        failing.syncUsb(forerunner)
        assertIs<SyncStatus.Done>(failing.state.value.sync)
        assertEquals(1, repo.listActivities().size)

        val got = ArrayList<WatchHeartProfile>()
        val plain = Activity(id = "import:2", sport = Sport.RUNNING, startTime = start.plusSeconds(86_400), durationS = 600.0, distanceM = 2_000.0)
        val c = controller(mapOf("Activity/B.FIT" to Formats.export(plain, "fit").bytes)) { got += it }
        c.syncUsb(forerunner)
        assertIs<SyncStatus.Done>(c.state.value.sync)
        assertTrue(got.isEmpty(), "Cercis's own export holds no settings of a watch")
    }
}
