// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.ble.GarminBleException
import nl.tufein.openconnect.core.watch.ble.GarminFileAccess
import nl.tufein.openconnect.core.watch.ble.GarminFileType
import nl.tufein.openconnect.core.watch.ble.GarminDirectoryEntry
import nl.tufein.openconnect.core.watch.ble.GarminUploadRefusedException
import nl.tufein.openconnect.core.watch.ble.UploadResult
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.54.0 (B15): files (a course, later workouts) from the phone to the watch over Bluetooth. Two layers here: [uploadFiles], which
 * runs a batch through one open connection (one progress bar for the whole batch, what went through before a refusal is
 * kept), and [WatchController.sendFiles], which owns the link (one send at a time, none while a sync or a find-my-watch round
 * has it) and turns every way it can end into a [SendOutcome]. The Bluetooth messages themselves are in the core tests.
 */
class SendFilesTest {
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8 - 47mm", paired = true)

    private fun course(name: String = "Rondje Vondelpark", size: Int = 100) =
        WatchUpload(name, GarminFileType.COURSES, ByteArray(size) { it.toByte() })

    /** A connection whose upload does whatever [onUpload] says, and notes what it was given. */
    private class FakeAccess(val onUpload: (GarminFileType, ByteArray, (Int, Int) -> Unit) -> UploadResult) : GarminFileAccess {
        val seen = ArrayList<Pair<GarminFileType, Int>>()

        override fun listDirectory(): List<GarminDirectoryEntry> = emptyList()

        override fun download(index: Int): ByteArray = ByteArray(0)

        override fun upload(type: GarminFileType, data: ByteArray, onProgress: (sent: Int, total: Int) -> Unit): UploadResult {
            seen += type to data.size
            return onUpload(type, data, onProgress)
        }
    }

    /** An upload that reports every byte as confirmed, in two steps, and says the file went through. */
    private val sendsAll: (GarminFileType, ByteArray, (Int, Int) -> Unit) -> UploadResult = { _, data, progress ->
        progress(data.size / 2, data.size)
        progress(data.size, data.size)
        UploadResult.SENT
    }

    // ---- uploadFiles -------------------------------------------------------------------------------------------------

    @Test
    fun `a batch goes through one file after the other and says which the watch took and which it had`() {
        val access = FakeAccess { _, data, progress ->
            progress(data.size, data.size)
            if (data.size == 50) UploadResult.ALREADY_THERE else UploadResult.SENT
        }
        val report = uploadFiles(access, listOf(course("A", 100), course("B", 50), course("C", 150)))
        assertEquals(listOf("A", "C"), report.sent)
        assertEquals(listOf("B"), report.alreadyThere)
        assertEquals(listOf(100, 50, 150), access.seen.map { it.second }, "in the order given")
    }

    @Test
    fun `the progress is one bar for the whole batch and ends at 100`() {
        val percents = ArrayList<Int>()
        uploadFiles(FakeAccess(sendsAll), listOf(course("A", 100), course("B", 100))) { percents += it }
        assertEquals(0, percents.first(), "starts at nothing")
        assertEquals(100, percents.last())
        assertEquals(percents.sorted(), percents, "never goes back, so the bar does not start over for the second file")
        assertTrue(50 in percents, "the first file ends half way through the batch: $percents")
    }

    @Test
    fun `no files is a report of nothing and no connection use`() {
        val access = FakeAccess(sendsAll)
        assertEquals(UploadReport.NOTHING, uploadFiles(access, emptyList()))
        assertTrue(access.seen.isEmpty())
    }

    @Test
    fun `a refusal ends the batch and keeps what went through before it`() {
        val access = FakeAccess { _, data, progress ->
            if (data.size == 200) throw GarminUploadRefusedException(GarminUploadRefusedException.Why.NO_SPACE, "no room")
            progress(data.size, data.size)
            UploadResult.SENT
        }
        val e = assertFailsWith<WatchUploadException> {
            uploadFiles(access, listOf(course("A", 100), course("B", 200), course("C", 100)))
        }
        assertEquals(WatchUploadException.Why.NO_SPACE, e.why)
        assertEquals(listOf("A"), e.done.sent)
        assertEquals(2, access.seen.size, "the third file is not tried once the second was refused")
    }

