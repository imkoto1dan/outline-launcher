package com.example.outline

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.mutableStateOf

/** Shared state the home screen reads. */
object MediaState {
    var controller: MediaController? = null
    val title = mutableStateOf<String?>(null)
    val playing = mutableStateOf(false)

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
        val msm = getSystemService(MediaSessionManager::class.java)
        val me = ComponentName(this, MediaListener::class.java)
        msm.addOnActiveSessionsChangedListener(sessionsListener, me)
        bind(msm.getActiveSessions(me))
    }

    override fun onListenerDisconnected() = bind(null)

    private fun bind(list: List<MediaController>?) {
        MediaState.controller?.unregisterCallback(callback)
        MediaState.controller = list?.firstOrNull()
        MediaState.controller?.registerCallback(callback)
        MediaState.refresh()
    }
}
