package ru.aktime.app

import android.content.pm.PackageInfo
import android.content.pm.Signature
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class AppReleaseTest {
    @Test
    fun selectsNewerStableVersionNumerically() {
        val update = parseAppRelease(release("v1.1.10"), "1.1.3")
        assertEquals("1.1.10", update?.version)
        assertEquals("a".repeat(64), update?.sha256)
        assertEquals(3_000_000L, update?.size)
    }

    @Test
    fun skipsCurrentOlderAndPrereleaseVersions() {
        assertNull(parseAppRelease(release("v1.1.3"), "1.1.3"))
        assertNull(parseAppRelease(release("v1.1.2"), "1.1.3"))
        assertNull(parseAppRelease(release("v1.2.0").put("prerelease", true), "1.1.3"))
        assertNull(parseAppRelease(release("v1.2.0-rc.1"), "1.1.3"))
        assertNull(parseAppRelease(release("v1.2.0").put("draft", true), "1.1.3"))
    }

    @Test
    fun skipsMissingOrInvalidApkAssets() {
        val release = release("v1.2.0")
        val asset = release.getJSONArray("assets").getJSONObject(0)
        asset.put("digest", "sha256:invalid")
        assertNull(parseAppRelease(release, "1.1.3"))
        asset.put("digest", JSONObject.NULL)
        asset.put("browser_download_url", "https://example.com/AKTime.apk")
        assertNull(parseAppRelease(release, "1.1.3"))
        release.put("assets", JSONArray())
        assertNull(parseAppRelease(release, "1.1.3"))
    }

    @Test
    fun verifiesPinnedSigningCertificate() {
        assertTrue(matchesPinnedSigner(setOf(OfficialCertSha256), OfficialCertSha256))
        assertTrue(matchesPinnedSigner(setOf(OfficialCertSha256.uppercase()), OfficialCertSha256))
        assertFalse(matchesPinnedSigner(emptySet(), OfficialCertSha256))
        assertFalse(matchesPinnedSigner(setOf("0".repeat(64)), OfficialCertSha256))
        assertFalse(matchesPinnedSigner(setOf(OfficialCertSha256, "0".repeat(64)), OfficialCertSha256))
    }

    @Test
    @Config(sdk = [27])
    @Suppress("DEPRECATION")
    fun rejectsUnpinnedOrDowngradedArchiveInfoOnLegacyApi() {
        val certBytes = byteArrayOf(1, 2, 3, 4)
        val expectedSha = MessageDigest.getInstance("SHA-256").digest(certBytes)
            .joinToString("") { "%02x".format(it) }
        val valid = PackageInfo().apply {
            packageName = "ru.aktime.app"
            versionName = "1.2.0"
            versionCode = 18
            signatures = arrayOf(Signature(certBytes))
        }
        assertTrue(verifyDownloadedApk(valid, "ru.aktime.app", "1.2.0", 17L, expectedSha))
        assertFalse(verifyDownloadedApk(valid, "ru.aktime.app", "1.2.0", 18L, expectedSha))
        assertFalse(verifyDownloadedApk(valid, "ru.aktime.app", "1.2.1", 17L, expectedSha))
        assertFalse(verifyDownloadedApk(valid, "ru.aktime.other", "1.2.0", 17L, expectedSha))
        assertFalse(verifyDownloadedApk(valid, "ru.aktime.app", "1.2.0", 17L, "0".repeat(64)))
        assertFalse(verifyDownloadedApk(null, "ru.aktime.app", "1.2.0", 17L, expectedSha))
        val multiSigned = PackageInfo().apply {
            packageName = "ru.aktime.app"
            versionName = "1.2.0"
            versionCode = 18
            signatures = arrayOf(Signature(certBytes), Signature(byteArrayOf(5, 6, 7, 8)))
        }
        assertFalse(verifyDownloadedApk(multiSigned, "ru.aktime.app", "1.2.0", 17L, expectedSha))
    }

    private fun release(tag: String): JSONObject = JSONObject()
        .put("tag_name", tag)
        .put("assets", JSONArray().put(JSONObject()
            .put("name", "AKTime.apk")
            .put("size", 3_000_000)
            .put("digest", "sha256:" + "a".repeat(64))
            .put("browser_download_url", "https://github.com/ENTHRALL-Official/AKTime/releases/download/$tag/AKTime.apk")))
}
