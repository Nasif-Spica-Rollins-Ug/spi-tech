package com.spitech.abbie

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Downloads updates from the authenticated Spi_tech manifest and verifies checksum and signing certificate. */
object AbbieUpdateManager {
    data class Release(val version: String, val notes: String, val downloadUrl: String, val versionCode: Int, val sha256: String)

    fun downloadAndInstall(context: Context, release: Release, callback: (String) -> Unit) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                if (!release.downloadUrl.startsWith("https://")) throw SecurityException("Update URL must use HTTPS.")
                val installedVersion = versionCode(context.packageManager.getPackageInfo(context.packageName, 0))
                if (release.versionCode.toLong() <= installedVersion)
                    throw IllegalStateException("No newer Abbie version is available.")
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
                val actualSha256 = sha256(apk.readBytes())
                if (!actualSha256.equals(release.sha256, ignoreCase = true))
                    throw SecurityException("Downloaded APK checksum does not match the trusted update manifest.")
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

    fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else PackageInfo::class.java.getField("versionCode").getInt(info).toLong()

    private fun signatureFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager::class.java.getField("GET_SIGNATURES").getInt(null)

    private fun signatures(info: PackageInfo): Array<android.content.pm.Signature> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptyArray()
            return if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.signingCertificateHistory
        }
        val legacy = PackageInfo::class.java.getField("signatures").get(info) as? Array<*> ?: return emptyArray()
        return legacy.filterIsInstance<android.content.pm.Signature>().toTypedArray()
    }

    private fun verifyInstalledSignature(context: Context, apk: File) {
        val flags = signatureFlags()
        val archive = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IllegalStateException("Android could not read the APK.")
        if (archive.packageName != context.packageName) throw SecurityException("This APK is not Abbie.")
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        val trusted = signatures(installed).map { sha256(it.toByteArray()) }.toSet()
        val candidate = signatures(archive).map { sha256(it.toByteArray()) }.toSet()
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
            val confirmation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                intent?.extras?.get(Intent.EXTRA_INTENT) as? Intent
            }
            confirmation?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (confirmation != null) context.startActivity(confirmation)
        } else {
            val message = if (status == android.content.pm.PackageInstaller.STATUS_SUCCESS)
                "Abbie update installed." else "Android could not install the Abbie update. Your current version is unchanged."
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
}
