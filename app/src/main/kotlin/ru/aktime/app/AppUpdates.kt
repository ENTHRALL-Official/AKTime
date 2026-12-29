package ru.aktime.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import ru.aktime.core.navigation.AppUpdateInfo
import ru.aktime.core.navigation.UpdateStatusSource
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val Repository = "ENTHRALL-Official/AKTime"
private const val ApkName = "AKTime.apk"
private const val MaxApkSize = 200L * 1024 * 1024
private const val ApkType = "application/vnd.android.package-archive"
internal const val OfficialCertSha256 = "d683eae4927066cada191557a8fe466c2914e6d8fff5df144d86fead3b950f37"

internal data class AppRelease(val version: String, val url: String, val size: Long, val sha256: String?)

internal fun parseAppRelease(json: JSONObject, installedVersion: String): AppRelease? {
    if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
    val tag = json.optString("tag_name")
    val version = tag.removePrefix("v")
    val published = versionParts(version) ?: return null
    val installed = versionParts(installedVersion) ?: return null
    val firstDifference = published.indices.firstOrNull { published[it] != installed[it] } ?: return null
    if (published[firstDifference] < installed[firstDifference]) return null

    val assets = json.optJSONArray("assets") ?: return null
    val url = "https://github.com/$Repository/releases/download/$tag/$ApkName"
    for (index in 0 until assets.length()) {
        val asset = assets.optJSONObject(index) ?: continue
        if (asset.optString("name") != ApkName || asset.optString("browser_download_url") != url) continue
        val size = asset.optLong("size")
        if (size !in 1..MaxApkSize) return null
        val digest = if (asset.isNull("digest")) "" else asset.optString("digest")
        if (digest.isNotEmpty() && !digest.matches(Regex("sha256:[a-fA-F0-9]{64}"))) return null
        return AppRelease(version, url, size, digest.removePrefix("sha256:").ifEmpty { null })
    }
    return null
}

private fun versionParts(value: String): List<Int>? {
    if (!value.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))) return null
    return value.split('.').map { it.toIntOrNull() ?: return null }
}

internal sealed interface UpdateStatus {
    val release: AppRelease

    data class Available(override val release: AppRelease, val error: String? = null) : UpdateStatus
    data class Downloading(override val release: AppRelease, val percent: Int) : UpdateStatus
    data class Ready(
        override val release: AppRelease,
        val apk: File,
        val openInstaller: Boolean = true,
        val error: String? = null
    ) : UpdateStatus
}

internal object AppUpdateBridge : UpdateStatusSource {
    private val info = MutableStateFlow(AppUpdateInfo("none"))
    private val requests = MutableStateFlow(0L)
    val checkRequests = requests.asStateFlow()

    override fun current(): AppUpdateInfo = info.value
    override fun triggerCheck() { requests.update { it + 1 } }

    fun publish(status: UpdateStatus?) {
        info.value = when (status) {
            null -> AppUpdateInfo("none")
            is UpdateStatus.Available -> AppUpdateInfo("available", status.release.version, error = status.error)
            is UpdateStatus.Downloading -> AppUpdateInfo("downloading", status.release.version, percent = status.percent)
            is UpdateStatus.Ready -> AppUpdateInfo("ready", status.release.version, error = status.error)
        }
    }
}

internal class AppUpdates(application: Application) : AndroidViewModel(application) {
    private val packages = application.packageManager
    private val packageName = application.packageName
    private val installed = packages.getPackageInfo(packageName, 0)
    private val directory = File(application.cacheDir, "updates")
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()
    private val state = MutableStateFlow<UpdateStatus?>(null)
    val status = state.asStateFlow()
    private var nextCheck = 0L
    private var dismissedVersion: String? = null

    private fun setStatus(next: UpdateStatus?) {
        state.value = next
        AppUpdateBridge.publish(next)
    }

