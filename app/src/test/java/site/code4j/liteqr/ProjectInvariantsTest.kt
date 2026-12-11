package site.code4j.liteqr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import site.code4j.liteqr.content.QrContent
import site.code4j.liteqr.content.QrContentParser
import site.code4j.liteqr.history.HistoryRepository
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Executable repository invariants enforced on every unit test & CI run so core
 * security, privacy, localization, and release boundaries never drift silently.
 */
class ProjectInvariantsTest {

    private val repoRoot: File by lazy {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        when {
            File(cwd, "src/main/AndroidManifest.xml").isFile -> cwd.parentFile
            File(cwd, "app/src/main/AndroidManifest.xml").isFile -> cwd
            else -> error("Unable to locate repository root from user.dir=${cwd.absolutePath}")
        }
    }

    private val appDir: File get() = File(repoRoot, "app")
    private val mainJavaDir: File get() = File(appDir, "src/main/java/site/code4j/liteqr")

    @Test
    fun `default English and Simplified Chinese string and plural resources match 100 percent`() {
        val enRes = parseResources(File(appDir, "src/main/res/values/strings.xml"))
        val zhRes = parseResources(File(appDir, "src/main/res/values-zh/strings.xml"))

        assertEquals("String resource keys must match between values/ and values-zh/", enRes.strings.keys, zhRes.strings.keys)
        assertEquals("Plurals resource keys must match between values/ and values-zh/", enRes.plurals.keys, zhRes.plurals.keys)

        val fmtRegex = Regex("%\\d+\\$[sd]")
        for ((key, enVal) in enRes.strings) {
            val zhVal = zhRes.strings.getValue(key)
            assertEquals(
                "Positional format specifiers mismatch for string '$key'",
                fmtRegex.findAll(enVal).map { it.value }.sorted().toList(),
                fmtRegex.findAll(zhVal).map { it.value }.sorted().toList(),
            )
        }
        for ((key, enItems) in enRes.plurals) {
            val expected = fmtRegex.findAll(enItems.first()).map { it.value }.sorted().toList()
            for (item in enItems + zhRes.plurals.getValue(key)) {
                assertEquals(
                    "Positional format specifiers mismatch for plurals '$key'",
                    expected,
                    fmtRegex.findAll(item).map { it.value }.sorted().toList(),
                )
            }
        }
    }

    @Test
    fun `content domain package stays pure Kotlin without Android imports`() {
        val contentFiles = File(mainJavaDir, "content").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("Expected Kotlin files in content package", contentFiles.isNotEmpty())

        for (file in contentFiles) {
            val badImports = file.readLines().filter { line ->
                val trimmed = line.trim()
                trimmed.startsWith("import android.") || trimmed.startsWith("import androidx.")
            }
            assertTrue("${file.name} must not import Android framework classes: $badImports", badImports.isEmpty())
        }
    }

    @Test
    fun `production Kotlin sources never call Intent parseUri`() {
        val ktFiles = mainJavaDir.walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(ktFiles.isNotEmpty())

        for (file in ktFiles) {
            val codeWithoutLineComments = file.readLines()
                .filterNot { it.trim().startsWith("//") || it.trim().startsWith("*") }
                .joinToString("\n")
            assertFalse(
                "Intent.parseUri is strictly forbidden in ${file.relativeTo(repoRoot)}",
                codeWithoutLineComments.contains("parseUri("),
            )
        }
    }

