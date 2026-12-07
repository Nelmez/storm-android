package app.storm.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import app.storm.core.GitHubReleases
import app.storm.core.ReleaseInfo
import app.storm.data.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val version: Int) : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data object Downloading : UpdateState
    /** The APK is downloaded; Android needs "install unknown apps" allowed for Storm before it can open the installer. */
    data object NeedsInstallPermission : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Self-update from GitHub Releases. Android always shows its own "Update this app?" screen;
 * an app can't install silently without root. The new APK is signed with the same fixed key, so it installs over this one.
 */
class Updater(private val context: Context, private val settings: Settings) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private val releases = GitHubReleases("Nelmez/storm-android", { settings.githubToken })
    private val apk get() = File(File(context.cacheDir, "updates"), "storm-debug.apk")

    val installedVersion: Int
        get() = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()

    suspend fun check() {
        _state.value = UpdateState.Checking
        _state.value = try {
            val latest = releases.latest()
            when {
                latest == null -> UpdateState.Failed("No release found")
                latest.version > installedVersion -> UpdateState.Available(latest)
                else -> UpdateState.UpToDate(installedVersion)
            }
        } catch (e: java.io.IOException) {
            UpdateState.Failed(e.message ?: "Couldn't reach GitHub")
        }
    }

    /** Downloads the release and opens the Android installer. */
    suspend fun install(release: ReleaseInfo) {
        _state.value = UpdateState.Downloading
        try {
            releases.download(release, apk)
        } catch (e: java.io.IOException) {
            _state.value = UpdateState.Failed(e.message ?: "Download failed")
            return
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsInstallPermission
            context.startActivity(
                Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        openInstaller()
        _state.value = UpdateState.Idle
    }

    /** Called after the user allowed installs: the APK is already downloaded, so just open the installer. */
    fun openInstaller() {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun hasDownloadedApk() = apk.exists()
}
