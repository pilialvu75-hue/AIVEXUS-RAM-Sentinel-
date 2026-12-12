package com.aivexus.ramsentinel

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal object SentinelUpdater {
    private const val FEED = "https://api.github.com/repos/pilialvu75-hue/AIVEXUS-RAM-Sentinel-/releases?per_page=20"
    private const val FEED_MAX = 512 * 1024L
    private val ASSET_HOSTS = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    private const val USER_AGENT = "AIVEXUS-RAM-Sentinel"

    data class Offer(val versionCode: Long, val url: String, val size: Long, val hash: String)
    @Suppress("DEPRECATION")
    fun latest(context: Context): Offer? {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        val releases = JSONArray(open(FEED, setOf("api.github.com")) { input ->
            ByteArrayOutputStream().also { out -> copy(input, FEED_MAX) { b, n -> out.write(b, 0, n) } }
                .toString("UTF-8")
        })
        return (0 until releases.length()).mapNotNull { index ->
            val release = releases.optJSONObject(index) ?: return@mapNotNull null
            if (release.optBoolean("draft", true) || !release.optBoolean("prerelease", false)) return@mapNotNull null
            val tag = release.optString("tag_name")
            val build = SentinelUpdatePolicy.build(tag)?.takeIf { it > installed } ?: return@mapNotNull null
            val assets = release.optJSONArray("assets") ?: return@mapNotNull null
            val asset = (0 until assets.length()).mapNotNull(assets::optJSONObject)
                .singleOrNull { it.optString("name") == SentinelUpdatePolicy.APK } ?: return@mapNotNull null
            if (asset.optString("state") != "uploaded") return@mapNotNull null
            val size = asset.optLong("size").takeIf { it in 1..SentinelUpdatePolicy.MAX_BYTES } ?: return@mapNotNull null
            val hash = SentinelUpdatePolicy.digest(asset.optString("digest")) ?: return@mapNotNull null
            val url = SentinelUpdatePolicy.assetUrl(tag)
            if (asset.optString("browser_download_url") != url) return@mapNotNull null
            Offer(build, url, size, hash)
        }.maxByOrNull { it.versionCode }
    }

    @Synchronized
    @Suppress("DEPRECATION")
    fun downloadVerified(context: Context, offer: Offer): android.net.Uri {
        val directory = File(context.cacheDir, "sentinel-updates").also { check(it.isDirectory || it.mkdirs()) }
        val tmp = File(directory, "candidate.apk")
        val apk = File(directory, SentinelUpdatePolicy.APK)
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val size = open(offer.url, ASSET_HOSTS) { input ->
                tmp.outputStream().buffered().use { out ->
                    copy(input, offer.size) { bytes, n ->
                        digest.update(bytes, 0, n)
                        out.write(bytes, 0, n)
                    }
                }
            }
            check(size == offer.size && hex(digest.digest()) == offer.hash) { "Download incompleto o non integro." }
            val pm = context.packageManager
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val current = pm.getPackageInfo(context.packageName, flags)
            val candidate = pm.getPackageArchiveInfo(tmp.absolutePath, flags)
                ?: error("Il pacchetto non è un APK leggibile.")
            check(SentinelUpdatePolicy.accept(
                current.longVersionCode, offer.versionCode, candidate.longVersionCode, candidate.packageName,
                ((candidate.applicationInfo?.flags ?: ApplicationInfo.FLAG_DEBUGGABLE) and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                signerDigests(current), signerDigests(candidate)
            )) { "Versione o firma dell'APK non compatibile." }
            check(tmp.renameTo(apk)) { "Impossibile salvare il pacchetto verificato." }
            return FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
        } finally {
            tmp.delete()
        }
    }

    private fun signerDigests(info: PackageInfo): Set<String> = info.signingInfo?.apkContentsSigners.orEmpty()
        .map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun copy(input: InputStream, limit: Long, write: (ByteArray, Int) -> Unit): Long {
        val bytes = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            check(!Thread.currentThread().isInterrupted) { "Operazione interrotta." }
            val count = input.read(bytes)
            if (count < 0) return total
            if (count == 0) continue
            total += count
            check(total <= limit) { "Limite del download superato." }
            write(bytes, count)
        }
    }

    private fun <T> open(initial: String, hosts: Set<String>, read: (InputStream) -> T): T {
        var url = URL(initial)
        repeat(5) {
            check(url.protocol == "https" && url.host in hosts && url.userInfo == null &&
                (url.port == -1 || url.port == 443)) { "Indirizzo di aggiornamento non autorizzato." }
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", USER_AGENT)
                if (url.host == "api.github.com") connection.setRequestProperty("Accept", "application/vnd.github+json")
                when (connection.responseCode) {
                    200 -> return connection.inputStream.buffered().use(read)
                    301, 302, 303, 307, 308 ->
                        url = URL(url, connection.getHeaderField("Location") ?: error("Reindirizzamento non valido."))
                    else -> error("Canale aggiornamenti non raggiungibile.")
                }
            } finally { connection.disconnect() }
        }
        error("Troppi reindirizzamenti.")
    }
}