    @Test
    fun `every refusal reason keeps its meaning`() {
        val pairs = mapOf(
            GarminUploadRefusedException.Why.NO_SPACE to WatchUploadException.Why.NO_SPACE,
            GarminUploadRefusedException.Why.NOT_SUPPORTED to WatchUploadException.Why.NOT_SUPPORTED,
            GarminUploadRefusedException.Why.NOT_READY to WatchUploadException.Why.NOT_READY,
            GarminUploadRefusedException.Why.REFUSED to WatchUploadException.Why.REFUSED,
        )
        for ((core, app) in pairs) {
            val access = FakeAccess { _, _, _ -> throw GarminUploadRefusedException(core, "no") }
            val e = assertFailsWith<WatchUploadException> { uploadFiles(access, listOf(course())) }
            assertEquals(app, e.why, "for $core")
        }
    }

    @Test
    fun `a link that breaks on the way is lost, not a refusal`() {
        for (reason in listOf(GarminBleException.Reason.TIMEOUT, GarminBleException.Reason.DISCONNECTED, GarminBleException.Reason.CLOSED)) {
            val access = FakeAccess { _, _, _ -> throw GarminBleException(reason, "gone") }
            val e = assertFailsWith<WatchUploadException> { uploadFiles(access, listOf(course())) }
            assertEquals(WatchUploadException.Why.LOST, e.why, "for $reason")
        }
    }

    @Test
    fun `a connection that cannot send files says the watch does not take them`() {
        val noUpload = object : GarminFileAccess {
            override fun listDirectory(): List<GarminDirectoryEntry> = emptyList()

            override fun download(index: Int): ByteArray = ByteArray(0)
        }
        val e = assertFailsWith<WatchUploadException> { uploadFiles(noUpload, listOf(course())) }
        assertEquals(WatchUploadException.Why.NOT_SUPPORTED, e.why)
    }

    // ---- WatchController.sendFiles -----------------------------------------------------------------------------------

