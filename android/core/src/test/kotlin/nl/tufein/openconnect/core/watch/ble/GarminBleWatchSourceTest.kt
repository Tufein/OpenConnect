// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.WatchFileInfo
import nl.tufein.openconnect.core.watch.WatchFolder
import nl.tufein.openconnect.core.watch.WatchSyncService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GarminBleWatchSourceTest {
    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val scheduler = ExecutorScheduler()
    private val watches = ArrayList<FakeGarminWatch>()

    @AfterTest
    fun stop() {
        watches.forEach { it.shutdown() }
        scheduler.shutdown()
    }

    private fun bytes(path: String): ByteArray =
        checkNotNull(GarminBleWatchSourceTest::class.java.getResourceAsStream(path)) { "missing $path" }.readBytes()

    private val watchFiles = mapOf(
        10 to (GarminFileType.MONITOR to bytes("/watch/monitoring.fit")),
        11 to (GarminFileType.SLEEP to bytes("/watch/sleep.fit")),
        12 to (GarminFileType.HSA to bytes("/watch/hsa.fit")),
        13 to (GarminFileType.ACTIVITY to bytes("/fixtures/python-run.fit")),
        14 to (GarminFileType.METRICS to byteArrayOf(1, 2, 3)), // not something we read
    )

    /** A fresh connection to the same watch, as each sync makes. */
    private fun connect(downloads: MutableList<Int>, archive: Boolean = false): GarminBleWatchSource {
        val watch = FakeGarminWatch(watchFiles, chunkSize = 400)
        watches += watch
        val session = GarminBleSession(watch.pipe, PhoneIdentity("p", "m", "d"), scheduler)
        watch.phone = session
        session.start()
        val info = session.awaitReady(5_000)
        val access = session.asFileAccess()
        return GarminBleWatchSource(
            object : GarminFileAccess {
                override fun listDirectory() = access.listDirectory()
                override fun download(index: Int): ByteArray = access.download(index).also { downloads += index }
                override fun archive(index: Int) = access.archive(index)
            },
            info.deviceName,
            archiveAfterRead = archive,
        )
    }

    @Test
    fun `with archiving on, the files that were stored are marked as synced on the watch`() {
        val report = WatchSyncService(amsterdam).sync(connect(ArrayList(), archive = true), InMemoryRepository())
        assertEquals(4, report.archived)
        assertEquals(setOf(10, 11, 12, 13), watches.last().archived.toSet())
    }

    @Test
    fun `a refused mark is skipped, a lost link stops the marking`() {
        fun files(vararg handles: Long) = handles.map { WatchFileInfo(WatchFolder.MONITOR, "f$it.fit", 10, it) }
        fun source(fail: (Int) -> GarminBleException.Reason?, marked: MutableList<Int>) = GarminBleWatchSource(
            object : GarminFileAccess {
                override fun listDirectory() = emptyList<GarminDirectoryEntry>()
                override fun download(index: Int) = ByteArray(0)
                override fun archive(index: Int) {
                    fail(index)?.let { throw GarminBleException(it, "x") }
                    marked += index
                }
            },
            "w", archiveAfterRead = true,
        )
        val refused = ArrayList<Int>()
        assertEquals(2, source({ if (it == 2) GarminBleException.Reason.REFUSED else null }, refused).archive(files(1, 2, 3)))
        assertEquals(listOf(1, 3), refused)
        val lost = ArrayList<Int>()
        assertEquals(1, source({ if (it == 2) GarminBleException.Reason.TIMEOUT else null }, lost).archive(files(1, 2, 3)))
        assertEquals(listOf(1), lost)
    }

    @Test
    fun `with archiving off, nothing is marked on the watch`() {
        val report = WatchSyncService(amsterdam).sync(connect(ArrayList()), InMemoryRepository())
        assertEquals(0, report.archived)
        assertTrue(watches.last().archived.isEmpty())
    }

    /** v2.0.0-rc.3: a sync through the open notification connection hands a stuck watch over, so the link is made again. */
    @Test
    fun `a stalled directory ends the shared connection, a refused one does not`() {
        var stalls = 0
        fun access(reason: GarminBleException.Reason?) = object : GarminFileAccess {
            override fun listDirectory(): List<GarminDirectoryEntry> {
                reason?.let { throw GarminBleException(it, "File 0 stopped arriving") }
                return emptyList()
            }
            override fun download(index: Int) = ByteArray(0)
        }
        val stuck = access(GarminBleException.Reason.TIMEOUT).restartOnStall { stalls++ }
        val e = assertFailsWith<GarminBleException> { stuck.listDirectory() }
        assertEquals(GarminBleException.Reason.TIMEOUT, e.reason) // the sync still hears the honest error
        assertEquals(1, stalls)
        // a link that already ended is handed over too; ending it twice is a no-op on the session
        val lost = access(GarminBleException.Reason.DISCONNECTED).restartOnStall { stalls++ }
        assertFailsWith<GarminBleException> { lost.listDirectory() }
        assertEquals(2, stalls)
        // the watch answered with a refusal: it is not stuck, the connection stays
        val refused = access(GarminBleException.Reason.REFUSED).restartOnStall { stalls++ }
        assertFailsWith<GarminBleException> { refused.listDirectory() }
        assertEquals(2, stalls)
        // a healthy directory passes through untouched
        assertEquals(emptyList(), access(null).restartOnStall { stalls++ }.listDirectory())
        assertEquals(2, stalls)
    }

    @Test
    fun `a stalled file download does not end the shared connection`() {
        var stalls = 0
        val files = object : GarminFileAccess {
            override fun listDirectory() = emptyList<GarminDirectoryEntry>()
            override fun download(index: Int): ByteArray =
                throw GarminBleException(GarminBleException.Reason.TIMEOUT, "File $index stopped arriving")
        }.restartOnStall { stalls++ }
        assertFailsWith<GarminBleException> { files.download(3) }
        assertEquals(0, stalls) // the sync service carries on with the next file; only a stalled directory ends the link
    }

    @Test
    fun `the wrapper leaves reads and marks to the connection`() {
        val seen = ArrayList<String>()
        val files = object : GarminFileAccess {
            override fun listDirectory() = emptyList<GarminDirectoryEntry>().also { seen += "list" }
            override fun download(index: Int) = ByteArray(index).also { seen += "download$index" }
            override fun archive(index: Int) { seen += "archive$index" }
        }.restartOnStall { seen += "stall" }
        files.listDirectory()
        assertEquals(2, files.download(2).size)
        files.archive(3)
        assertEquals(listOf("list", "download2", "archive3"), seen)
    }

    @Test
    fun `files get stable names in the folders the sync service knows`() {
        val entry = GarminDirectoryEntry(1234, 128, 32, 1, 0, 0, 10, Instant.parse("2026-11-13T06:00:00Z"))
        assertEquals("MONITOR_2026-11-13_06-00-00_1234.fit", GarminBleWatchSource.fileName(entry))
        assertEquals(WatchFolder.MONITOR, GarminBleWatchSource.folderOf(entry.fileType))
        assertEquals("FILE_128_99_7.fit", GarminBleWatchSource.fileName(entry.copy(index = 7, subType = 99, date = null)))
    }

    @Test
    fun `a bluetooth sync fills the days, the night and the activity, and the next one downloads nothing old`() {
        val repo = InMemoryRepository()
        val first = ArrayList<Int>()
        val report = WatchSyncService(amsterdam).sync(connect(first), repo)

        assertTrue(report.errors.isEmpty(), report.errors.toString())
        assertEquals(4, report.filesFound) // the metrics file is not one we read
        assertEquals(4, report.filesRead)
        assertEquals(1, report.activitiesAdded)
        assertEquals(1, report.nightsUpdated)
        assertEquals(setOf(10, 11, 12, 13), first.toSet())
        val day = repo.listDaily(LocalDate.parse("2026-06-10"), LocalDate.parse("2026-06-10")).single()
        assertEquals(10_200, day.steps)
        assertEquals("fenix 8", repo.listActivities().single().deviceName)

        val second = ArrayList<Int>()
        val again = WatchSyncService(amsterdam).sync(connect(second), repo)
        assertEquals(4, again.filesSkipped)
        assertTrue(second.isEmpty(), "nothing is downloaded twice: $second")
    }
}
