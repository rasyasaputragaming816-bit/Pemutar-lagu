package com.pemutarlagu.app

import android.media.audiofx.Equalizer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlin.math.exp
import kotlin.math.ln

@UnstableApi
class MusicPlaybackService : MediaSessionService() {
    lateinit var player: ExoPlayer
        private set
    private var mediaSession: MediaSession? = null
    private var equalizer: Equalizer? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
        }
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId("pemutar_lagu_playback")
                .setChannelName(R.string.playback_channel_name)
                .setNotificationId(4101)
                .build()
        )
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    fun setFrequencyBoost(frequencyHz: Float, gainDb: Float) {
        val sessionId = player.audioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) return
        try {
            if (equalizer == null) equalizer = Equalizer(0, sessionId)
            val eq = equalizer ?: return
            val range = eq.bandLevelRange
            val maxMb = range[1].toFloat()
            val minMb = range[0].toFloat()
            val bands = eq.numberOfBands.toInt()
            for (band in 0 until bands) {
                val centerHz = eq.getCenterFreq(band.toShort()).toFloat() / 1000f
                val octaveDistance = ln((centerHz / frequencyHz.coerceAtLeast(20f)).coerceAtLeast(0.01f)) / ln(2f)
                val targetDb = gainDb.coerceIn(0f, 14f) * exp(-0.5f * (octaveDistance / 0.72f).let { it * it })
                val milliBel = (targetDb * 100f).coerceIn(minMb, maxMb).toInt()
                eq.setBandLevel(band.toShort(), milliBel.toShort())
            }
            eq.enabled = gainDb > 0.05f
        } catch (_: Throwable) {
            // Perangkat tertentu tidak menyediakan Equalizer untuk audio session ini.
        }
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        // Biarkan sesi musik berjalan ketika pengguna menutup layar aplikasi.
        if (!player.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        try { equalizer?.release() } catch (_: Throwable) {}
        equalizer = null
        mediaSession?.release()
        mediaSession = null
        player.release()
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var activeInstance: MusicPlaybackService? = null
            private set
    }
}
