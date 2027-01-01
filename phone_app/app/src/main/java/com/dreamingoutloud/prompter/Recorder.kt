package com.dreamingoutloud.prompter

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.*
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.util.Range
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max

const val W = 1920
const val H = 1080

/** Front camera to the screen and, once started, to the video. */
@SuppressLint("MissingPermission")
class Camera(ctx: Context, private val lenses: Lenses, private val screen: Surface, private val video: Surface?, private val shape: Shape, private val onError: (String) -> Unit) {
    private val manager = ctx.getSystemService(CameraManager::class.java)
    val id: String = lenses.id(shape.lens) ?: throw IllegalStateException("No camera")
    private val info = manager.getCameraCharacteristics(id)
    /** How far players must turn the picture for an upright phone. */
    val turn = info.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
    private val th = HandlerThread("camera").apply { start() }
    private val h = Handler(th.looper)
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    @Volatile private var closed = false
    @Volatile var frames = 0; private set
    @Volatile var lost = 0; private set
    @Volatile private var recording = false

    /** Some phones can't mix an HDR video with a standard picture on the screen. */
    private fun screenToo(): Boolean {
        val with = info.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.getProfileCaptureRequestConstraints(DynamicRangeProfiles.HLG10) ?: return false
        return with.isNotEmpty() && DynamicRangeProfiles.STANDARD !in with
    }

    fun open() = manager.openCamera(id, object : CameraDevice.StateCallback() {
        override fun onOpened(d: CameraDevice) {
            if (closed) { d.close(); return }
            device = d
            val outs = listOfNotNull(screen, video).map { s ->
                OutputConfiguration(s).apply {
                    // The video frames get the same clock as the microphone.
                    if (s === video) timestampBase = OutputConfiguration.TIMESTAMP_BASE_MONOTONIC
                    if (shape.hdr && video != null && (s === video || screenToo())) dynamicRangeProfile = DynamicRangeProfiles.HLG10
                }
            }
            try {
                d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, { h.post(it) },
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) { if (!closed) { session = s; run() } }
                        override fun onConfigureFailed(s: CameraCaptureSession) = onError("The camera can't film with these video settings. Choose 1080p, 30 and Standard in Settings.")
                    }))
            } catch (e: Exception) { onError(e.toString()) }
        }
        override fun onDisconnected(d: CameraDevice) { d.close(); if (!closed) onError("Another app took the camera.") }
        override fun onError(d: CameraDevice, e: Int) { d.close(); if (!closed) onError("Camera error $e") }
    }, h)

    fun startVideo() = h.post { recording = true; run() }
    fun stopVideo() { val done = ConditionVariable(); h.post { recording = false; run(); done.open() }; done.block(1000) }

    private fun run() {
        val d = device ?: return; val s = session ?: return
        try {
            val r = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
            r.addTarget(screen)
            if (recording && video != null) r.addTarget(video)
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO.takeIf {
                info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(it) == true } ?: CaptureRequest.CONTROL_AF_MODE_OFF)
            info.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.let { all ->
                (all.firstOrNull { it == Range(shape.fps, shape.fps) } ?: all.filter { it.upper == 30 }.maxByOrNull { it.lower })
                    ?.let { r.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
            }
            if (shape.lens == 2) lenses.wide()?.let { r.set(CaptureRequest.CONTROL_ZOOM_RATIO, it) }
            s.setRepeatingRequest(r.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, t: TotalCaptureResult) { if (recording) frames++ }
                override fun onCaptureBufferLost(s: CameraCaptureSession, q: CaptureRequest, t: Surface, n: Long) { if (recording) lost++ }
                override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, f: CaptureFailure) { if (recording) lost++ }
            }, h)
        } catch (e: Exception) { if (!closed) onError(e.toString()) }
    }

    fun close() {
        closed = true
        val done = ConditionVariable()
        h.post { try { session?.close(); device?.close() } catch (_: Exception) {}; done.open() }
        done.block(2000); th.quitSafely()
    }
}

