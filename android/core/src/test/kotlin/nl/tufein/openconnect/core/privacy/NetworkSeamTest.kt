package nl.tufein.openconnect.core.privacy

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * v1.32.0 (H5): the privacy register cannot drift away from the code that really talks to the network.
 *
 * Every connection the app opens goes through one of a handful of small files (a "seam": an interface tests answer
 * from memory, and one class that opens the connection). This test lists those files and the register subject each one
 * serves, and fails when:
 * - a new file anywhere in the app opens a connection without being listed here (and so without a register entry);
 * - the register has a subject that goes on the network but no file that does it, or the other way round;
 * - a seam serves a subject that the privacy page does not show under *leaves the phone*;
 * - a seam writes a plain `http://` address.
 */
class NetworkSeamTest {
    private val seams: Map<String, Set<PrivacySubject>> = mapOf(
        "core/src/main/kotlin/nl/tufein/openconnect/core/garmin/GarminHttp.kt" to setOf(PrivacySubject.GARMIN),
        "core/src/main/kotlin/nl/tufein/openconnect/core/homeserver/HomeServer.kt" to setOf(PrivacySubject.HOME_SERVER),
        "core/src/main/kotlin/nl/tufein/openconnect/core/oura/OuraApi.kt" to setOf(PrivacySubject.OURA),
        "core/src/main/kotlin/nl/tufein/openconnect/core/reports/Providers.kt" to setOf(PrivacySubject.CLAUDE, PrivacySubject.GEMINI),
        "core/src/main/kotlin/nl/tufein/openconnect/core/sync/UrlConnectionSyncTransport.kt" to setOf(PrivacySubject.HOME_SERVER),
        "core/src/main/kotlin/nl/tufein/openconnect/core/updates/UpdateHttp.kt" to setOf(PrivacySubject.GITHUB),
        "core/src/main/kotlin/nl/tufein/openconnect/core/weather/OpenMeteo.kt" to setOf(PrivacySubject.WEATHER),
    )

    /** What opening a connection looks like in Kotlin or Java on Android, including the libraries the app does not use yet. */
    private val opensAConnection = Regex(
        """\bopenConnection\(|\bHttpsURLConnection\b|\bHttpURLConnection\b|\bopenStream\(|java\.net\.(Server|Datagram)?Socket\b|""" +
            """\b(Server|Datagram)?Socket\(|\bokhttp3\b|\bio\.ktor\.client\b|\bjava\.net\.http\b|\bWebSocket\b""",
    )

    @Test
    fun everyFileThatOpensAConnectionIsAListedSeam() {
        val root = androidRoot()
        // The main code and every flavour (github, store), never the tests.
        val sourceSets = listOf("core", "app").flatMap { module ->
            File(root, "$module/src").listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith("test") }
        }
        assertTrue(sourceSets.any { it.invariantSeparatorsPath.endsWith("app/src/main") })
        val found = sourceSets.flatMap { dir ->
            dir.walkTopDown()
                .filter { it.isFile && it.extension in setOf("kt", "java") && opensAConnection.containsMatchIn(it.readText()) }
                .map { it.relativeTo(root).invariantSeparatorsPath }
                .toList()
        }.toSet()
        val unlisted = found - seams.keys
        assertTrue(
            unlisted.isEmpty(),
            "these files open a network connection but are not a listed seam: $unlisted. Add the subject to " +
                "core/privacy/PrivacyRegister.kt (and docs/PRIVACY.md), then list the file here.",
        )
        val gone = seams.keys - found
        assertTrue(gone.isEmpty(), "these seams no longer open a connection; take them off the list: $gone")
    }

    @Test
    fun everySubjectOnTheNetworkHasASeamAndEverySeamHasASubject() {
        val onTheNetwork = PrivacyRegister.subjects
            .filter { spec -> !spec.legacy && spec.operations.any { it.destination.onTheNetwork() } }
            .map { it.subject }
            .toSet()
        assertEquals(onTheNetwork, seams.values.flatten().toSet())
    }

    @Test
    fun everySeamServesASubjectThatLeavesThePhone() {
        for ((file, subjects) in seams) {
            for (subject in subjects) {
                val spec = PrivacyRegister.bySubject.getValue(subject)
                assertEquals(PrivacyGroup.LEAVES_PHONE, spec.group, "$file serves ${subject.key}, which must be under leaves the phone")
                assertFalse(spec.legacy, "$file serves ${subject.key}, which is removed")
            }
        }
    }

    @Test
    fun noSeamWritesAPlainHttpAddress() {
        val root = androidRoot()
        for (file in seams.keys) {
            val code = File(root, file).readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }
            val plain = code.filter { "\"http://" in it }
            assertTrue(plain.isEmpty(), "$file has a plain http address: $plain")
        }
    }

    @Test
    fun yourOwnServerIsTheNetworkButABroadcastAndTheWatchAreNot() {
        // A place on the network has its hosts in the register, except the person's own server, whose host is theirs.
        assertTrue(PrivacyPlace.OWN_SERVER.onTheNetwork())
        assertFalse(PrivacyPlace.OTHER_APPS.onTheNetwork(), "a broadcast to other apps stays on the phone")
        assertFalse(PrivacyPlace.YOUR_WATCH.onTheNetwork(), "the watch is Bluetooth, not the network")
    }

    private fun PrivacyPlace.onTheNetwork(): Boolean = hosts.isNotEmpty() || this == PrivacyPlace.OWN_SERVER

    private fun androidRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile && File(dir, "core/src/main").isDirectory) return dir
            dir = dir.parentFile
        }
        error("the android folder was not found from ${System.getProperty("user.dir")}")
    }
}
