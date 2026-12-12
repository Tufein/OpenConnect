package nl.tufein.openconnect

import nl.tufein.openconnect.core.PrivacyStatement
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v0.59.0 (M6, trust): the privacy statement says everywhere the app can send data, and the code cannot grow another address
 * without the statement changing. This reads the source for every address and checks it against [PrivacyStatement], then
 * checks that the app text in all four languages and docs/PRIVACY.md name each address the app calls.
 */
class PrivacyStatementTest {
    /** Main and the flavor sources (the GitHub build adds its manifest); a missing flavor folder is simply skipped. */
    private val sources = listOf(
        "src/main/kotlin", "../core/src/main/kotlin", "src/main/res/values/strings.xml", "src/main/AndroidManifest.xml",
    ) + listOf("src/github", "src/store").filter { File(it).isDirectory }

    /** The one file per network seam, for host constants that carry no scheme and so escape [hostsInTheCode]. */
    private val seamFiles = listOf(
        "../core/src/main/kotlin/nl/tufein/openconnect/core/garmin/GarminHttp.kt",
        "../core/src/main/kotlin/nl/tufein/openconnect/core/homeserver/HomeServer.kt",
        "../core/src/main/kotlin/nl/tufein/openconnect/core/oura/OuraApi.kt",
        "../core/src/main/kotlin/nl/tufein/openconnect/core/reports/Providers.kt",
        "../core/src/main/kotlin/nl/tufein/openconnect/core/updates/UpdateHttp.kt",
        "../core/src/main/kotlin/nl/tufein/openconnect/core/weather/OpenMeteo.kt",
        "../core/src/main/kotlin/nl/tufein/openconnect/core/sync/UrlConnectionSyncTransport.kt",
    )

    private fun hostsInTheCode(): Set<String> {
        val pattern = Regex("""https?://([A-Za-z0-9][A-Za-z0-9.-]*[A-Za-z0-9])""")
        val found = LinkedHashSet<String>()
        for (path in sources) {
            val root = File(path)
            val files = if (root.isDirectory) root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList() else listOf(root)
            assertTrue(files.isNotEmpty(), "no source at $path")
            for (file in files) pattern.findAll(file.readText()).forEach { found += it.groupValues[1].lowercase() }
        }
        return found
    }

    @Test
    fun everyAddressInTheCodeIsListedInThePrivacyStatement() {
        val unknown = hostsInTheCode() - PrivacyStatement.allKnown
        assertEquals(emptySet(), unknown, "these addresses are in the code but not in PrivacyStatement (core/Privacy.kt): add each as called, link only or namespace")
    }

    @Test
    fun everyAddressTheAppCallsIsNamedInEveryAppLanguageAndInThePrivacyDocument() {
        val languages = listOf("values", "values-nl", "values-de", "values-fr")
        val document = File("../../docs/PRIVACY.md").readText()
        fun text(xml: String, key: String): String {
            val match = Regex("""<string name="privacy_host_$key"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(xml)
            assertTrue(match != null, "missing privacy_host_$key")
            return match.groupValues[1]
        }
        for (language in languages) {
            val xml = File("src/main/res/$language/strings.xml").readText()
            for ((key, hosts) in PrivacyStatement.called) {
                for (host in hosts) {
                    assertTrue(host in text(xml, key), "the $language text privacy_host_$key does not name $host")
                    assertTrue(host in document, "docs/PRIVACY.md does not name $host")
                }
            }
        }
    }

    @Test
    fun schemeLessHostConstantsInTheSeamsAreKnown() {
        val unknown = schemeLessHostsInSeams() - PrivacyStatement.allKnown
        assertEquals(
            emptySet(),
            unknown,
            "these scheme-less host constants are in a seam but not in PrivacyStatement (core/Privacy.kt): $unknown",
        )
    }

    /**
     * Hosts written without `https://` are invisible to [hostsInTheCode]. Only constants whose name says HOST, HOSTS,
     * BASE or URL are read, and only their value when it looks like a host name, so field names and paths do not count.
     */
    private fun schemeLessHostsInSeams(): Set<String> {
        val assignment = Regex(
            """(?:const\s+val|val|private\s+val)\s+[A-Z_]*(?:HOST|HOSTS|BASE|BASE_URL|URL)[A-Z_]*\s*(?::\s*String)?\s*=\s*"([^"]+)"""",
        )
        val hostLike = Regex("""[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+""")
        val found = LinkedHashSet<String>()
        for (path in seamFiles) {
            val file = File(path)
            assertTrue(file.isFile, "no seam at $path")
            for (match in assignment.findAll(file.readText())) {
                val value = match.groupValues[1]
                if ("://" !in value && hostLike.matches(value)) found += value.lowercase()
            }
        }
        return found
    }

    @Test
    fun theStatementNamesTheHostsTheCodeReallyCalls() {
        // The other direction: an address that is listed as called but is nowhere in the code is a stale entry (github.com is
        // reached through the download links in the release list, so the code only has it as the repository link).
        val inCode = hostsInTheCode()
        val stale = PrivacyStatement.called.values.flatten().filter { it !in inCode }
        assertEquals(emptyList(), stale)
    }
}
