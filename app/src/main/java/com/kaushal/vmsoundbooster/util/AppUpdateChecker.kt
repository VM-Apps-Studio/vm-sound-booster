package com.kaushal.vmsoundbooster.util

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.ProgressBar
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.kaushal.vmsoundbooster.BuildConfig
import com.kaushal.vmsoundbooster.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * VM Apps Studio Hybrid In-App Auto-Update checker.
 * Strictly user-initiated: checks versions.json and downloads/installs only when the user taps.
 */
object AppUpdateChecker {

    const val APP_KEY = "vm-sound-booster"
    const val MANIFEST_URL =
        "https://raw.githubusercontent.com/VM-Apps-Studio/vm-app-releases/main/versions.json"

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val UPDATE_DIR = "updates"
    private const val UPDATE_APK_NAME = "vm-sound-booster-update.apk"

    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val releaseNotes: String
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    fun checkAndPrompt(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        activeJob?.cancel()

        val checkingDialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_title)
            .setMessage(R.string.update_checking)
            .setView(ProgressBar(activity).apply { isIndeterminate = true })
            .setCancelable(true)
            .setOnCancelListener { activeJob?.cancel() }
            .show()

        activeJob = scope.launch {
            val result = withContext(Dispatchers.IO) { fetchLatestInfo() }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            if (checkingDialog.isShowing) checkingDialog.dismiss()

            result.onSuccess { info ->
                if (info.versionCode > BuildConfig.VERSION_CODE && info.apkUrl.isNotBlank()) {
                    showUpdateAvailableDialog(activity, info)
                } else {
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.update_title)
                        .setMessage(activity.getString(R.string.update_up_to_date_fmt, BuildConfig.VERSION_NAME))
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }.onFailure { err ->
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.update_title)
                    .setMessage(activity.getString(R.string.update_check_failed_fmt, err.localizedMessage ?: ""))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun fetchLatestInfo(): Result<UpdateInfo> = runCatching {
        val url = URL(MANIFEST_URL)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
        }
        try {
            val code = conn.responseCode
            check(code in 200..299) { "HTTP $code" }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(body)
            val appObj = root.optJSONObject(APP_KEY)
                ?: error("Missing entry: $APP_KEY")
            UpdateInfo(
                versionCode = appObj.getInt("versionCode"),
                versionName = appObj.optString("versionName", appObj.getInt("versionCode").toString()),
                apkUrl = appObj.getString("apkUrl"),
                releaseNotes = appObj.optString("releaseNotes", "")
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun showUpdateAvailableDialog(activity: Activity, info: UpdateInfo) {
        val msg = buildString {
            append(activity.getString(R.string.update_available_msg_fmt, BuildConfig.VERSION_NAME, info.versionName))
            if (info.releaseNotes.isNotBlank()) {
                append("\n\n")
                append(info.releaseNotes)
            }
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_available_title)
            .setMessage(msg)
            .setPositiveButton(R.string.update_download_install) { _, _ ->
                downloadAndInstall(activity, info)
            }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun downloadAndInstall(activity: Activity, info: UpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return

        val progressDialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_downloading_title)
            .setMessage(activity.getString(R.string.update_downloading_msg_fmt, info.versionName))
            .setView(ProgressBar(activity).apply { isIndeterminate = true })
            .setCancelable(false)
            .show()

        activeJob = scope.launch {
            val dl = withContext(Dispatchers.IO) { downloadApk(activity, info.apkUrl) }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            if (progressDialog.isShowing) progressDialog.dismiss()

            dl.onSuccess { file ->
                promptInstallApk(activity, file)
            }.onFailure { err ->
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.update_title)
                    .setMessage(activity.getString(R.string.update_download_failed_fmt, err.localizedMessage ?: ""))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun downloadApk(activity: Activity, apkUrl: String): Result<File> = runCatching {
        val dir = File(activity.cacheDir, UPDATE_DIR).apply { if (!exists()) mkdirs() }
        val outFile = File(dir, UPDATE_APK_NAME)
        if (outFile.exists()) outFile.delete()

        var currentUrl = apkUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        try {
            while (redirects < 6) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                }
                val code = c.responseCode
                if (code in 300..399) {
                    val next = c.getHeaderField("Location") ?: error("Redirect missing Location")
                    c.disconnect()
                    currentUrl = next
                    redirects++
                    continue
                }
                check(code in 200..299) { "HTTP $code" }
                conn = c
                break
            }
            val active = conn ?: error("Too many redirects")
            active.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            check(outFile.length() > 0L) { "Empty APK file" }
            outFile
        } finally {
            conn?.disconnect()
        }
    }

    private fun promptInstallApk(activity: Activity, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_install_perm_title)
                .setMessage(R.string.update_install_perm_msg)
                .setPositiveButton(R.string.update_open_settings) { _, _ ->
                    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${activity.packageName}")
                    }
                    activity.startActivity(intent)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }

        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(installIntent)
    }
}
