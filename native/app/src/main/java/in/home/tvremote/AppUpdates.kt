package `in`.home.tvremote

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class UpdateStep { Ready, Downloading, Installing, Failed }
data class Update(val step: UpdateStep, val percent: Int = 0)

/** A version of this app that can be downloaded. */
data class NewVersion(val code: Long, val sha256: String, val size: Long)

/** Null unless it is newer than [mine] and describes a sensible download. */
fun newVersion(listed: String, mine: Long): NewVersion? = try {
    JSONObject(listed).let { NewVersion(it.getLong("versionCode"), it.getString("sha256").lowercase(), it.getLong("size")) }
        .takeIf { it.code > mine && Regex("[0-9a-f]{64}").matches(it.sha256) && it.size in 1..50_000_000 }
} catch (_: JSONException) { null }

/**
 * Looks for a newer version of this app now and then, and installs it when asked. Android itself refuses
 * anything not signed with the same key as the version already here.
 */
class AppUpdates(private val app: Context, private val scope: CoroutineScope) {
    private val _news = MutableStateFlow<Update?>(null)
    val news: StateFlow<Update?> = _news

    private val saved = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val installer get() = app.packageManager.packageInstaller
    private var version: NewVersion? = null

    private val answers = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    _news.value = Update(UpdateStep.Ready) // there to press again if the answer is no
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                PackageInstaller.STATUS_SUCCESS -> Unit // Android closes this version
                PackageInstaller.STATUS_FAILURE_ABORTED -> _news.value = Update(UpdateStep.Ready)
                else -> { Log.i(TAG, "update: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"); _news.value = Update(UpdateStep.Failed) }
            }
        }
    }

    init { ContextCompat.registerReceiver(app, answers, IntentFilter(ANSWER), ContextCompat.RECEIVER_NOT_EXPORTED) }
    fun close() = app.unregisterReceiver(answers)

    /** Whenever the app is opened. Without internet it simply finds nothing. */
    fun look() {
        // Android may close the app when updates are allowed in its settings, so what was asked for is kept.
        val asked = System.currentTimeMillis() - saved.getLong("asked", 0) in 0..600_000
        if (asked) saved.edit { remove("asked") }
        val continues = asked && app.packageManager.canRequestPackageInstalls()
        if (busy() || version != null && !continues) return
        if (!continues && System.currentTimeMillis() - saved.getLong("looked", 0) in 0..LOOK_AGAIN) return
        scope.launch {
            try {
                if (version == null) {
                    val mine = PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(app.packageName, 0))
                    version = withContext(Dispatchers.IO) { newVersion(open("latest/download/latest.json").inputStream.use { it.readBytes().decodeToString() }, mine) }
                    if (version == null) saved.edit { putLong("looked", System.currentTimeMillis()) } // a waiting version is found again next time
                }
                if (version != null) { _news.value = Update(UpdateStep.Ready); if (continues) install() }
            } catch (e: IOException) { Log.i(TAG, "update: $e") }
        }
    }

    private fun busy() = _news.value?.step.let { it == UpdateStep.Downloading || it == UpdateStep.Installing }

    fun install() {
        val version = version ?: return
        if (busy()) return
        if (!app.packageManager.canRequestPackageInstalls()) { // asked once; look() carries on afterwards
            saved.edit(commit = true) { putLong("asked", System.currentTimeMillis()) }
            app.startActivity(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        _news.value = Update(UpdateStep.Downloading)
        scope.launch {
            try { withContext(Dispatchers.IO) { download(version) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.i(TAG, "update: $e"); _news.value = Update(UpdateStep.Failed) }
        }
    }

    private fun download(version: NewVersion) {
        for (old in installer.mySessions) runCatching { installer.abandonSession(old.sessionId) }
        val wanted = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(version.size)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(wanted)
        try {
            installer.openSession(id).use { session ->
                val sha = MessageDigest.getInstance("SHA-256")
                var got = 0L
                session.openWrite("app", 0, version.size).use { out ->
                    open("download/v${version.code}/tv-remote.apk").inputStream.use { from ->
                        val some = ByteArray(65536)
                        while (true) {
                            val n = from.read(some)
                            if (n < 0) break
                            got += n
                            if (got > version.size) throw IOException("too long")
                            sha.update(some, 0, n)
                            out.write(some, 0, n)
                            _news.value = Update(UpdateStep.Downloading, (got * 100 / version.size).toInt())
                        }
                    }
                    session.fsync(out)
                }
                if (got != version.size || sha.digest().joinToString("") { "%02x".format(it) } != version.sha256) throw IOException("damaged download")
                _news.value = Update(UpdateStep.Installing)
                val answer = Intent(ANSWER).setPackage(app.packageName)
                session.commit(PendingIntent.getBroadcast(app, id, answer, PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    private fun open(file: String) = (URL(PLACE + file).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        useCaches = false
        setRequestProperty("User-Agent", "TV Remote")
        if (responseCode != 200) throw IOException("$file: $responseCode")
    }

    private companion object {
        const val TAG = "TvRemote"
        const val PLACE = "https://github.com/rockomax911/tv-remote-app/releases/"
        const val ANSWER = "in.home.tvremote.UPDATE_ANSWER"
        const val LOOK_AGAIN = 3 * 3600_000L
    }
}
