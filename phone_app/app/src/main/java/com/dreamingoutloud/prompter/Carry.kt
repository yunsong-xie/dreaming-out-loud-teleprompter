package com.dreamingoutloud.prompter

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*

/**
 * Lets a copy go on while the app is off the screen, and shows how far it is. It runs only while a video is being sent:
 * when the last one is done, stopped, or the computer stays away, the connection ends and so does this.
 */
class Carry : Service() {
    companion object {
        private const val ID = 1; private const val END = 2; private const val STOP = "stop"
        @Volatile private var running = false
        /** Only works while the app is on the screen. */
        fun start(c: Context) { if (!running) try { c.startForegroundService(Intent(c, Carry::class.java)); running = true } catch (e: Exception) { android.util.Log.w("prompter", e) } }
    }
    private val ui = Handler(Looper.getMainLooper())
    private val notes by lazy { getSystemService(NotificationManager::class.java).also { n ->
        n.createNotificationChannel(NotificationChannel("copy", "Sending videos", NotificationManager.IMPORTANCE_LOW))
        n.createNotificationChannel(NotificationChannel("end", "Videos sent or paused", NotificationManager.IMPORTANCE_DEFAULT))
    } }
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "prompter:copy").apply { setReferenceCounted(false) } }
    private var last: Any? = null
    private val tick = object : Runnable { override fun run() {
        val l = MainActivity.linked
        if (l == null || !l.sending) { end(l); return }
        awake.acquire(60_000) // runs out by itself if this should ever get stuck
        val p = l.progress(); val now = listOf(p?.title, p?.line, p?.percent, p?.more)
        if (p != null && now != last) { last = now; notes.notify(ID, note(p)) }
        ui.postDelayed(this, 1000)
    } }

    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val l = MainActivity.linked
        if (i?.action == STOP) { l?.cancelAll(); return START_NOT_STICKY }
        notes.cancel(END); startForeground(ID, note(l?.progress()), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        l?.carried = true; ui.removeCallbacks(tick); ui.post(tick)
        return START_NOT_STICKY
    }
    override fun onTimeout(id: Int, type: Int) = end(MainActivity.linked) // Android allows six hours a day
    override fun onDestroy() { ui.removeCallbacks(tick); running = false; MainActivity.linked?.let { it.carried = false; it.rest() }; if (awake.isHeld) awake.release(); super.onDestroy() }

    private fun end(l: Link?) {
        ui.removeCallbacks(tick); val p = l?.progress(); val done = l?.ended.orEmpty()
        if (l != null && !l.visible) {
            if (p != null) notes.notify(END, plain("end", "Paused: “${p.title}”", "Open the app to go on.${p.percent?.let { " $it% is done." } ?: ""}").build())
            else if (done.isNotEmpty()) notes.notify(END, plain("end", if (done.size == 1) done[0] else "${done.size} videos finished", if (done.size == 1) "" else done.joinToString("\n")).build())
        }
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }
    private fun plain(channel: String, title: String, text: String) = Notification.Builder(this, channel).setSmallIcon(R.drawable.send).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE))
    private fun note(p: Link.Progress?): Notification {
        val more = p?.more ?: 0; val title = if (p == null) "Sending videos" else (if (p.moving) "Sending" else "Waiting to send") + " “${p.title}”"
        return plain("copy", title, listOfNotNull(p?.line, if (more > 0) "$more more waiting" else null).joinToString("\n")).setAutoCancel(false).setOngoing(true).setOnlyAlertOnce(true).setStyle(null)
            .setContentText(p?.line ?: "Starting…").setSubText(if (more > 0) "$more more waiting" else null).setProgress(100, p?.percent ?: 0, p?.percent == null)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, if (more > 0) "Stop all" else "Stop", PendingIntent.getService(this, 1, Intent(this, Carry::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build()).build()
    }
}
