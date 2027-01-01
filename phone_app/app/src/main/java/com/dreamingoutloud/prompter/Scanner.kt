package com.dreamingoutloud.prompter

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Looks for a pairing code with the back camera. Pictures are looked at and thrown away. */
@SuppressLint("MissingPermission")
class Scanner(ctx: Context, screen: Surface, private val onError: (String) -> Unit, private val onCode: (String) -> Unit) {
    private val t = HandlerThread("scan").apply { start() }; private val h = Handler(t.looper)
    private val m = ctx.getSystemService(CameraManager::class.java)
    private val reader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 2)
    private var device: CameraDevice? = null; @Volatile private var closed = false
    init {
        reader.setOnImageAvailableListener({ r ->
            r.acquireLatestImage()?.use { i ->
                if (closed) return@use
                val p = i.planes[0]; val b = ByteArray(p.buffer.remaining()).also { p.buffer.get(it) }
                read(b, p.rowStride, i.width, i.height)?.let { if (!closed) { closed = true; onCode(it) } }
            }
        }, h)
        val id = Lenses(ctx).id(1) ?: throw IllegalStateException("No camera")
        m.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) {
                if (closed) { d.close(); return }
                device = d
                try { d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(screen), OutputConfiguration(reader.surface)), { h.post(it) }, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { try { if (!closed) s.setRepeatingRequest(d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(screen); addTarget(reader.surface); set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) }.build(), null, h) } catch (e: Exception) { if (!closed) onError("$e") } }
                    override fun onConfigureFailed(s: CameraCaptureSession) = onError("This camera can't scan. Use “Paste the code”.")
                })) } catch (e: Exception) { if (!closed) onError("$e") }
            }
            override fun onDisconnected(d: CameraDevice) { d.close(); if (!closed) onError("Another app took the camera.") }
            override fun onError(d: CameraDevice, e: Int) { d.close(); if (!closed) onError("Camera error $e") }
        }, h)
    }
    fun close() { closed = true; h.post { try { device?.close() } catch (_: Exception) {}; reader.close(); t.quitSafely() } }

    companion object {
        /** The code in a gray picture. A dark terminal shows it with the colors swapped, so that is tried too. */
        fun read(gray: ByteArray, stride: Int, w: Int, h: Int): String? {
            val s = PlanarYUVLuminanceSource(gray, stride, h, 0, 0, w, h, false)
            for (x in listOf(s, s.invert())) try { return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(x)), mapOf(DecodeHintType.TRY_HARDER to true)).text } catch (_: ReaderException) {}
            return null
        }
    }
}