    private fun controller(ble: GarminBleLink, remembered: GarminBleWatch? = fenix) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        garminBle = ble, garminMemory = InMemoryGarminWatchMemory(watch = remembered),
    )

    @Test
    fun `no remembered watch is NoWatch and nothing is opened`() = runBlocking {
        val ble = FakeGarminBle(upload = { _, _, _ -> error("must not be called") })
        assertEquals(SendOutcome.NoWatch, controller(ble, remembered = null).sendFiles(listOf(course())))
        assertTrue(ble.uploadOpened.isEmpty())
    }

    @Test
    fun `nothing to send is done at once without a connection`() = runBlocking {
        val ble = FakeGarminBle(upload = { _, _, _ -> error("must not be called") })
        assertEquals(SendOutcome.Done(UploadReport.NOTHING), controller(ble).sendFiles(emptyList()))
        assertTrue(ble.uploadOpened.isEmpty())
    }

    @Test
    fun `a good send goes to the remembered watch, reports progress and says what the watch took`() = runBlocking {
        val seenPercents = ArrayList<Int>()
        val ble = FakeGarminBle(upload = { _, files, progress ->
            progress(50)
            progress(100)
            UploadReport(files.map { it.name }, emptyList())
        })
        val c = controller(ble)
        val outcome = c.sendFiles(listOf(course("A"))) { seenPercents += it }
        assertEquals(SendOutcome.Done(UploadReport(listOf("A"), emptyList())), outcome)
        assertEquals(listOf(fenix), ble.uploadOpened.toList(), "the remembered watch is the one that gets the file")
        assertEquals(listOf(50, 100), seenPercents)
        assertNull(c.state.value.garmin.step, "the step line goes away when the send is over")
    }

    @Test
    fun `a watch that already has the file is still a done`() = runBlocking {
        val ble = FakeGarminBle(upload = { _, files, _ -> UploadReport(emptyList(), files.map { it.name }) })
        val outcome = controller(ble).sendFiles(listOf(course("A")))
        assertEquals(SendOutcome.Done(UploadReport(emptyList(), listOf("A"))), outcome)
    }

    @Test
    fun `a link that cannot be made is CannotConnect`() = runBlocking {
        val ble = FakeGarminBle(upload = { _, _, _ -> throw WatchLinkException(WatchLinkException.Reason.NOT_FOUND, "not seen") })
        val c = controller(ble)
        assertEquals(SendOutcome.CannotConnect, c.sendFiles(listOf(course())))
        assertNull(c.state.value.garmin.step)
    }

    @Test
    fun `a link that fails in a way nobody foresaw is still CannotConnect and not a crash`() = runBlocking {
        val ble = FakeGarminBle(upload = { _, _, _ -> throw IllegalStateException("surprise") })
        assertEquals(SendOutcome.CannotConnect, controller(ble).sendFiles(listOf(course())))
    }

    @Test
    fun `a refusal comes back as Failed with the reason and what went through before it`() = runBlocking {
        val ble = FakeGarminBle(upload = { _, _, _ ->
            throw WatchUploadException(WatchUploadException.Why.NO_SPACE, UploadReport(listOf("A"), emptyList()), "no room")
        })
        val outcome = controller(ble).sendFiles(listOf(course("A"), course("B")))
        assertEquals(SendOutcome.Failed(WatchUploadException.Why.NO_SPACE, UploadReport(listOf("A"), emptyList())), outcome)
    }

    @Test
    fun `a second send while one is going is Busy, and the link is free again afterwards`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var calls = 0
        val ble = FakeGarminBle(upload = { _, files, _ ->
            calls++
            started.complete(Unit)
            release.await()
            UploadReport(files.map { it.name }, emptyList())
        })
        val c = controller(ble)
        val first = async(Dispatchers.Default) { c.sendFiles(listOf(course("A"))) }
        started.await()
        assertEquals(SendOutcome.Busy, c.sendFiles(listOf(course("B"))), "the watch has room for one phone")
        release.complete(Unit)
        assertIs<SendOutcome.Done>(first.await())
        assertIs<SendOutcome.Done>(c.sendFiles(listOf(course("C"))), "free again once the first send is over")
        assertEquals(2, calls, "the Busy one never reached the link")
    }

    @Test
    fun `a send while a sync holds the link is Busy, and a sync cannot start while a send holds it`() = runBlocking {
        // the sync waits in "connecting" until the test lets it fail
        val opening = CompletableDeferred<OpenedWatch>()
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val ble = FakeGarminBle(
            upload = { _, files, _ ->
                started.complete(Unit)
                release.await()
                UploadReport(files.map { it.name }, emptyList())
            },
            open = { _, _ -> opening.await() },
        )
        val c = controller(ble)
        c.syncGarmin(fenix)
        assertTrue(c.state.value.sync is SyncStatus.Running, "the sync is waiting for its connection")
        assertEquals(SendOutcome.Busy, c.sendFiles(listOf(course())))
        assertTrue(ble.uploadOpened.isEmpty(), "a refused send does not touch the link")
        opening.completeExceptionally(WatchLinkException(WatchLinkException.Reason.NOT_FOUND, "gone"))

        val sending = async(Dispatchers.Default) { c.sendFiles(listOf(course())) }
        started.await()
        c.syncGarmin(fenix) // asks while the send runs: nothing starts
        assertEquals(1, ble.opened.size, "only the first sync ever opened a connection")
        release.complete(Unit)
        assertIs<SendOutcome.Done>(sending.await())
        Unit
    }

    @Test
    fun `a send while the watch is being asked to ring is Busy`() = runBlocking {
        val ringer = object : WatchRinger {
            override fun stop() {}

            override fun close() {}
        }
        val ble = FakeGarminBle(findWatch = { _, _ -> ringer }, upload = { _, _, _ -> error("must not be called") })
        val c = controller(ble)
        c.findMyWatch()
        assertEquals(WatchFinding.ASKING, c.state.value.garmin.finding)
        assertEquals(SendOutcome.Busy, c.sendFiles(listOf(course())))
        c.stopFindMyWatch()
    }

    @Test
    fun `a failed send frees the link too`() = runBlocking {
        var fail = true
        val ble = FakeGarminBle(upload = { _, files, _ ->
            if (fail) throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "no")
            UploadReport(files.map { it.name }, emptyList())
        })
        val c = controller(ble)
        assertEquals(SendOutcome.CannotConnect, c.sendFiles(listOf(course())))
        fail = false
        assertIs<SendOutcome.Done>(c.sendFiles(listOf(course())), "a failure must not leave the link locked")
        Unit
    }
}
