package `in`.home.tvremote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.InputStream

/** Keeps a video going to the TV while this phone is locked or used for something else, and stops when the TV is done with it. */
class VideoService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var awake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    /** How long the TV may ask for nothing before this stops. A video can be left paused over dinner and still carry on. */
    private val patience get() = when (player.showing.value) {
        Showing.Playing, Showing.Paused -> 2 * 3_600_000L
        Showing.Ended, Showing.CannotPlay, Showing.NoAnswer -> 30_000L
        Showing.Starting, Showing.Turning, null -> IDLE
    }
    private val check = object : Runnable {
        override fun run() { if ((server?.idleMillis ?: IDLE) >= patience) stopSelf() else main.postDelayed(this, 30_000) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(1, notification)
        if (awake == null) {
            awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tvremote:video").apply { setReferenceCounted(false); acquire(4 * 3_600_000L) }
            @Suppress("DEPRECATION") // its replacement only works while the screen is on
            wifi = getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tvremote:video").apply { setReferenceCounted(false); acquire() }
        }
        main.removeCallbacks(check)
        check.run()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(check)
        awake?.release()
        wifi?.release()
        server?.close()
        server = null
    }

    private fun notification(): Notification {
        val words = inLanguage(getSharedPreferences("app", MODE_PRIVATE).getString("language", "").orEmpty())
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("video", words.getString(R.string.video), NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, "video").setSmallIcon(R.drawable.ic_play).setContentTitle(words.getString(R.string.playing_on_tv))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).setOngoing(true).build()
    }

    companion object {
        private const val IDLE = 10 * 60_000L
        @Volatile private var server: VideoServer? = null

        /** Outlives the app's screens, so coming back to the app finds the video still under control. */
        val player: VideoPlayer = CastPlayer(CoroutineScope(SupervisorJob() + Dispatchers.Default))

        /** Gets a video ready for the TV, or returns null if it can't be read. May take a moment, so not for the main thread. */
        fun send(context: Context, video: Uri): SentVideo? {
            val file = PhoneVideo.find(context, video) ?: return null
            val ready = VideoServer(file)
            server?.close()
            server = ready
            // Passing the video along keeps this app allowed to read it after the screen that shared it has closed.
            context.startForegroundService(Intent(context, VideoService::class.java).setData(video).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            return ready
        }
    }
}

private class PhoneVideo(private val context: Context, private val uri: Uri, override val name: String, override val type: String, override val size: Long) : VideoFile {
    override fun open(from: Long): InputStream {
        val file = context.contentResolver.openFileDescriptor(uri, "r") ?: throw java.io.IOException("gone")
        return ParcelFileDescriptor.AutoCloseInputStream(file).also { it.channel.position(from) }
    }

    companion object {
        fun find(context: Context, uri: Uri): PhoneVideo? = runCatching {
            if (uri.scheme != "content") return null // a file path could point at this app's own private files
            val files = context.contentResolver
            // Not a real file, such as one still in the cloud: it can't be read from the middle.
            val size = files.openFileDescriptor(uri, "r")!!.use { it.statSize }
            if (size <= 0) return null
            val name = files.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "video"
            PhoneVideo(context, uri, if ('.' in name) name else "$name.mp4", files.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4", size)
        }.getOrNull()
    }
}
