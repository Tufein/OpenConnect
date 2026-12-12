// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.homeserver

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Backup
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.core.DataSourceKind
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.SleepSummary
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.privacy.PrivacyGroup
import nl.tufein.openconnect.core.privacy.PrivacyNever
import nl.tufein.openconnect.core.privacy.PrivacyPlace
import nl.tufein.openconnect.core.privacy.PrivacyRegister
import nl.tufein.openconnect.core.privacy.PrivacySubject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * v1.31.0 (J3): the phone writes to the person's own server. The address must be HTTPS, what goes across is the open
 * format in batches, what went across is remembered, and every answer of the server becomes something the card can
 * say. The example file in docs/examples is written by this code and read by the server's tests, so the two sides
 * cannot drift apart.
 */
class HomeServerTest {
    private val today = LocalDate.of(2026, 11, 28)
    private val now = Instant.parse("2026-11-28T21:30:00Z")
    private val url = "https://home.example/api/phone/push"

    private class Call(val url: String, val token: String, val json: String) {
        val root get() = Json.parseToJsonElement(json).jsonObject
        val ids get() = root.getValue("activities").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }
        val days get() = root.getValue("daily").jsonArray.size
        val nights get() = root.getValue("sleep").jsonArray.size
    }

    /** A server in memory: [answer] decides the reply per request, every request is kept unpacked. */
    private class FakeServer(val answer: (Call) -> HomeServerReply = { HomeServerReply(200, ok(it.ids.size)) }) : HomeServerHttp {
        val calls = mutableListOf<Call>()

        override fun post(url: String, token: String, gzipJson: ByteArray): HomeServerReply {
            val call = Call(url, token, GZIPInputStream(gzipJson.inputStream()).readBytes().toString(Charsets.UTF_8))
            calls += call
            return answer(call)
        }

        companion object {
            fun ok(new: Int, there: Int = 0) = """{"activities":{"new":$new,"updated":0,"already_there":$there},"days":0,"nights":0}"""
        }
    }

    private fun run(id: String, daysAgo: Long, hour: Int = 7) = Activity(
        id = id, source = "ble", name = "Run $id", sport = Sport.RUNNING,
        startTime = today.minusDays(daysAgo).atTime(hour, 0).toInstant(java.time.ZoneOffset.UTC),
        durationS = 1800.0, distanceM = 5000.0,
    )

    private fun repoWith(activities: Int, days: List<Long> = listOf(0, 1, 5)) = InMemoryRepository().apply {
        repeat(activities) { upsertActivity(run("a$it", daysAgo = it.toLong())) }
        days.forEach {
            upsertDaily(DailySummary(date = today.minusDays(it), steps = 1000))
            upsertSleep(SleepSummary(date = today.minusDays(it), durationS = 25_000))
        }
    }

    // ------------------------------------------------------------------ the address

    @Test
    fun `an https address becomes the push address, with or without a path or the push path itself`() {
        assertEquals(AddressCheck.Ok(url, "home.example"), HomeServerAddress.check("https://home.example"))
        assertEquals(AddressCheck.Ok(url, "home.example"), HomeServerAddress.check("  https://home.example/  "))
        assertEquals(AddressCheck.Ok(url, "home.example"), HomeServerAddress.check(url))
        assertEquals(
            AddressCheck.Ok("https://example.org/openconnect/api/phone/push", "example.org"),
            HomeServerAddress.check("https://example.org/openconnect/"),
        )
        assertEquals(AddressCheck.Ok("https://10.0.0.5:8443/api/phone/push", "10.0.0.5"), HomeServerAddress.check("https://10.0.0.5:8443"))
    }

    @Test
    fun `only https without a login or a query is accepted`() {
        fun problem(text: String) = assertIs<AddressCheck.Bad>(HomeServerAddress.check(text)).problem
        assertEquals(AddressProblem.EMPTY, problem("   "))
        assertEquals(AddressProblem.NOT_HTTPS, problem("http://home.example"))
        assertEquals(AddressProblem.NOT_HTTPS, problem("home.example"))
        assertEquals(AddressProblem.NOT_HTTPS, problem("ftp://home.example"))
        assertEquals(AddressProblem.HAS_LOGIN, problem("https://me:secret@home.example"))
        assertEquals(AddressProblem.HAS_QUERY, problem("https://home.example/?token=abc"))
        assertEquals(AddressProblem.NO_HOST, problem("https://"))
        assertEquals(AddressProblem.NO_HOST, problem("https://home example"))
    }

    // ------------------------------------------------------------------ the ledger

    @Test
    fun `the ledger survives a round trip and a damaged one starts again from nothing`() {
        val ledger = PushLedger(setOf("b", "a"), LocalDate.of(2026, 11, 26))
        assertEquals(ledger, PushLedger.decode(ledger.encode()))
        assertEquals(PushLedger(), PushLedger.decode(null))
        assertEquals(PushLedger(), PushLedger.decode("{not json"))
        assertEquals(PushLedger(), PushLedger.decode("[1,2]"))
    }

    // ------------------------------------------------------------------ pushing

    @Test
    fun `the first push sends every activity newest first, every day and night, with the token`() {
        val server = FakeServer()
        val result = HomeServerPush(repoWith(3), server).run(url, "t0ken", PushLedger(), today, now)
        assertEquals(PushOutcome.SENT, result.outcome)
        val call = server.calls.single()
        assertEquals(url, call.url)
        assertEquals("t0ken", call.token)
        assertEquals(listOf("a0", "a1", "a2"), call.ids)
        assertEquals(3, call.days)
        assertEquals(3, call.nights)
        assertEquals("openconnect-backup", call.root.getValue("format").jsonPrimitive.content)
        assertEquals(setOf("a0", "a1", "a2"), result.ledger.sentIds)
        assertEquals(today.minusDays(2), result.ledger.daysFrom)
        assertEquals(3, result.activities)
        assertEquals(3, result.serverNew)
    }

    @Test
    fun `the next push sends only the new activity and the last days again`() {
        val repo = repoWith(2)
        val server = FakeServer()
        val first = HomeServerPush(repo, server).run(url, "t", PushLedger(), today, now)
        repo.upsertActivity(run("fresh", daysAgo = 0, hour = 18))
        val second = HomeServerPush(repo, server).run(url, "t", first.ledger, today, now)
        assertEquals(PushOutcome.SENT, second.outcome)
        val call = server.calls.last()
        assertEquals(listOf("fresh"), call.ids)
        assertEquals(2, call.days, "today and yesterday go again, five days ago does not")
        assertEquals(1, second.activities)
    }

    @Test
    fun `nothing new and no recent days means nothing is sent`() {
        val repo = repoWith(1, days = listOf(10))
        val server = FakeServer()
        val first = HomeServerPush(repo, server).run(url, "t", PushLedger(), today, now)
        val second = HomeServerPush(repo, server).run(url, "t", first.ledger, today, now)
        assertEquals(PushOutcome.NOTHING_NEW, second.outcome)
        assertEquals(1, server.calls.size)
        assertEquals(first.ledger, second.ledger)
    }

    @Test
    fun `many activities go in batches and the days only once`() {
        val server = FakeServer()
        val result = HomeServerPush(repoWith(45), server).run(url, "t", PushLedger(), today, now)
        assertEquals(PushOutcome.SENT, result.outcome)
        assertEquals(listOf(20, 20, 5), server.calls.map { it.ids.size })
        assertEquals(listOf(3, 0, 0), server.calls.map { it.days })
        assertEquals(45, result.ledger.sentIds.size)
    }

    @Test
    fun `one push stops at its limit and says how many are left`() {
        val server = FakeServer()
        val total = HomeServerPush.BATCH * HomeServerPush.MAX_BATCHES + 7
        val result = HomeServerPush(repoWith(total, days = emptyList()), server).run(url, "t", PushLedger(), today, now)
        assertEquals(PushOutcome.SENT, result.outcome)
        assertEquals(HomeServerPush.MAX_BATCHES, server.calls.size)
        assertEquals(7, result.remaining)
        val next = HomeServerPush(repoWith(total, days = emptyList()), server).run(url, "t", result.ledger, today, now)
        assertEquals(7, next.activities)
        assertEquals(0, next.remaining)
    }

    @Test
    fun `too large means fewer per request, and one activity that is too large stops the push`() {
        val halving = FakeServer { if (it.ids.size > 5) HomeServerReply(413) else HomeServerReply(200, FakeServer.ok(it.ids.size)) }
        val sent = HomeServerPush(repoWith(12), halving).run(url, "t", PushLedger(), today, now)
        assertEquals(PushOutcome.SENT, sent.outcome)
        assertEquals(12, sent.ledger.sentIds.size)
        assertEquals(listOf(12, 6), halving.calls.map { it.ids.size }.filter { it > 5 }, "halved until it fits, then kept small")

        val never = FakeServer { if (it.ids.contains("a0")) HomeServerReply(413) else HomeServerReply(200) }
        val stopped = HomeServerPush(repoWith(3), never).run(url, "t", PushLedger(), today, now)
        assertEquals(PushOutcome.TOO_LARGE, stopped.outcome)
        assertEquals(emptySet(), stopped.ledger.sentIds)
    }

    @Test
    fun `every answer of the server has its own outcome and nothing counts as sent`() {
        val cases = mapOf(
            401 to PushOutcome.BAD_TOKEN, 403 to PushOutcome.BAD_TOKEN, 404 to PushOutcome.NOT_FOUND,
            301 to PushOutcome.REDIRECTED, 302 to PushOutcome.REDIRECTED, 400 to PushOutcome.REFUSED,
            500 to PushOutcome.SERVER_ERROR, 503 to PushOutcome.SERVER_ERROR,
        )
        for ((status, outcome) in cases) {
            val result = HomeServerPush(repoWith(2), FakeServer { HomeServerReply(status) }).run(url, "t", PushLedger(), today, now)
            assertEquals(outcome, result.outcome, "HTTP $status")
            assertEquals(status, result.status)
            assertEquals(PushLedger(), result.ledger, "HTTP $status must not mark anything as sent")
            assertEquals(2, result.remaining)
        }
        val offline = HomeServerPush(repoWith(2), FakeServer { throw IOException("no route") }).run(url, "t", PushLedger(), today, now)
        assertEquals(PushOutcome.NETWORK, offline.outcome)
        assertEquals(PushLedger(), offline.ledger)
    }

    @Test
    fun `a push that breaks off keeps what went across`() {
        var n = 0
        val flaky = FakeServer { if (++n == 2) HomeServerReply(502) else HomeServerReply(200, FakeServer.ok(it.ids.size, there = 1)) }
        val result = HomeServerPush(repoWith(30), flaky).run(url, "t", PushLedger(), today, now)
        assertEquals(PushOutcome.SERVER_ERROR, result.outcome)
        assertEquals(20, result.ledger.sentIds.size)
        assertEquals(today.minusDays(2), result.ledger.daysFrom)
        assertEquals(10, result.remaining)
        assertEquals(20, result.serverNew)
        assertEquals(1, result.serverAlreadyThere)
    }

    // ------------------------------------------------------------------ the shared example file

    private fun example(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, "docs/examples/phone-push-v1.json")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("docs/examples/phone-push-v1.json not found")
    }

    /** The records of the example: what the phone sends for one run, one day and one night. */
    private fun exampleText(): String {
        val start = Instant.parse("2026-11-28T06:30:00Z")
        val activity = Activity(
            id = "ble:2026-11-28T06:30:00Z", source = "ble", externalId = "fit-1234", name = "Morning run",
            sport = Sport.RUNNING, startTime = start, durationS = 20.0, distanceM = 60.5, elevationGainM = 1.0,
            avgHr = 142, maxHr = 151, calories = 4, deviceName = "fenix 8",
            track = listOf(
                TrackPoint(start, 52.0907, 5.1214, 4.2, 138, 84, null, 0.0),
                TrackPoint(start.plusSeconds(10), 52.0909, 5.1216, 4.6, 142, 86, null, 30.2),
                TrackPoint(start.plusSeconds(20), null, null, null, 151, null, null, 60.5),
            ),
        )
        val day = DailySummary(
            date = LocalDate.of(2026, 11, 28), steps = 8421, stepsGoal = 8000, distanceM = 6120.0, activeKcal = 412,
            floorsClimbed = 7, moderateIntensityMin = 22, vigorousIntensityMin = 18, restingHr = 48, minHr = 44, maxHr = 151,
            avgStress = 27, maxStress = 88, bodyBatteryHigh = 91, bodyBatteryLow = 23, hrvMs = 61, spo2Avg = 96, spo2Min = 91,
            respirationAvg = 14.5,
        )
        val night = SleepSummary(date = LocalDate.of(2026, 11, 28), durationS = 26_100, deepS = 5_400, lightS = 14_400, remS = 6_300, awakeS = 1_200, score = 84)
        return Backup.writePart(listOf(activity), listOf(day), listOf(night), Instant.parse("2026-11-28T07:00:00Z"))
    }

    @Test
    fun `the example file is exactly what the phone sends`() {
        assertEquals(exampleText(), example().readText(), "docs/examples/phone-push-v1.json no longer matches what the app writes")
    }

    @Test
    fun `the example file is a file the app itself can restore`() {
        val repo = InMemoryRepository()
        val report = Backup.restore(example().readBytes(), repo)
        assertEquals(1, report.activities)
        assertEquals(1, report.days)
        assertEquals(1, report.nights)
        assertEquals(3, repo.getActivity("ble:2026-11-28T06:30:00Z")?.track?.size)
    }

    // ------------------------------------------------------------------ the privacy register

    @Test
    fun `the privacy register lists the push as leaving the phone for the person's own server`() {
        val spec = PrivacyRegister.bySubject.getValue(PrivacySubject.HOME_SERVER)
        assertEquals(PrivacyGroup.LEAVES_PHONE, spec.group)
        assertEquals(setOf(DataSourceKind.HOME_SERVER), spec.dataSources)
        // M2 PR-C2 added SYNC_PUSH/SYNC_PULL beside PUSH under this subject; the plaintext push is still this one.
        val push = spec.operations.single { it.id == "PUSH" }
        assertEquals(PrivacyPlace.OWN_SERVER, push.destination)
        assertTrue(push.destination.hosts.isEmpty(), "the host is the person's own and not ours to list")
        assertTrue(PrivacyNever.JOURNAL in push.never && PrivacyNever.OTHER_KEYS in push.never)
        assertTrue(push.sends.all { it.wire != null })
    }
}
