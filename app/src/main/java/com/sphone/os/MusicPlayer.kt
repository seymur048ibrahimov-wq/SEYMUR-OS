package com.sphone.os

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import org.json.JSONObject

/**
 * S Phone Musiqi pleyeri. Tətbiq bağlananda da oxumağa davam edir; qulaqlıq düymələri və
 * menyudakı media düymələri MediaSession vasitəsilə ona çatır. Bütün əməliyyatlar əsas axında gedir.
 */
@SuppressLint("StaticFieldLeak")
object MusicPlayer {

    class Track(val id: Long, val title: String, val artist: String)

    private val main = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private var focus: AudioFocusRequest? = null
    private var queue: List<Track> = emptyList()
    private var index = 0
    private var errors = 0
    private var resumeAfterFocus = false
    @Volatile private var prepared = false
    @Volatile private var wanted = false
    @Volatile private var current: Track? = null

    @Volatile var shuffle = false
    @Volatile var repeat = false

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            // Qulaqlıq çıxarılanda musiqi dinamikdən davam etmir
            pause()
        }
    }

    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    fun play(app: Context, tracks: List<Track>, start: Int) {
        main.post {
            setUp(app)
            queue = tracks
            index = start.coerceIn(0, tracks.size - 1)
            errors = 0
            wanted = requestFocus()
            load()
        }
    }

    fun toggle() {
        main.post { if (wanted) pauseNow() else resumeNow() }
    }

    fun pause() {
        main.post {
            resumeAfterFocus = false
            pauseNow()
        }
    }

    fun next() {
        main.post { step(1) }
    }

    fun previous() {
        main.post {
            val position = position()
            if (position > 3000) seekNow(0) else step(-1)
        }
    }

    fun seek(position: Int) {
        main.post { seekNow(position) }
    }

    fun state(): JSONObject {
        val track = current ?: return JSONObject()
        val duration = if (prepared) runCatching { player?.duration ?: 0 }.getOrDefault(0) else 0
        return JSONObject()
            .put("id", track.id).put("title", track.title).put("artist", track.artist)
            .put("playing", wanted).put("position", position()).put("duration", duration)
            .put("shuffle", shuffle).put("repeat", repeat)
    }

    private fun position(): Int = if (prepared) runCatching { player?.currentPosition ?: 0 }.getOrDefault(0) else 0

    private fun setUp(app: Context) {
        if (context != null) return
        context = app
        session = MediaSession(app, "SPhoneMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    main.post { resumeNow() }
                }

                override fun onPause() {
                    pause()
                }

                override fun onSkipToNext() {
                    next()
                }

                override fun onSkipToPrevious() {
                    previous()
                }

                override fun onSeekTo(pos: Long) {
                    seek(pos.toInt())
                }
            })
            isActive = true
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(noisy, filter)
    }

    private fun requestFocus(): Boolean {
        val audio = context?.getSystemService(AudioManager::class.java) ?: return false
        val request = focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        resumeAfterFocus = false
                        pauseNow()
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        // Zəng və ya bildiriş bitəndə musiqi davam edir
                        if (wanted) resumeAfterFocus = true
                        pauseNow()
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        if (resumeAfterFocus) {
                            resumeAfterFocus = false
                            resumeNow()
                        }
                    }
                    else -> Unit
                }
            }, main)
            .build()
            .also { focus = it }
        return audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun load() {
        val app = context ?: return
        val track = queue.getOrNull(index) ?: return
        prepared = false
        player?.release()
        current = track
        val next = MediaPlayer()
        player = next
        try {
            next.setAudioAttributes(attributes)
            next.setDataSource(app, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.id))
            next.setOnPreparedListener {
                prepared = true
                errors = 0
                if (wanted) it.start()
                publish()
            }
            next.setOnCompletionListener {
                if (repeat) {
                    it.seekTo(0)
                    it.start()
                    publish()
                } else {
                    step(1)
                }
            }
            next.setOnErrorListener { _, _, _ ->
                skipBroken()
                true
            }
            next.prepareAsync()
        } catch (e: Exception) {
            skipBroken()
        }
        publish()
    }

    /** Açılmayan fayl ötürülür; hamısı xarabdırsa dayanır */
    private fun skipBroken() {
        errors++
        if (errors < queue.size) {
            main.post { step(1) }
        } else {
            wanted = false
            publish()
        }
    }

    private fun step(direction: Int) {
        val size = queue.size
        if (size == 0) return
        index = if (shuffle && size > 1) {
            (index + 1 + (0 until size - 1).random()) % size
        } else {
            (index + direction + size) % size
        }
        load()
    }

    private fun pauseNow() {
        wanted = false
        if (prepared) runCatching { player?.pause() }
        publish()
    }

    private fun resumeNow() {
        if (current == null || !requestFocus()) return
        wanted = true
        if (prepared) runCatching { player?.start() }
        publish()
    }

    private fun seekNow(position: Int) {
        if (prepared) runCatching { player?.seekTo(position.coerceAtLeast(0)) }
        publish()
    }

    private fun publish() {
        val track = current ?: return
        val media = session ?: return
        media.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .build()
        )
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO
        media.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(
                    if (wanted) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    position().toLong(), 1f
                )
                .build()
        )
    }
}
