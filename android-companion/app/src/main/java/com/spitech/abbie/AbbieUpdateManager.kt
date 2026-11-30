package com.spitech.abbie

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Checks the project's official GitHub Releases and installs only APKs signed by this app's current key. */
object AbbieUpdateManager {
    data class Release(val version: String, val notes: String, val downloadUrl: String, val versionCode: Int)

    fun check(context: Context, callback: (String, Release?) -> Unit) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://api.github.com/repos/Nasif-Spica-Rollins-Ug/Spi-tech/releases/latest").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 12000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Abbie-Android")
                }
                if (connection.responseCode !in 200..299) throw IllegalStateException("GitHub returned HTTP ${connection.responseCode}.")
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val assets = json.optJSONArray("assets") ?: throw IllegalStateException("The release has no APK asset.")
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", true)) { apkUrl = asset.optString("browser_download_url"); break }
                }
                val url = apkUrl?.takeIf { it.startsWith("https://github.com/") }
                    ?: throw IllegalStateException("The latest release does not contain a trusted APK download.")
                val tag = json.optString("tag_name").removePrefix("v")
                val code = tag.split(".").take(3).map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
                    .let { parts -> (parts.getOrElse(0) { 0 } * 10000) + (parts.getOrElse(1) { 0 } * 100) + parts.getOrElse(2) { 0 } }
                val release = Release(tag, json.optString("body").take(3000), url, code)
                val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
                val result = if (code > 0 && code <= context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt())
                    "Abbie is up to date (installed version $current)." else "Update available: version $tag (installed $current)."
                callback(result, if (code > context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()) release else null)
            } catch (error: Exception) {
                callback("Update check failed: ${error.message ?: "network error"}.", null)
            } finally { connection?.disconnect() }
        }.start()
    }

    fun downloadAndInstall(context: Context, release: Release, callback: (String) -> Unit) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Abbie-Android")
                }
                if (connection.responseCode !in 200..299) throw IllegalStateException("APK download failed (HTTP ${connection.responseCode}).")
                val apk = File(context.cacheDir, "abbie-update.apk")
                connection.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
                if (apk.length() < 500_000L) throw IllegalStateException("The downloaded APK is incomplete.")
                verifyInstalledSignature(context, apk)
                val installer = context.packageManager.packageInstaller
                val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(context.packageName)
                val sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.openWrite("abbie-update.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { input -> input.copyTo(output) }
                        session.fsync(output)
                    }
                    val intent = Intent(context, AbbieUpdateInstallReceiver::class.java)
                    val pending = android.app.PendingIntent.getBroadcast(
                        context, sessionId, intent,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                    )
                    session.commit(pending.intentSender)
                }
                callback("Verified update downloaded. Android will ask you to confirm installation.")
            } catch (error: Exception) {
                callback("Update not installed: ${error.message ?: "verification or download failed"}.")
            } finally { connection?.disconnect() }
        }.start()
    }

    private fun verifyInstalledSignature(context: Context, apk: File) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IllegalStateException("Android could not read the APK.")
        if (archive.packageName != context.packageName) throw SecurityException("This APK is not Abbie.")
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        val installedSignatures = if (Build.VERSION.SDK_INT >= 28)
            installed.signingInfo?.apkContentsSigners else installed.signatures
        val archiveSignatures = if (Build.VERSION.SDK_INT >= 28)
            archive.signingInfo?.apkContentsSigners else archive.signatures
        val trusted = installedSignatures?.map { sha256(it.toByteArray()) }?.toSet().orEmpty()
        val candidate = archiveSignatures?.map { sha256(it.toByteArray()) }?.toSet().orEmpty()
        if (trusted.isEmpty() || candidate.intersect(trusted).isEmpty())
            throw SecurityException("APK signing certificate does not match this installed Abbie.")
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }
}

class AbbieUpdateInstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val status = intent?.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, android.content.pm.PackageInstaller.STATUS_FAILURE)
            ?: android.content.pm.PackageInstaller.STATUS_FAILURE
        if (status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = if (Build.VERSION.SDK_INT >= 33)
                intent?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else @Suppress("DEPRECATION") (intent?.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent)
            confirmation?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (confirmation != null) context.startActivity(confirmation)
        } else {
            val message = if (status == android.content.pm.PackageInstaller.STATUS_SUCCESS)
                "Abbie update installed." else "Android could not install the Abbie update. Your current version is unchanged."
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
}