    @Test
    fun `production Kotlin sources do not introduce hardcoded Chinese UI copy`() {
        val cjkRegex = Regex("[\\u4E00-\\u9FFF]")
        // Only legacy v1 SQLite row compatibility matchers are permitted to mention legacy Chinese tokens
        val legacyAllowlist = setOf(
            "app/src/main/java/site/code4j/liteqr/history/HistoryRepository.kt",
            "app/src/main/java/site/code4j/liteqr/ui/history/HistoryScreen.kt",
        )

        val ktFiles = mainJavaDir.walkTopDown().filter { it.extension == "kt" }.toList()
        for (file in ktFiles) {
            val relPath = file.relativeTo(repoRoot).invariantSeparatorsPath
            if (relPath in legacyAllowlist) continue
            val offendingLines = file.readLines().mapIndexedNotNull { index, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*")) {
                    null
                } else if (cjkRegex.containsMatchIn(line)) {
                    "${index + 1}: $trimmed"
                } else {
                    null
                }
            }
            assertTrue(
                "Hardcoded Chinese text found in $relPath (use strings.xml instead): $offendingLines",
                offendingLines.isEmpty(),
            )
        }
    }

    @Test
    fun `AndroidManifest enforces allowBackup false, singleTask MainActivity, and strict permission bounds`() {
        val manifestFile = File(appDir, "src/main/AndroidManifest.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(manifestFile)

        val androidNs = "http://schemas.android.com/apk/res/android"
        val toolsNs = "http://schemas.android.com/tools"

        val appEl = doc.getElementsByTagName("application").item(0) as Element
        assertEquals("false", appEl.getAttributeNS(androidNs, "allowBackup"))

        val activities = doc.getElementsByTagName("activity")
        var mainActivityFound = false
        for (i in 0 until activities.length) {
            val act = activities.item(i) as Element
            if (act.getAttributeNS(androidNs, "name") == ".MainActivity") {
                mainActivityFound = true
                assertEquals("singleTask", act.getAttributeNS(androidNs, "launchMode"))
            }
        }
        assertTrue("MainActivity declaration missing in AndroidManifest.xml", mainActivityFound)

        val permNodes = doc.getElementsByTagName("uses-permission")
        val activePerms = mutableSetOf<String>()
        val removedPerms = mutableSetOf<String>()
        for (i in 0 until permNodes.length) {
            val perm = permNodes.item(i) as Element
            val name = perm.getAttributeNS(androidNs, "name")
            val toolsNode = perm.getAttributeNS(toolsNs, "node")
            if (toolsNode == "remove") {
                removedPerms += name
            } else {
                activePerms += name
            }
        }

        assertEquals(
            setOf("android.permission.CAMERA", "android.permission.VIBRATE"),
            activePerms,
        )
        assertTrue("INTERNET must be stripped with tools:node=\"remove\"", "android.permission.INTERNET" in removedPerms)
        assertTrue(
            "ACCESS_NETWORK_STATE must be stripped with tools:node=\"remove\"",
            "android.permission.ACCESS_NETWORK_STATE" in removedPerms,
        )
    }

    @Test
    fun `HistoryRepository never persists FIDO raw payloads, OTP secrets, or Wi-Fi passwords`() {
        val fidoRaw = "FIDO:/1234567890123456789012345678901234567890"
        val fido = QrContentParser.parse(fidoRaw) as QrContent.Fido
        val fidoRecord = HistoryRepository.prepareForStorage(fido)
        assertNull("FIDO raw payload must never be persisted to disk", fidoRecord.storedRaw)
        assertFalse(fidoRecord.secondarySubtitle.contains(fidoRaw))

        val otpSecretA = "SUPERSECRETBASE32KEYA"
        val otpSecretB = "DIFFERENTSECRETKEYBBB"
        val otpA = QrContentParser.parse("otpauth://totp/GitHub:alice@example.com?secret=$otpSecretA&issuer=GitHub") as QrContent.Otp
        val otpB = QrContentParser.parse("otpauth://totp/GitHub:alice@example.com?secret=$otpSecretB&issuer=GitHub") as QrContent.Otp
        val otpRecordA = HistoryRepository.prepareForStorage(otpA)
        val otpRecordB = HistoryRepository.prepareForStorage(otpB)
        assertNull("OTP raw URI must never be persisted to disk", otpRecordA.storedRaw)
        assertFalse(otpRecordA.primaryTitle.contains(otpSecretA))
        assertFalse(otpRecordA.secondarySubtitle.contains(otpSecretA))
        assertFalse(otpRecordA.metaPayload.orEmpty().contains(otpSecretA))
        assertEquals("OTP dedupKey must not hash the secret", otpRecordA.dedupKey, otpRecordB.dedupKey)

        val wifiPwdA = "TopSecretWifiPass99!"
        val wifiPwdB = "AnotherPassword123!"
        val wifiA = QrContentParser.parse("WIFI:T:WPA;S:Studio-5G;P:$wifiPwdA;H:true;;") as QrContent.Wifi
        val wifiB = QrContentParser.parse("WIFI:T:WPA;S:Studio-5G;P:$wifiPwdB;H:true;;") as QrContent.Wifi
        val wifiRecordA = HistoryRepository.prepareForStorage(wifiA)
        val wifiRecordB = HistoryRepository.prepareForStorage(wifiB)
        assertNull("Wi-Fi raw URI must never be persisted to disk", wifiRecordA.storedRaw)
        assertFalse(wifiRecordA.primaryTitle.contains(wifiPwdA))
        assertFalse(wifiRecordA.secondarySubtitle.contains(wifiPwdA))
        assertFalse(wifiRecordA.metaPayload.orEmpty().contains(wifiPwdA))
        assertEquals("Wi-Fi dedupKey must not hash the password", wifiRecordA.dedupKey, wifiRecordB.dedupKey)
    }

    @Test
    fun `GitHub Actions pin third-party actions to 40-char SHAs and isolate sign job from repo Gradle`() {
        val workflowsDir = File(repoRoot, ".github/workflows")
        val workflowFiles = workflowsDir.listFiles { f -> f.extension == "yml" || f.extension == "yaml" }?.toList().orEmpty()
        assertTrue("Expected GitHub workflow YAML files", workflowFiles.isNotEmpty())

        val usesRegex = Regex("^\\s*(?:-\\s*)?uses:\\s*([^\\s#]+)")
        val pinnedShaRegex = Regex("^[^@]+@[0-9a-f]{40}$")
        for (wf in workflowFiles) {
            for (line in wf.readLines()) {
                val match = usesRegex.find(line) ?: continue
                val ref = match.groupValues[1]
                if (!ref.startsWith("./")) {
                    assertTrue(
                        "Action '$ref' in ${wf.name} must be pinned to a full 40-char commit SHA",
                        pinnedShaRegex.matches(ref),
                    )
                }
            }
        }

        val releaseLines = File(workflowsDir, "release.yml").readLines()
        val signStart = releaseLines.indexOfFirst { it == "  sign:" }
        val publishStart = releaseLines.indexOfFirst { it == "  publish:" }
        assertTrue("Expected sign and publish jobs in release.yml", signStart in 0 until publishStart)
        val signBlock = releaseLines.subList(signStart, publishStart).joinToString("\n")
        assertFalse("sign job must never execute gradlew", signBlock.contains("gradlew"))
        assertFalse("sign job must never checkout repository scripts", signBlock.contains("actions/checkout"))
        assertFalse("sign job must never run setup-gradle", signBlock.contains("setup-gradle"))
    }

    private data class ParsedResources(
        val strings: Map<String, String>,
        val plurals: Map<String, List<String>>,
    )

    private fun parseResources(xmlFile: File): ParsedResources {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        val strings = linkedMapOf<String, String>()
        val stringNodes = doc.getElementsByTagName("string")
        for (i in 0 until stringNodes.length) {
            val el = stringNodes.item(i) as Element
            strings[el.getAttribute("name")] = el.textContent
        }
        val plurals = linkedMapOf<String, List<String>>()
        val pluralNodes = doc.getElementsByTagName("plurals")
        for (i in 0 until pluralNodes.length) {
            val el = pluralNodes.item(i) as Element
            val itemNodes = el.getElementsByTagName("item")
            val items = mutableListOf<String>()
            for (j in 0 until itemNodes.length) {
                items += itemNodes.item(j).textContent
            }
            plurals[el.getAttribute("name")] = items
        }
        return ParsedResources(strings, plurals)
    }
}
