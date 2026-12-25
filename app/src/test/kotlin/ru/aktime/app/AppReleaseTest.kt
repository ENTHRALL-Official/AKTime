package ru.aktime.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    private fun release(tag: String): JSONObject = JSONObject()
        .put("tag_name", tag)
        .put("assets", JSONArray().put(JSONObject()
            .put("name", "AKTime.apk")
            .put("size", 3_000_000)
            .put("digest", "sha256:" + "a".repeat(64))
            .put("browser_download_url", "https://github.com/ENTHRALL-Official/AKTime/releases/download/$tag/AKTime.apk")))
}