/** Opens the microphone once and hands the same sound to everyone who wants it. */
@SuppressLint("MissingPermission")
class Microphone(private val onSound: (ShortArray, Long) -> Unit) {
    @Volatile private var running = true
    @Volatile var level = 0f; private set
    @Volatile var error: String? = null; private set
    private val rec: AudioRecord
    private val worker: Thread

    init {
        val rate = Listener.RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        rec = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min * 4, rate * 2))
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "The microphone didn't open" }
        rec.startRecording()
        worker = thread(name = "microphone") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val ts = AudioTimestamp(); var read = 0L; var base = Long.MIN_VALUE
            while (running) {
                val b = ShortArray(rate / 10)
                val n = rec.read(b, 0, b.size)
                if (n <= 0) { if (running) error = "Microphone error $n"; break }
                // When was sample number `read` heard? Follow the phone's own answer, slowly.
                val ok = rec.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
                val start = if (ok) ts.nanoTime - ts.framePosition * 1_000_000_000L / rate
                            else System.nanoTime() - (read + n) * 1_000_000_000L / rate
                base = if (base == Long.MIN_VALUE || abs(start - base) > 100_000_000L) start else base + (start - base) / 50
                val s = if (n == b.size) b else b.copyOf(n)
                level = s.maxOf { abs(it.toInt()) } / 32768f
                onSound(s, base + read * 1_000_000_000L / rate)
                read += n
            }
        }
    }
    fun stop() { running = false; worker.join(1000); try { rec.stop() } catch (_: Exception) {}; rec.release() }
}

/** Writes one take to the gallery. */
class Take(private val ctx: Context, val name: String, val shape: Shape) {
    private val video = shape.encoder?.let { MediaCodec.createByCodecName(it) } ?: MediaCodec.createEncoderByType(shape.mime)
    private val audio = MediaCodec.createEncoderByType("audio/mp4a-latm")
    val surface: Surface
    private var uri: Uri? = null
    private var fd: ParcelFileDescriptor? = null
    private lateinit var muxer: MediaMuxer
    private val lock = Object()
    private var vTrack = -1; private var aTrack = -1; private var open = false
    private class Sample(val video: Boolean, val data: ByteBuffer, val pts: Long, val flags: Int)
    private val early = ArrayList<Sample>()
    @Volatile private var firstVideo = -1L
    private var lastA = -1L; private var lastV = -1L
    @Volatile var error: String? = null; private set
    @Volatile var videoFrames = 0; private set
    @Volatile var longestGapMs = 0L; private set
    @Volatile private var audioRunning = true
    @Volatile private var written = 0L
    private var closed = false
    private class Pcm(val s: ShortArray, val nano: Long)
    private val pcm = LinkedBlockingQueue<Pcm>()
    private var videoOut: Thread? = null; private var audioOut: Thread? = null
    val seconds get() = if (firstVideo < 0) 0.0 else (lastV - firstVideo) / 1e6
    val soundEndsBy get() = (lastA + 21_333 - lastV - 1_000_000 / shape.fps) / 1e6

    init {
        video.configure(shape.format(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = video.createInputSurface()
        audio.configure(MediaFormat.createAudioFormat("audio/mp4a-latm", Listener.RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }

    fun start(turn: Int) {
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4"); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Teleprompter"); put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v) ?: error("Can't create the video file")
        fd = ctx.contentResolver.openFileDescriptor(uri!!, "rw") ?: error("Can't open the video file")
        muxer = MediaMuxer(fd!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply { setOrientationHint(turn) }
        video.start(); audio.start()
        videoOut = thread(name = "video-out") { guard { drain(video, true) } }
        audioOut = thread(name = "audio") { guard { encodeAudio() } }
    }

    /** From the microphone thread; returns at once. */
    fun feed(s: ShortArray, nano: Long) { if (audioRunning) pcm += Pcm(s, nano) }

    private fun guard(f: () -> Unit) = try { f() } catch (e: Throwable) { error = e.toString() }

    private fun encodeAudio() {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val c = pcm.poll(200, TimeUnit.MILLISECONDS)
            if (c == null) { if (!audioRunning) break; pull(audio, false, info, 0); continue }
            var at = 0
            while (at < c.s.size) {
                val i = audio.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val b = audio.getInputBuffer(i)!!; b.clear()
                    val n = minOf(c.s.size - at, b.remaining() / 2)
                    b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(c.s, at, n)
                    audio.queueInputBuffer(i, 0, n * 2, (c.nano + at * 1_000_000_000L / Listener.RATE) / 1000, 0)
                    at += n
                }
                pull(audio, false, info, 0)
            }
        }
        while (true) { val i = audio.dequeueInputBuffer(10_000); if (i >= 0) { audio.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); break }; pull(audio, false, info, 0) }
        drain(audio, false)
    }

