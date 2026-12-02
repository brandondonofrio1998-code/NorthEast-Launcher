package com.northeast.updater

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * One update check: download the release list, and for each NorthEast app with a newer version,
 * download it, verify it, and install it silently. Runs on a background thread (UpdateJobService).
 *
 * Every download must pass all of these before Android is even asked to install it:
 * 1. it came over HTTPS from github.com or GitHub's download hosts;
 * 2. its SHA-256 matches the release list;
 * 3. its package name and version code match the release list;
 * 4. it's signed by the NorthEast release key ([RELEASE_CERT_SHA256]) and by the same key as the installed app.
 * Android then checks the signature again itself and refuses any update not signed with the same key.
 */
class Updater(private val context: Context) {

    fun check(): String {
        val listText = Net.getText(MANIFEST_URL, maxBytes = 64 * 1024)
        val manifest = UpdateManifest.parse(listText)
        val installed = UpdatePlanner.MANAGED.associateWith { installedVersion(it) }
        val plan = UpdatePlanner.plan(manifest, installed)
        if (plan.isEmpty()) {
            return "Up to date (" + installed.entries.joinToString { "${it.key.substringAfterLast('.')} ${it.value ?: "-"}" } + ")"
        }
        val results = plan.map { entry ->
            try {
                install(entry)
            } catch (e: Exception) {
                Log.w(TAG, "Update of ${entry.packageName} failed", e)
                "${entry.packageName} ${entry.versionName}: failed (${e.message})"
            }
        }
        return results.joinToString("; ")
    }

    private fun install(entry: UpdateManifest.Entry): String {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val apk = File(dir, "${entry.packageName}.apk")
        val sha = Net.download(entry.url, apk, maxBytes = 100L * 1024 * 1024)
        require(sha == entry.sha256) { "checksum doesn't match the release list" }
        verifyApk(apk, entry)

        Log.i(TAG, "Installing ${entry.packageName} ${entry.versionName}")
        Status.record(context, "Installing ${entry.packageName} ${entry.versionName}")
        val status = commitSession(apk, entry.packageName)
        apk.delete()
        return "${entry.packageName} ${entry.versionName}: $status"
    }

    private fun verifyApk(apk: File, entry: UpdateManifest.Entry) {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val archive = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw IOException("not a valid app file")
        require(archive.packageName == entry.packageName) { "package name doesn't match" }
        require(archive.longVersionCode == entry.versionCode) { "version doesn't match" }
        val newSigners = signerDigests(archive.signingInfo)
        require(newSigners == setOf(RELEASE_CERT_SHA256)) { "not signed with the NorthEast release key" }
        val installed = pm.getPackageInfo(entry.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        require(signerDigests(installed.signingInfo) == newSigners) { "signed with a different key than the installed app" }
    }

    private fun signerDigests(info: android.content.pm.SigningInfo?): Set<String> {
        val signers = info?.apkContentsSigners ?: return emptySet()
        return signers.map { sha256Hex(it.toByteArray()) }.toSet()
    }

    /** Installs [apk] and waits for the result (except for our own package: installing it ends this process). */
    private fun commitSession(apk: File, packageName: String): String {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        val latch = CountDownLatch(1)
        pending[sessionId] = latch
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
                .setAction(InstallResultReceiver.ACTION)
                .putExtra(InstallResultReceiver.EXTRA_PACKAGE, packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pending.intentSender)
        }
        if (packageName == context.packageName) return "installing (updater restarts)"
        val done = latch.await(3, TimeUnit.MINUTES)
        pending.remove(sessionId)
        return if (done) results.remove(sessionId) ?: "done" else "no result after 3 minutes"
    }

    private fun installedVersion(packageName: String): Long? = try {
        context.packageManager.getPackageInfo(packageName, 0).longVersionCode
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        const val TAG = "NorthEastUpdater"

        /** The newest release list, on the repository's `updates` branch. */
        const val MANIFEST_URL =
            "https://raw.githubusercontent.com/brandondonofrio1998-code/NorthEast-Launcher/updates/northeast-updates.txt"

        /** SHA-256 of the NorthEast release signing certificate (created 2026-12-01; see docs/RELEASE.md). */
        const val RELEASE_CERT_SHA256 = "8c5101d39cc943f8fccb84865ec30b4c8fc51d503f86824e7f20ac3b77719a25"

        private val pending = ConcurrentHashMap<Int, CountDownLatch>()
        private val results = ConcurrentHashMap<Int, String>()

        /** Called by [InstallResultReceiver]. */
        fun onResult(sessionId: Int, result: String) {
            results[sessionId] = result
            pending[sessionId]?.countDown()
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** HTTPS only, to GitHub only, with size limits. No cookies, no tracking, nothing sent but the request itself. */
object Net {

    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "raw.githubusercontent.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    fun getText(url: String, maxBytes: Int): String {
        val bytes = java.io.ByteArrayOutputStream()
        fetch(url, maxBytes.toLong()) { input -> copyLimited(input, bytes, maxBytes.toLong(), null) }
        return bytes.toString(Charsets.UTF_8.name())
    }

    /** Downloads [url] to [file]; returns the file's SHA-256 (hex). */
    fun download(url: String, file: File, maxBytes: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.outputStream().use { out -> fetch(url, maxBytes) { input -> copyLimited(input, out, maxBytes, digest) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fetch(url: String, maxBytes: Long, read: (java.io.InputStream) -> Unit) {
        var current = URL(url)
        repeat(5) { // follow up to 5 redirects ourselves, checking every host
            checkHost(current)
            val conn = current.openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 20_000
                conn.readTimeout = 60_000
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", "NorthEast-Updater")
                when (val code = conn.responseCode) {
                    in 200..299 -> {
                        if (conn.contentLengthLong > maxBytes) throw IOException("download too large")
                        conn.inputStream.use(read)
                        return
                    }
                    301, 302, 303, 307, 308 -> {
                        val location = conn.getHeaderField("Location") ?: throw IOException("redirect without location")
                        current = URL(current, location)
                    }
                    404 -> throw IOException("not found (no release published yet?)")
                    else -> throw IOException("HTTP $code")
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    private fun checkHost(url: URL) {
        if (url.protocol != "https" || url.host !in ALLOWED_HOSTS) throw IOException("refusing to contact ${url.protocol}://${url.host}")
    }

    private fun copyLimited(input: java.io.InputStream, out: java.io.OutputStream, max: Long, digest: MessageDigest?) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > max) throw IOException("download too large")
            out.write(buffer, 0, n)
            digest?.update(buffer, 0, n)
        }
    }
}
