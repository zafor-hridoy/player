package com.example.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ManifestAuditTest {

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        const val TOOLS_NS = "http://schemas.android.com/tools"
    }

    private fun resolveAppMainFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/$relativePath"),
            File("app/src/main/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from cwd=${File(".").absolutePath}")
    }

    private fun parseXml(file: File) =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file)

    @Test
    fun `all manifest components declare explicit android_exported and only launcher + MediaSessionService are exported`() {
        val doc = parseXml(resolveAppMainFile("AndroidManifest.xml"))
        val componentTags = listOf("activity", "activity-alias", "service", "receiver", "provider")
        val exportedComponents = mutableSetOf<String>()

        for (tag in componentTags) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as Element
                val name = el.getAttributeNS(ANDROID_NS, "name")
                val exportedAttr = el.getAttributeNodeNS(ANDROID_NS, "exported")
                assertNotNull("Component $tag/$name must declare explicit android:exported", exportedAttr)
                if (exportedAttr.value == "true") {
                    exportedComponents.add(name)
                }
            }
        }

        assertEquals(
            "Only MainActivity (launcher) and PlaybackService (MediaSessionService) may be exported",
            setOf(".MainActivity", ".playback.PlaybackService"),
            exportedComponents
        )
    }

    @Test
    fun `manifest keeps only the allowed permission set with required maxSdkVersion bounds`() {
        val doc = parseXml(resolveAppMainFile("AndroidManifest.xml"))
        val nodes = doc.getElementsByTagName("uses-permission")

        val activePermissions = mutableMapOf<String, String?>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val toolsNode = el.getAttributeNS(TOOLS_NS, "node")
            if (toolsNode == "remove") continue
            val name = el.getAttributeNS(ANDROID_NS, "name")
            val maxSdk = el.getAttributeNodeNS(ANDROID_NS, "maxSdkVersion")?.value
            activePermissions[name] = maxSdk
        }

        val expectedPermissions = mapOf(
            "android.permission.INTERNET" to null,
            "android.permission.ACCESS_NETWORK_STATE" to null,
            "android.permission.READ_MEDIA_AUDIO" to null,
            "android.permission.READ_EXTERNAL_STORAGE" to "32",
            "android.permission.WRITE_EXTERNAL_STORAGE" to "28",
            "android.permission.POST_NOTIFICATIONS" to null,
            "android.permission.FOREGROUND_SERVICE" to null,
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" to null,
            "android.permission.FOREGROUND_SERVICE_SPECIAL_USE" to null,
            "android.permission.WAKE_LOCK" to null
        )

        assertEquals(expectedPermissions, activePermissions)
    }

    @Test
    fun `application enforces network security config, no cleartext traffic, cache-only FileProvider, and cache backup exclusions`() {
        val manifestDoc = parseXml(resolveAppMainFile("AndroidManifest.xml"))
        val appEl = manifestDoc.getElementsByTagName("application").item(0) as Element
        assertEquals("false", appEl.getAttributeNS(ANDROID_NS, "usesCleartextTraffic"))
        assertEquals("@xml/network_security_config", appEl.getAttributeNS(ANDROID_NS, "networkSecurityConfig"))

        // Network security config disables cleartext
        val nscDoc = parseXml(resolveAppMainFile("res/xml/network_security_config.xml"))
        val baseConfig = nscDoc.getElementsByTagName("base-config").item(0) as Element
        assertEquals("false", baseConfig.getAttribute("cleartextTrafficPermitted"))
        assertEquals(0, nscDoc.getElementsByTagName("domain-config").length)

        // FileProvider exposes ONLY artwork_cache subdirectories via <cache-path>
        val pathsDoc = parseXml(resolveAppMainFile("res/xml/file_paths.xml"))
        assertEquals(0, pathsDoc.getElementsByTagName("files-path").length)
        assertEquals(0, pathsDoc.getElementsByTagName("external-path").length)
        assertEquals(0, pathsDoc.getElementsByTagName("root-path").length)
        val cachePaths = pathsDoc.getElementsByTagName("cache-path")
        assertTrue(cachePaths.length > 0)
        for (i in 0 until cachePaths.length) {
            val p = (cachePaths.item(i) as Element).getAttribute("path")
            assertTrue("FileProvider path '$p' must reside under artwork_cache/", p.startsWith("artwork_cache/"))
        }

        // Backup rules exclude artwork, analysis, and temp download caches
        val backupXml = resolveAppMainFile("res/xml/backup_rules.xml").readText()
        val extractionXml = resolveAppMainFile("res/xml/data_extraction_rules.xml").readText()
        val requiredExclusions = listOf("covers_v4", "np_cropped_v4", "spectrum_v1", "beats_v1", "waveforms", "dl_tmp")
        for (dir in requiredExclusions) {
            assertTrue("backup_rules.xml must exclude $dir", backupXml.contains(dir))
            assertTrue("data_extraction_rules.xml must exclude $dir", extractionXml.contains(dir))
        }
        assertFalse("PortalDownloaderScreen must not use addJavascriptInterface", resolveAppMainFile("java/com/example/ui/screens/PortalDownloaderScreen.kt").readText().contains("addJavascriptInterface"))
    }
}
