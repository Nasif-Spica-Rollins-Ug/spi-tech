package com.spitech.abbie

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Installs a signed update from the public release manifest without retaining the APK in shared storage. */
object AbbieUpdateManager {
    data class Release(val version: String, val notes: String, val downloadUrl: String, val versionCode: Long, val sha256: String)

    fun downloadAndInstall(context: Context, release: Release, callback: (String) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()) {
            callback("Allow Abbie to install updates in Android settings, then tap Install update again.")
            context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        Thread {
            var connection: HttpURLConnection? = null
            var sessionId: Int? = null
            val apk = File(context.cacheDir, "abbie-update.apk")
            try {
                require(release.downloadUrl.startsWith("https://")) { "Update URL must use HTTPS." }
                require(release.sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Update checksum is invalid." }
                val installedVersion = versionCode(context.packageManager.getPackageInfo(context.packageName, 0))
                check(release.versionCode > installedVersion) { "No newer Abbie version is available." }
                apk.delete()
                connection = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Abbie-Android")
                    setRequestProperty("Accept", "application/vnd.android.package-archive")
                }
                check(connection.responseCode in 200..299) { "APK download failed (HTTP ${connection.responseCode})." }
                val maxApkBytes = 150L * 1024L * 1024L
                connection.inputStream.use { input ->
                    apk.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= maxApkBytes) { "Update APK exceeds the 150 MB safety limit." }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(apk.length() >= 500_000L) { "The downloaded APK is incomplete." }
                check(sha256(apk).equals(release.sha256, ignoreCase = true)) {
                    "Downloaded APK checksum does not match the published release."
                }
                verifyInstalledSignature(context, apk)
                val installer = context.packageManager.packageInstaller
                val params = android.content.pm.PackageInstaller.SessionParams(
                    android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(context.packageName)
                sessionId = installer.createSession(params)
                installer.openSession(sessionId!!).use { session ->
                    session.openWrite("abbie-update.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { input -> input.copyTo(output) }
                        session.fsync(output)
                    }
                    val intent = Intent(context, AbbieUpdateInstallReceiver::class.java)
                    val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                        android.app.PendingIntent.FLAG_MUTABLE else 0
                    val pending = android.app.PendingIntent.getBroadcast(
                        context, sessionId!!, intent,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag)
                    session.commit(pending.intentSender)
                }
                // The PackageInstaller session owns its copy after commit; remove the cache copy immediately.
                apk.delete()
                callback("Update verified. Android will now ask you to confirm installation.")
            } catch (error: Exception) {
                try { sessionId?.let { context.packageManager.packageInstaller.abandonSession(it) } } catch (_: Exception) { }
                callback("Update not installed: ${error.message ?: "download or verification failed"}.")
            } finally {
                connection?.disconnect()
                if (apk.exists()) apk.delete()
            }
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
        val trusted = signatures(installed).map { sha256Bytes(it.toByteArray()) }.toSet()
        val candidate = signatures(archive).map { sha256Bytes(it.toByteArray()) }.toSet()
        if (trusted.isEmpty() || candidate.intersect(trusted).isEmpty())
            throw SecurityException("APK signing certificate does not match this installed Abbie.")
    }

    private fun sha256Bytes(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")\n        .digest(bytes).joinToString("") { "%02x".format(it) }\n\n    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

class AbbieUpdateInstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val status = intent?.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS,
            android.content.pm.PackageInstaller.STATUS_FAILURE)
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
