package com.autometrics.ferrumobd.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent

data class MediaNowPlaying(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val appName: String = "",
    val isPlaying: Boolean = false,
    val hasPermission: Boolean = false,
)

/**
 * Reads active media metadata (Track / Artist / Album / App) via [MediaSessionManager]
 * (with Notification fallback) and dispatches reliable transport commands across both
 * modern MediaSession apps (Spotify, YouTube Music) and legacy Android 8.1 Bluetooth AVRCP sinks.
 */
class MediaMonitorService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val extras = sbn.notification?.extras ?: return
        val pkg = sbn.packageName.orEmpty()
        val isMedia = extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            sbn.notification.category == Notification.CATEGORY_TRANSPORT ||
            pkg.contains("spotify", ignoreCase = true) ||
            pkg.contains("music", ignoreCase = true) ||
            pkg.contains("bluetooth", ignoreCase = true)
        if (!isMedia) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val album = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty().trim()
        if (title.isNotEmpty()) {
            lastNotificationMedia = MediaNowPlaying(
                title = title,
                artist = artist,
                album = album,
                appName = friendlyAppName(pkg),
                isPlaying = true,
                hasPermission = true,
            )
        }
    }

    companion object {
        @Volatile
        private var lastNotificationMedia: MediaNowPlaying? = null

        private fun friendlyAppName(pkg: String): String = when {
            pkg.equals("com.spotify.music", ignoreCase = true) -> "Spotify"
            pkg.equals("com.google.android.apps.youtube.music", ignoreCase = true) -> "YouTube Music"
            pkg.contains("bluetooth", ignoreCase = true) -> "Bluetooth"
            pkg.contains("deezer", ignoreCase = true) -> "Deezer"
            pkg.isBlank() -> "Mídia"
            else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }

        fun isListenerEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            ) ?: return false
            val target = ComponentName(context, MediaMonitorService::class.java).flattenToString()
            return flat.contains(target)
        }

        fun openListenerSettings(context: Context) {
            runCatching {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }

        private fun getActiveControllers(context: Context): List<MediaController> {
            if (!isListenerEnabled(context)) return emptyList()
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return emptyList()
            val cn = ComponentName(context, MediaMonitorService::class.java)
            return runCatching { msm.getActiveSessions(cn) }.getOrDefault(emptyList())
        }

        private fun pickBestController(controllers: List<MediaController>): MediaController? {
            if (controllers.isEmpty()) return null
            return controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: controllers.firstOrNull { !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() }
                ?: controllers.firstOrNull()
        }

        fun refreshNowPlaying(context: Context): MediaNowPlaying {
            val enabled = isListenerEnabled(context)
            if (!enabled) {
                return MediaNowPlaying(hasPermission = false)
            }
            val controller = pickBestController(getActiveControllers(context))
            if (controller != null) {
                val meta = controller.metadata
                val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty().trim()
                val artist = (meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty().trim()
                val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty().trim()
                val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING
                if (title.isNotEmpty() || artist.isNotEmpty()) {
                    return MediaNowPlaying(
                        title = title,
                        artist = artist,
                        album = album,
                        appName = friendlyAppName(controller.packageName.orEmpty()),
                        isPlaying = playing,
                        hasPermission = true,
                    )
                }
            }
            val fallback = lastNotificationMedia
            return if (fallback != null) {
                fallback.copy(hasPermission = true)
            } else {
                MediaNowPlaying(hasPermission = true)
            }
        }

        fun sendTransportAction(context: Context, action: String) {
            val controller = pickBestController(getActiveControllers(context))
            if (controller != null) {
                val controls = controller.transportControls
                val handled = runCatching {
                    when (action) {
                        "PREV" -> controls.skipToPrevious()
                        "NEXT" -> controls.skipToNext()
                        "PLAY_PAUSE" -> {
                            val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
                            if (isPlaying) controls.pause() else controls.play()
                        }
                    }
                    true
                }.getOrDefault(false)
                if (handled) return
            }

            // Fallback for legacy Android 8.1 Bluetooth AVRCP sink apps (e.g., com.autochips.bluetooth)
            val keyCode = when (action) {
                "PREV" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                "NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            val t = SystemClock.uptimeMillis()
            val down = KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(t, t + 20, KeyEvent.ACTION_UP, keyCode, 0)
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            runCatching {
                am?.dispatchMediaKeyEvent(down)
                am?.dispatchMediaKeyEvent(up)
            }
            runCatching {
                context.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, down))
                context.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, up))
            }
        }
    }
}
