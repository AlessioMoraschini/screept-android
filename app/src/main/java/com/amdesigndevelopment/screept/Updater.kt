package com.amdesigndevelopment.screept

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * New versions, from the releases on GitHub. It asks only when the user presses the button or has turned the automatic updates on, and goes
 * through the proxy of the chat when there is one. GitHub is not trusted: an APK is installed only if it is signed like this app, and newer.
 */
class Updater(private val app: App) {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object Latest : State
        data class Downloading(val version: String, val percent: Int) : State
        data class Ready(val version: String) : State
        data class Failed(val why: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = AtomicBoolean()
    private val dir = File(app.cacheDir, "update")
    private val apk = File(dir, "new.apk")
    private val prefs get() = app.chat.prefs

    /** Called often (opening the app, the alarm in the background): does something once a day at most */
    fun tick() {
        if (!prefs.autoUpdate.on) return
        if (state.value is State.Ready) return Unit.also { installQuietly() }
        if (state.value == State.Idle && apk.isFile) return found()
        val now = System.currentTimeMillis() / 1000
        if (now - prefs.updateChecked.value in 0 until DAY_SECONDS) return
        check(true)
    }

    /** Downloaded before Android ended the app: still ready. Half of one, or the one installed meanwhile, is not */
    private fun found() {
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (isOurs()) app.packageManager.getPackageArchiveInfo(apk.path, 0)?.versionName?.let { state.value = State.Ready(it) }
                if (state.value !is State.Ready) dir.deleteRecursively()
            } finally {
                busy.set(false)
            }
        }
    }

    fun check(alone: Boolean = false) {
        val proxy = try { app.chat.proxy() } catch (e: IOException) { return } // closed: whether there is a proxy is not known yet
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                state.value = State.Checking
                val release = JSONObject(open(LATEST, proxy).use { it.read(MAX_ANSWER) }.toString(Charsets.UTF_8))
                prefs.updateChecked.value = (System.currentTimeMillis() / 1000).toInt()
                val version = release.getString("tag_name").removePrefix("v")
                if (!isNewer(version, BuildConfig.VERSION_NAME)) {
                    dir.deleteRecursively()
                    state.value = State.Latest
                    return@launch
                }
                download(release, version, proxy)
                state.value = State.Ready(version)
                if (alone && !installQuietly()) app.chat.notifier.update(version)
            } catch (e: Exception) {
                dir.deleteRecursively()
                // alone it says nothing: it tries again in one hour
                if (alone) prefs.updateChecked.value = (System.currentTimeMillis() / 1000 - DAY_SECONDS + 3600).toInt()
                state.value = if (alone) State.Idle else State.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                busy.set(false)
            }
        }
    }

    private fun download(release: JSONObject, version: String, proxy: Proxy?) {
        val assets = release.getJSONArray("assets")
        val asset = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") }
            ?: throw IOException(app.getString(R.string.update_bad))
        val size = asset.getLong("size")
        if (size !in 1..MAX_APK) throw IOException(app.getString(R.string.update_bad))
        dir.deleteRecursively()
        dir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        open(asset.getString("browser_download_url"), proxy).use { from ->
            apk.outputStream().use { to ->
                from.copy(to, size) { part, count, done ->
                    digest.update(part, 0, count)
                    state.value = State.Downloading(version, (done * 100 / size).toInt())
                }
            }
        }
        val sum = "sha256:" + digest.digest().joinToString("") { "%02x".format(it) }
        val wanted = asset.optString("digest")
        if (apk.length() != size || wanted.startsWith("sha256:") && !wanted.equals(sum, true) || !isOurs()) throw IOException(app.getString(R.string.update_bad))
    }

    /** Same app, same signature, newer. Android checks it again when it installs */
    private fun isOurs(): Boolean {
        val pm = app.packageManager
        val new = pm.getPackageArchiveInfo(apk.path, signatures) ?: return false
        val own = pm.getPackageInfo(app.packageName, signatures)
        val signer = signers(own)
        return new.packageName == app.packageName && PackageInfoCompat.getLongVersionCode(new) > PackageInfoCompat.getLongVersionCode(own) &&
            signer.isNotEmpty() && signers(new) == signer
    }

    @Suppress("DEPRECATION") // the newer flag gives nothing for a file on Android 9; who installs checks the signature by itself anyway
    private val signatures = PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo): Set<String> = p.signatures.orEmpty().map { it.toCharsString() }.toSet()

    private fun open(address: String, proxy: Proxy?): InputStream {
        val url = URL(address)
        if (url.protocol != "https" || url.host != "github.com" && url.host != "api.github.com") throw IOException(app.getString(R.string.update_bad))
        val c = (if (proxy == null) url.openConnection() else url.openConnection(proxy)) as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "ScreepT") // the one of Android names the phone
        if (c.responseCode != 200) throw IOException("The site answered " + c.responseCode)
        return c.inputStream
    }

    private fun InputStream.read(max: Long) = ByteArrayOutputStream().also { copy(it, max) { _, _, _ -> } }.toByteArray()

    private fun InputStream.copy(to: OutputStream, max: Long, each: (ByteArray, Int, Long) -> Unit) {
        val part = ByteArray(32 * 1024)
        var done = 0L
        while (true) {
            val count = read(part)
            if (count < 0) return
            done += count
            if (done > max) throw IOException(app.getString(R.string.update_bad))
            to.write(part, 0, count)
            each(part, count, done)
        }
    }

    val allowed get() = app.packageManager.canRequestPackageInstalls()

    /** Without questions, when nobody is looking and nothing would be lost: the installation ends the app. Android allows it from 12 on */
    private fun installQuietly(): Boolean {
        if (Build.VERSION.SDK_INT < 31 || app.visible || !allowed || !app.chat.vault.opensAlone || !app.chat.canRestart()) return false
        install()
        return true
    }

    fun install() {
        scope.launch {
            try {
                if (!isOurs()) throw IOException(app.getString(R.string.update_bad)) // the cache may have been emptied
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                params.setSize(apk.length())
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("ScreepT", 0, apk.length()).use { to ->
                        apk.inputStream().use { it.copyTo(to) }
                        session.fsync(to)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0 // Android writes the result in it
                    session.commit(PendingIntent.getBroadcast(app, id, Intent(app, Result::class.java), flags).intentSender)
                }
            } catch (e: Exception) {
                state.value = State.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** What Android says of the installation. When it goes well this process is not there any more */
    class Result : BroadcastReceiver() {
        @SuppressLint("UnsafeIntentLaunch") // it comes from Android: the receiver is not exported
        override fun onReceive(context: Context, intent: Intent) {
            val app = context.applicationContext as App
            val ready = app.updater.state.value as? State.Ready
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                    if (app.visible) context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    else if (ready != null) app.chat.notifier.update(ready.version)
                }
                PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {} // done, or the user said no: it stays ready
                else -> app.updater.state.value = State.Failed(app.getString(R.string.update_failed, status))
            }
        }
    }

    companion object {
        private const val LATEST = "https://api.github.com/repos/AlessioMoraschini/screept-android/releases/latest"
        private const val DAY_SECONDS = 86_400
        private const val MAX_ANSWER = 1L shl 20
        private const val MAX_APK = 64L shl 20

        /** 0.10.0 is newer than 0.9.1; what is not made of numbers is never newer */
        fun isNewer(version: String, than: String): Boolean {
            val a = numbers(version) ?: return false
            val b = numbers(than) ?: return false
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (d != 0) return d > 0
            }
            return false
        }

        private fun numbers(v: String): List<Int>? = v.split('.').map { it.toIntOrNull() ?: return null }
    }
}