    private fun drain(c: MediaCodec, isVideo: Boolean) { val info = MediaCodec.BufferInfo(); while (!pull(c, isVideo, info, 100_000)) Unit }

    /** Moves finished samples to the file. Returns true at the end of the stream. */
    private fun pull(c: MediaCodec, isVideo: Boolean, info: MediaCodec.BufferInfo, wait: Long): Boolean {
        while (true) {
            val i = c.dequeueOutputBuffer(info, wait)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) return false
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track(isVideo, c.outputFormat); continue }
            if (i < 0) continue
            val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) write(isVideo, c.getOutputBuffer(i)!!, info)
            c.releaseOutputBuffer(i, false)
            if (end) return true
        }
    }

    private fun track(isVideo: Boolean, f: MediaFormat) = synchronized(lock) {
        if (closed) return@synchronized
        if (isVideo) vTrack = muxer.addTrack(f) else aTrack = muxer.addTrack(f)
        if (vTrack >= 0 && aTrack >= 0) { muxer.start(); open = true; early.forEach { put(it) }; early.clear() }
    }

    private fun write(isVideo: Boolean, b: ByteBuffer, info: MediaCodec.BufferInfo) = synchronized(lock) {
        if (closed) return@synchronized
        written++
        b.position(info.offset); b.limit(info.offset + info.size)
        if (isVideo && firstVideo < 0) firstVideo = info.presentationTimeUs
        if (open) put(Sample(isVideo, b, info.presentationTimeUs, info.flags))
        else early += Sample(isVideo, ByteBuffer.allocateDirect(info.size).also { it.put(b); it.flip() }, info.presentationTimeUs, info.flags)
        Unit
    }

    private fun put(s: Sample) {
        if (firstVideo < 0 || s.pts < firstVideo) return      // sound from before the first picture
        var p = s.pts
        if (s.video) {
            if (lastV >= 0) longestGapMs = max(longestGapMs, (p - lastV) / 1000)
            if (p <= lastV) p = lastV + 1; lastV = p; videoFrames++
        } else { if (p <= lastA) p = lastA + 1; lastA = p }
        val info = MediaCodec.BufferInfo().apply { set(s.data.position(), s.data.remaining(), p - firstVideo, s.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) }
        muxer.writeSampleData(if (s.video) vTrack else aTrack, s.data, info)
    }

    /** Call after the camera has stopped sending pictures. Returns the saved file, or null. */
    fun finish(): Uri? {
        guard { video.signalEndOfInputStream() }
        audioRunning = false
        // A busy phone may still be catching up: wait as long as anything keeps arriving.
        var seen = -1L; var idle = 0
        while ((videoOut?.isAlive == true || audioOut?.isAlive == true) && idle < 40) {
            Thread.sleep(100)
            val now = written; if (now == seen) idle++ else { idle = 0; seen = now }
        }
        val good = synchronized(lock) {
            val g = open && videoFrames > 0
            guard { if (open) muxer.stop(); muxer.release() }
            open = false; closed = true; g
        }
        guard { video.stop() }; guard { audio.stop() }
        close(); fd?.close()
        val u = uri ?: return null
        return if (good) { ctx.contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null); u }
        else { ctx.contentResolver.delete(u, null, null); null }
    }
    fun close() { video.release(); audio.release(); surface.release() }
}
