package com.dreamingoutloud.prompter

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.LineHeightSpan
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/** The script as written, over the face. Words that were said turn gray, and the text glides up. */
@SuppressLint("ViewConstructor")
class Band(ctx: Context, private val script: Script, private val set: Settings, private val onPick: (Int) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private var next = 0; private var read = 0
    private var text: StaticLayout? = null
    /** Length of all the lines before line i, laid end to end. The gray edge moves along this. */
    private var before = FloatArray(1)
    private var gray = 0f
    private var offset = 0f
    private var fresh = true
    private var last = 0L
    var pos = 0; private set
    /** Call after a setting changed. */
    fun restyle() { build(); invalidate() }

    fun show(p: Int) { if (p != pos) { pos = p; last = System.nanoTime(); postInvalidateOnAnimation() } }

    private val side get() = 8 * d + width * set.side / 100f
    private val top get() = 10 * d

    private fun build() {
        if (width == 0) return
        back.color = (set.back and 0xFFFFFF) or (set.opacity * 255 / 100 shl 24)
        next = set.color; read = mix(set.color, set.back)
        paint.typeface = Settings.face(context, set.font)
        // Over a see-through window the words need an edge of their own.
        if (set.opacity < 55) paint.setShadowLayer(5 * d, 0f, 0f, set.back) else paint.clearShadowLayer()
        paint.textSize = set.size * resources.displayMetrics.density * resources.configuration.fontScale
        val t = StaticLayout.Builder.obtain(spaced(), 0, script.text.length, paint, (width - 2 * side).toInt().coerceAtLeast(1)).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, set.line / 100f).build()
        before = FloatArray(t.lineCount + 1); for (i in 0 until t.lineCount) before[i + 1] = before[i] + t.getLineMax(i)
        text = t; fresh = true
    }
    private fun mix(a: Int, b: Int): Int { fun m(s: Int): Int = ((((a shr s) and 255) * 52 + ((b shr s) and 255) * 48) / 100) shl s
        return m(16) or m(8) or m(0) or (255 shl 24) }
    /** Paragraph spacing: the height of an empty line, or extra room where there is none. */
    private fun spaced() = SpannableString(script.text).apply {
        val gap = (paint.textSize * set.paragraph / 100).toInt()
        setSpan(LineHeightSpan { t, start, end, _, _, fm ->
            if (t.subSequence(start, end).isBlank()) { fm.ascent = -gap; fm.top = -gap; fm.descent = 0; fm.bottom = 0 }
            else if (t[end - 1] == '\n' && t.subSequence(end, t.indexOf('\n', end).let { if (it < 0) t.length else it }).isNotBlank()) { fm.descent += gap; fm.bottom += gap }
        }, 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = build()

    private fun grayGoal(t: StaticLayout): Float {
        val c = script.charAt(pos)
        if (c >= script.text.length) return before.last()
        val l = t.getLineForOffset(c)
        return before[l] + t.getPrimaryHorizontal(c)
    }
    private fun lineOf(g: Float, t: StaticLayout): Int { var i = before.binarySearch(g).let { if (it < 0) -it - 2 else it }; while (i + 1 < t.lineCount && before[i + 1] <= g) i++; return i.coerceIn(0, t.lineCount - 1) }
    /** The line being read stays at the chosen height in the window. */
    private val rest get() = (height - 2 * top) * set.active / 100f
    private fun offsetFor(l: Int, t: StaticLayout) = max(0f, t.getLineTop(l) - rest)

    override fun onDraw(c: Canvas) {
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 14 * d, 14 * d, back)
        val t = text ?: return
        val now = System.nanoTime(); val dt = ((now - last) / 1e9f).coerceIn(0f, .05f); last = now
        val goal = grayGoal(t)
        if (fresh) { gray = goal; offset = offsetFor(lineOf(gray, t), t); fresh = false }
        gray += (goal - gray) * (1 - exp(-dt / .22f)); if (abs(goal - gray) < .5f) gray = goal
        val l = lineOf(gray, t); val x = gray - before[l]
        if (!dragging) {
            val to = offsetFor(l, t)
            offset += (to - offset) * (1 - exp(-dt / .28f)); if (abs(to - offset) < .5f) offset = to
            if (gray != goal || offset != to) postInvalidateOnAnimation()
        } else if (gray != goal) postInvalidateOnAnimation()
        if (set.mirror) c.scale(-1f, 1f, width / 2f, 0f)
        c.clipRect(0f, top / 2, width.toFloat(), height - top / 2)
        c.translate(side, top - offset)
        val y0 = t.getLineTop(l).toFloat(); val y1 = t.getLineBottom(l).toFloat(); val w = width.toFloat()
        fun part(color: Int, a: Float, b: Float, e: Float, f: Float) { if (e <= a || f <= b) return; c.save(); c.clipRect(a, b, e, f); paint.color = color; t.draw(c); c.restore() }
        part(read, -side, 0f, w, y0); part(read, -side, y0, x, y1)
        part(next, x, y0, w, y1); part(next, -side, y1, w, t.height.toFloat())
    }

    private var pinched = false; private var sizeNow = 0f
    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(g: ScaleGestureDetector): Boolean { sizeNow = set.size.toFloat(); return true }
        override fun onScale(g: ScaleGestureDetector): Boolean { sizeNow = (sizeNow * g.scaleFactor).coerceIn(14f, 56f); val s = sizeNow.roundToInt(); if (s != set.size) { set.size = s; restyle() }; return true }
    }).apply { isQuickScaleEnabled = false }
    private var downY = 0f; private var downOffset = 0f; private var dragging = false
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val t = text ?: return false
        if (set.pinch) pinch.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) pinched = false
        if (e.pointerCount > 1) { pinched = true; dragging = false }
        if (pinched) { invalidate(); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.y; downOffset = offset }
            MotionEvent.ACTION_MOVE -> if (dragging || abs(e.y - downY) > 8 * d) { dragging = true; offset = (downOffset + downY - e.y).coerceIn(0f, offsetFor(t.lineCount - 1, t)); invalidate() }
            MotionEvent.ACTION_CANCEL -> { dragging = false; invalidate() }
            MotionEvent.ACTION_UP -> {
                val p = if (dragging) { // go on from the line that now stands in the reading place
                    val l = if (offset < 1) 0 else t.getLineForVertical((offset + rest + t.getLineBottom(0) * .5f).toInt())
                    val s = t.getLineStart(l); script.units.indexOfFirst { it.at >= s }.let { if (it < 0) script.units.size else it }
                } else {
                    val y = (e.y - top + offset).toInt().coerceIn(0, max(0, t.height - 1)); val l = t.getLineForVertical(y)
                    val x = (if (set.mirror) width - e.x else e.x) - side
                    var ch = t.getOffsetForHorizontal(l, x)
                    if (ch > t.getLineStart(l) && t.getPrimaryHorizontal(ch) > x) ch-- // the letter under the finger
                    script.unitAt(ch)
                }
                dragging = false; pos = p; last = System.nanoTime(); onPick(p); invalidate()
            }
        }
        return true
    }
}
