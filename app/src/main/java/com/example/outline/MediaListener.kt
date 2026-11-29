package com.example.outline

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.mutableStateOf

data class Notif(val key: String, val pkg: String, val title: String, val text: String)

/** Shared state the home screen and lock screen read. */
object MediaState {
    var controller: MediaController? = null
    var listener: MediaListener? = null
    val title = mutableStateOf<String?>(null)
    val playing = mutableStateOf(false)
    val notifs = mutableStateOf<List<Notif>>(emptyList())

    fun refresh() {
        val c = controller
        val m = c?.metadata
        title.value = m?.let {
            listOfNotNull(
                it.getString(MediaMetadata.METADATA_KEY_TITLE),
                it.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ).joinToString(" · ").ifBlank { null }
        }
        playing.value = c?.playbackState?.state == PlaybackState.STATE_PLAYING
    }
}

class MediaListener : NotificationListenerService() {
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = MediaState.refresh()
        override fun onPlaybackStateChanged(state: PlaybackState?) = MediaState.refresh()
    }
    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { bind(it) }

    override fun onListenerConnected() {
        MediaState.listener = this
        val msm = getSystemService(MediaSessionManager::class.java)
        val me = ComponentName(this, MediaListener::class.java)
        msm.addOnActiveSessionsChangedListener(sessionsListener, me)
        bind(msm.getActiveSessions(me))
        loadNotifs()
    }

    override fun onListenerDisconnected() {
        if (MediaState.listener === this) MediaState.listener = null
        bind(null)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = loadNotifs()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = loadNotifs()

    fun reload() = loadNotifs()

    /** Swipe left on the lock screen */
    fun dismiss(key: String) {
        try { cancelNotification(key) } catch (e: Exception) { }
    }

    /** Swipe right on the lock screen: hide this app's notifications for a while and snooze this one */
    fun mute(key: String, pkg: String, ms: Long) {
        getSharedPreferences("outline", Context.MODE_PRIVATE).edit()
            .putLong("mute:$pkg", System.currentTimeMillis() + ms).apply()
        try { snoozeNotification(key, ms) } catch (e: Exception) { }
        loadNotifs()
    }

    private fun loadNotifs() {
        val list: Array<StatusBarNotification> = try { activeNotifications } catch (e: Exception) { emptyArray() }
        val prefs = getSharedPreferences("outline", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        MediaState.notifs.value = list
            .filter {
                it.isClearable && it.packageName != packageName &&
                    (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                    prefs.getLong("mute:${it.packageName}", 0L) < now
            }
            .sortedByDescending { it.postTime }
            .map {
                val e = it.notification.extras
                Notif(
                    it.key, it.packageName,
                    e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "",
                    e.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
                )
            }
            .filter { it.title.isNotBlank() || it.text.isNotBlank() }
            .take(3)
    }

    private fun bind(list: List<MediaController>?) {
        MediaState.controller?.unregisterCallback(callback)
        MediaState.controller = list?.firstOrNull()
        MediaState.controller?.registerCallback(callback)
        MediaState.refresh()
    }
}