    fun check(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (state.value != null || (!force && now < nextCheck)) return
        nextCheck = now + TimeUnit.MINUTES.toMillis(1)
        viewModelScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { latestRelease() }
                nextCheck = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(15)
                if (release != null && (force || release.version != dismissedVersion)) {
                    setStatus(UpdateStatus.Available(release))
                }
            } catch (_: IOException) {
                // An offline schedule remains usable. Try again on a later resume.
            } catch (_: JSONException) {
                // A malformed response cannot offer an update.
            }
        }
    }

    fun dismiss() {
        val current = state.value ?: return
        if (current is UpdateStatus.Downloading) return
        if (current is UpdateStatus.Ready) current.apk.delete()
        dismissedVersion = current.release.version
        setStatus(null)
    }

    fun download() {
        val available = state.value as? UpdateStatus.Available ?: return
        val release = available.release
        setStatus(UpdateStatus.Downloading(release, 0))
        viewModelScope.launch {
            val apk = try {
                withContext(Dispatchers.IO) { downloadApk(release) }
            } catch (_: IOException) {
                setStatus(UpdateStatus.Available(release, "Не удалось скачать или проверить APK. Попробуйте ещё раз."))
                return@launch
            }
            setStatus(UpdateStatus.Ready(release, apk))
        }
    }

    fun installerRequested(ready: UpdateStatus.Ready) {
        setStatus(ready.copy(openInstaller = false, error = null))
    }

    fun installationUnavailable(ready: UpdateStatus.Ready) {
        setStatus(
            if (ready.apk.isFile) ready.copy(error = "Не удалось открыть установку. Попробуйте ещё раз.")
            else UpdateStatus.Available(ready.release, "Файл обновления удалён. Скачайте его ещё раз.")
        )
    }

    private fun latestRelease(): AppRelease? {
        val request = Request.Builder().url("https://api.github.com/repos/$Repository/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        return client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub HTTP ${response.code}")
            parseAppRelease(JSONObject(response.body.string()), installed.versionName.orEmpty())
        }
    }

    private suspend fun downloadApk(release: AppRelease): File {
        directory.mkdirs()
        val partial = File.createTempFile("aktime-", ".apk", directory)
        val apk = File(directory, ApkName)
        try {
            val request = Request.Builder().url(release.url).build()
            val digest = MessageDigest.getInstance("SHA-256")
            client.newBuilder().callTimeout(3, TimeUnit.MINUTES).build().newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("APK HTTP ${response.code}")
                response.body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        var percent = 0
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            if (total > release.size) throw IOException("Unexpected APK size")
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            val progress = (total * 100 / release.size).toInt().coerceAtMost(99)
                            if (progress != percent) {
                                percent = progress
                                setStatus(UpdateStatus.Downloading(release, percent))
                            }
                        }
                        if (total != release.size) throw IOException("Incomplete APK")
                    }
                }
            }
            if (release.sha256 != null &&
                !digest.digest().joinToString("") { "%02x".format(it) }.equals(release.sha256, ignoreCase = true)
            ) throw IOException("APK checksum mismatch")
            val info = packages.getPackageArchiveInfo(partial.path, signingFlags())
            if (!verifyDownloadedApk(info, packageName, release.version, installed.buildNumber())) {
                throw IOException("APK does not validly update the installed app")
            }
            if (!partial.renameTo(apk)) throw IOException("Could not save verified APK")
            return apk
        } finally {
            partial.delete()
        }
    }
}

@Suppress("DEPRECATION")
private fun signingFlags(): Int =
    if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
    else PackageManager.GET_SIGNATURES

internal fun verifyDownloadedApk(
    info: PackageInfo?,
    expectedPackage: String,
    expectedVersion: String,
    installedBuild: Long,
    expectedCertSha256: String = OfficialCertSha256
): Boolean {
    if (info == null || info.packageName != expectedPackage ||
        info.versionName != expectedVersion || info.buildNumber() <= installedBuild
    ) return false
    return matchesPinnedSigner(info.signerSha256s(), expectedCertSha256)
}

internal fun matchesPinnedSigner(signers: Set<String>, expectedCertSha256: String): Boolean =
    signers.size == 1 && signers.first().equals(expectedCertSha256, ignoreCase = true)

@Suppress("DEPRECATION")
private fun PackageInfo.signerSha256s(): Set<String> {
    val certs = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return certs?.map { cert ->
        MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }?.toSet().orEmpty()
}

@Suppress("DEPRECATION")
private fun PackageInfo.buildNumber(): Long =
    if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

class UpdateFileProvider : FileProvider()

internal fun updateInstallIntent(context: Context, apk: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
    return Intent(Intent.ACTION_VIEW).setDataAndType(uri, ApkType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
