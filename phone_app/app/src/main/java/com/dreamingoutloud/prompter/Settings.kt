package com.dreamingoutloud.prompter

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.*
import android.util.Size

/** Everything the person can change, kept in the app. */
class Settings(private val p: SharedPreferences) {
    private inner class Num(val key: String, val start: Int) { operator fun getValue(a: Any?, b: Any?) = p.getInt(key, start); operator fun setValue(a: Any?, b: Any?, v: Int) = p.edit().putInt(key, v).apply() }
    private inner class Yes(val key: String, val start: Boolean) { operator fun getValue(a: Any?, b: Any?) = p.getBoolean(key, start); operator fun setValue(a: Any?, b: Any?, v: Boolean) = p.edit().putBoolean(key, v).apply() }
    var font by Num("font", 0)
    var size by Num("textSize", 24)
    var paragraph by Num("paragraph", 60)   // % of the text size
    var line by Num("line", 112)            // % of the font's own height
    var side by Num("side", 4)              // % of the screen, each side
    var active by Num("active", 18)         // % down the window
    var height by Num("height", 236)        // dp
    var color by Num("color", TEXT[0])
    var back by Num("back", BACK[0])
    var opacity by Num("opacity", 72)
    var pinch by Yes("pinch", true)
    var backward by Yes("backward", false)
    var words by Yes("words", false)
    var commands by Yes("commands", false)
    var uhd by Yes("uhd", false)
    var hdr by Yes("hdr", false)
    var lens by Num("lens", 0)
    var fps by Num("fps", 30)
    var mirror by Yes("mirror", false)
    var detach by Yes("detach", false)      // the script window can be moved
    var windowTop by Num("windowTop", -1)   // dp, where it was moved to
    var quiet by Yes("quiet", false)
    var level by Yes("level", true)
    /** What "do not disturb" was before a take, or 0. Kept so that it can be put back even after a crash. */
    var wasQuiet by Num("wasQuiet", 0)
    fun resetLook() = p.edit().apply { listOf("font", "textSize", "paragraph", "line", "side", "active", "height", "color", "back", "opacity").forEach(::remove) }.apply()

    companion object {
        val FONTS = listOf("Standard", "Serif", "Mono", "Round")
        val TEXT = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFD21F.toInt(), 0xFF2BE58B.toInt(), 0xFFFF5548.toInt(), 0xFF63C8FF.toInt(), 0xFF000000.toInt())
        val BACK = intArrayOf(0xFF000000.toInt(), 0xFF26262A.toInt(), 0xFF0B2545.toInt(), 0xFF17381F.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFF4D6.toInt())
        private var round: Typeface? = null
        fun face(ctx: Context, font: Int): Typeface = when (font) {
            1 -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            2 -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            3 -> round ?: Typeface.Builder(ctx.assets, "fonts/Nunito.ttf").setFontVariationSettings("'wght' 800").setWeight(800).build().also { round = it }
            else -> Typeface.DEFAULT_BOLD
        } ?: Typeface.DEFAULT_BOLD
    }
}

/** What to film with and how the video is written. */
data class Shape(val lens: Int, val uhd: Boolean, val hdr: Boolean, val fps: Int) {
    val w get() = if (uhd) 3840 else W; val h get() = if (uhd) 2160 else H
    val rate get() = (if (uhd) 45_000_000 else 16_000_000) / 2 * (if (fps > 30) 3 else 2)
    val mime get() = if (hdr) "video/hevc" else "video/avc"
    override fun toString() = "$w x $h, $fps a second, ${if (hdr) "HDR" else "standard"}, ${LENSES[lens]} lens"
    fun format(): MediaFormat = MediaFormat.createVideoFormat(mime, w, h).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, rate); setInteger(MediaFormat.KEY_FRAME_RATE, fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        if (hdr) {
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_HLG)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
    }
    val encoder: String? get() = try { MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format()) } catch (_: Exception) { null }
}

val LENSES = listOf("Front", "Back", "Back wide")
val RATES = listOf(24, 30, 60)

/** What this phone's cameras and video writer can do. */
class Lenses(ctx: Context) {
    private val m = ctx.getSystemService(CameraManager::class.java)
    private fun facing(f: Int) = m.cameraIdList.firstOrNull { m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == f }
    private val front = facing(CameraCharacteristics.LENS_FACING_FRONT); private val rear = facing(CameraCharacteristics.LENS_FACING_BACK)
    fun id(lens: Int) = (if (lens == 0) front else rear) ?: m.cameraIdList.firstOrNull()
    /** The zoom that shows the wide lens, or null if there is none. */
    fun wide() = rear?.let { m.getCameraCharacteristics(it).get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.lower }?.takeIf { it < .95f }
    fun has(lens: Int) = when (lens) { 0 -> front != null; 1 -> rear != null; else -> wide() != null }

    private val known = HashMap<Shape, Boolean>()
    fun can(s: Shape) = known.getOrPut(s) {
        try {
            val c = m.getCameraCharacteristics(id(s.lens)!!); val size = Size(s.w, s.h)
            val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
            val plain = !s.uhd && !s.hdr && s.fps == 30
            has(s.lens) && (plain || (
                map.getOutputSizes(MediaCodec::class.java).contains(size) && map.getOutputMinFrameDuration(MediaCodec::class.java, size) <= 1_010_000_000L / s.fps &&
                c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)!!.any { it.lower == s.fps && it.upper == s.fps || s.fps == 30 && it.upper == 30 } &&
                (!s.hdr || c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles?.contains(DynamicRangeProfiles.HLG10) == true) && s.encoder != null))
        } catch (_: Exception) { false }
    }
    /** The closest thing to what was asked that this phone can do. */
    fun nearest(s: Shape): Shape { val l = if (has(s.lens)) s.lens else 0
        return listOf(s.copy(lens = l), s.copy(lens = l, hdr = false), s.copy(lens = l, hdr = false, fps = 30), Shape(l, false, false, s.fps)).firstOrNull(::can) ?: Shape(l, false, false, 30) }
}
