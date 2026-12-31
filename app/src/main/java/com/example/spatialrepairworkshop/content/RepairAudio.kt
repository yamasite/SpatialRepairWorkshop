package com.example.spatialrepairworkshop.content

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.pico.spatial.repairworkshop.R

/** Original music uses streaming playback; short mechanical sounds use SoundPool. */
class RepairAudio(context: Context) : RepairAudioOutput, AutoCloseable {
    private val handler = Handler(Looper.getMainLooper())
    private val pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val music = MediaPlayer()
    private var musicPrepared = false
    private var musicRequested = false
    private val loaded = mutableSetOf<Int>()
    private val clips: Map<String, Pair<Int, Int>>
    private val bulletinClip: Int
    private var bulletinStream = 0
    private val restoreSong = Runnable {
        bulletinStream = 0
        if (!closed && musicPrepared) music.setVolume(.32f, .32f)
    }
    private val successClip: Int
    private val auditionClips: Map<Int, Int>
    private var auditionStream = 0
    private val failureClip: Int
    private var lastFailureAt = -1L
    private var loopVolume = 0.2f
    private val cueStreams = mutableListOf<Int>()
    private var requested: Pair<Int, Float>? = null
    private var stream = 0
    private var activeClip = 0
    private var closed = false

    init {
        pool.setOnLoadCompleteListener { _, id, status ->
            handler.post {
                if (!closed && status == 0) { loaded += id; playRequested() }
            }
        }
        // Register the listener before any asynchronous load can finish.
        clips = mapOf(
            "radio" to (pool.load(context, R.raw.radio_noise, 1) to 0),
            "lamp" to (pool.load(context, R.raw.lamp_hum, 1) to pool.load(context, R.raw.lamp_ready, 1)),
            "clock" to (pool.load(context, R.raw.clock_slow, 1) to pool.load(context, R.raw.clock_ready, 1)))
        auditionClips = listOf(R.raw.radio_break, R.raw.radio_sweep, R.raw.radio_lock,
            R.raw.switch_click, R.raw.reel_free, R.raw.reel_slip, R.raw.reel_hold).associateWith { pool.load(context, it, 1) }
        bulletinClip = pool.load(context, R.raw.harbor_bulletin, 1)
        successClip = pool.load(context, R.raw.repair_success, 1)
        failureClip = pool.load(context, R.raw.repair_failure, 1)
        music.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        music.setOnPreparedListener {
            if (!closed) {
                musicPrepared = true
                music.isLooping = true
                music.setVolume(0.32f, 0.32f)
                if (musicRequested) music.start()
            }
        }
        music.setOnErrorListener { _, what, extra ->
            musicPrepared = false
            android.util.Log.e("RepairWorkshop", "Music playback failed: $what/$extra")
            true
        }
        context.resources.openRawResourceFd(R.raw.radio_clear).use { asset ->
            music.setDataSource(asset.fileDescriptor, asset.startOffset, asset.length)
        }
        music.prepareAsync()
    }

    override fun scanRadio(value: Float) {
        if (closed) return
        val distance = kotlin.math.abs(value - 50f)
        val reception = (1f - distance / 25f).coerceIn(0f, 1f)
        musicRequested = reception > 0f
        if (musicPrepared) {
            music.setVolume(.30f * reception, .30f * reception)
            if (musicRequested && !music.isPlaying) music.start()
            if (!musicRequested && music.isPlaying) music.pause()
        }
        loopVolume = .22f * (1f - reception * reception)
        requested = clips.getValue("radio").first to (.82f + value * .003f)
        playRequested()
        if (stream != 0) pool.setVolume(stream, loopVolume, loopVolume)
    }

    override fun signal(theme: String, ready: Boolean, value: Float) {
        if (closed) return
        musicRequested = (theme == "radio" || theme == "radio_contact") && ready
        if (musicRequested) {
            requested = null
            stopLoop()
            if (musicPrepared && !music.isPlaying) music.start()
            return
        }
        if (musicPrepared && music.isPlaying) music.pause()
        val pair = clips[theme] ?: run { requested = null; stopLoop(); return }
        val rate = if (theme == "clock" && !ready) (0.65f + value / 150f).coerceIn(0.5f, 1.3f) else 1f
        requested = (if (ready) pair.second else pair.first) to rate
        loopVolume = when (theme) {
            "lamp" -> if (ready) 0.045f else 0.11f
            "radio" -> 0.13f
            else -> 0.24f
        }
        playRequested()
    }

    private fun playRequested() {
        if (closed) return
        val (clip, rate) = requested ?: return
        if (clip !in loaded) return
        if (clip == activeClip && stream != 0) { pool.setRate(stream, rate); return }
        if (stream != 0) pool.stop(stream)
        stream = pool.play(clip, loopVolume, loopVolume, 1, -1, rate)
        activeClip = clip
    }

    override fun audition(themeId: String, probe: RepairProbe, repaired: Boolean) {
        if (closed) return
        val resource = when (probe) {
            RepairProbe.FreeSpin -> R.raw.reel_free
            RepairProbe.PullLine -> if (repaired) R.raw.reel_hold else R.raw.reel_slip
            RepairProbe.PressCover -> when {
                repaired -> R.raw.radio_lock
                themeId == "radio_contact" -> R.raw.radio_break
                else -> R.raw.radio_noise
            }
            RepairProbe.SweepDial -> when {
                repaired -> R.raw.radio_lock
                themeId == "radio_contact" -> R.raw.switch_click
                else -> R.raw.radio_sweep
            }
        }
        val clip = if (resource == R.raw.radio_noise) clips.getValue("radio").first else auditionClips.getValue(resource)
        if (auditionStream != 0) pool.stop(auditionStream)
        if (clip in loaded) auditionStream = pool.play(clip, .56f, .56f, 2, 0, 1f)
    }

    override fun failure() {
        val now = SystemClock.elapsedRealtime()
        if (closed || (lastFailureAt >= 0 && now - lastFailureAt < 300L)) return
        lastFailureAt = now
        cue(failureClip, 0.28f)
    }
    override fun deliver(themeId: String) {
        if (closed) return
        if ((themeId == "radio" || themeId == "radio_contact") && bulletinClip in loaded) {
            if (musicPrepared) music.setVolume(.05f, .05f)
            bulletinStream = pool.play(bulletinClip, .94f, .94f, 3, 0, 1f)
            handler.removeCallbacks(restoreSong)
            handler.postDelayed(restoreSong, 5701L)
        } else success()
    }
    override fun success() { if (!closed) cue(successClip, 0.30f) }
    private fun cue(clip: Int, volume: Float) {
        if (clip !in loaded) return
        // Keep at most two short cues so repeated actions cannot build a loud stack.
        if (cueStreams.size == 2) pool.stop(cueStreams.removeAt(0))
        val id = pool.play(clip, volume, volume, 2, 0, 1f)
        if (id != 0) cueStreams += id
    }
    private fun stopLoop() {
        if (!closed && stream != 0) pool.stop(stream)
        stream = 0
        activeClip = 0
    }
    override fun stopSignal() {
        handler.removeCallbacks(restoreSong)
        if (!closed && bulletinStream != 0) pool.stop(bulletinStream)
        restoreSong.run()
        if (!closed && auditionStream != 0) pool.stop(auditionStream)
        auditionStream = 0
        requested = null
        musicRequested = false
        stopLoop()
        if (!closed && musicPrepared && music.isPlaying) music.pause()
    }
    override fun pause() {
        stopSignal()
        if (!closed) cueStreams.forEach(pool::stop)
        cueStreams.clear()
    }
    override fun close() {
        if (closed) return
        pause()
        closed = true
        pool.setOnLoadCompleteListener(null)
        handler.removeCallbacksAndMessages(null)
        pool.release()
        music.setOnPreparedListener(null)
        music.setOnErrorListener(null)
        music.release()
    }
}
