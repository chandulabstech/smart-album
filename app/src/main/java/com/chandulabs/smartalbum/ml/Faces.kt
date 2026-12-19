package com.chandulabs.smartalbum.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.*
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class FaceResult(val embedding: FloatArray, val thumb: ByteArray, val size: Int, val box: FloatArray, val smiling: Boolean?)

/** ArcFace (MobileFaceNet) embeddings: faces of the same person get vectors with high cosine similarity. */
class FaceEngine(private val ctx: Context) {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession by lazy {
        ortSession(env, ctx, "face_recog.onnx", OrtSession.SessionOptions().apply { setIntraOpNumThreads(3) })
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    // standard ArcFace 112x112 template (left eye, right eye)
    private val tEyeL = floatArrayOf(38.2946f, 51.6963f); private val tEyeR = floatArrayOf(73.5318f, 51.5014f)

    fun process(src: Bitmap, f: Face): FaceResult? {
        val b = f.boundingBox; val size = min(b.width(), b.height()); if (size < 48) return null
        val le = f.getLandmark(FaceLandmark.LEFT_EYE)?.position; val re = f.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val aligned = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888); val c = Canvas(aligned); val m = Matrix()
        if (le != null && re != null && Math.abs(le.x - re.x) > 8f) {
            val (a, bb) = if (le.x < re.x) le to re else re to le          // image-left eye first
            // rotate by the head roll so tilted faces are upright
            m.setPolyToPoly(floatArrayOf(a.x, a.y, bb.x, bb.y), 0, floatArrayOf(tEyeL[0], tEyeL[1], tEyeR[0], tEyeR[1]), 0, 2)
        } else { val s = 112f / (max(b.width(), b.height()) * 1.25f); m.setScale(s, s); m.preTranslate(-(b.centerX() - max(b.width(), b.height()) * .625f), -(b.centerY() - max(b.width(), b.height()) * .625f)) }
        c.drawBitmap(src, m, paint)
        val emb = embed(aligned); aligned.recycle()
        // 96px thumbnail (face + margin) for the People screen
        val pad = (max(b.width(), b.height()) * .35f).toInt(); val x0 = max(0, b.left - pad); val y0 = max(0, b.top - pad); val x1 = min(src.width, b.right + pad); val y1 = min(src.height, b.bottom + pad)
        val side = min(x1 - x0, y1 - y0).coerceAtLeast(16); val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
        val cl = max(0, cx - side / 2); val ct = max(0, cy - side / 2)
        val crop = Bitmap.createBitmap(src, cl, ct, min(side, src.width - cl), min(side, src.height - ct)); val th = Bitmap.createScaledBitmap(crop, 96, 96, true); if (crop !== src) crop.recycle()
        val bos = ByteArrayOutputStream(); th.compress(Bitmap.CompressFormat.JPEG, 82, bos); th.recycle()
        return FaceResult(emb, bos.toByteArray(), size, floatArrayOf(b.left / src.width.toFloat(), b.top / src.height.toFloat(), b.right / src.width.toFloat(), b.bottom / src.height.toFloat()), f.smilingProbability?.let { it > .6f })
    }

    private fun embed(bmp: Bitmap): FloatArray {
        val px = IntArray(112 * 112); bmp.getPixels(px, 0, 112, 0, 0, 112, 112); val fb = FloatBuffer.allocate(3 * 112 * 112)
        for (ch in 0..2) for (p in px) fb.put((((p shr (16 - 8 * ch)) and 0xff) - 127.5f) / 127.5f)   // RGB order, (x-127.5)/127.5
        fb.rewind()
        OnnxTensor.createTensor(env, fb, longArrayOf(1, 3, 112, 112)).use { t ->
            session.run(mapOf(session.inputNames.first() to t)).use { r -> @Suppress("UNCHECKED_CAST") val o = (r[0].value as Array<FloatArray>)[0]
                var s = 0f; for (x in o) s += x * x; s = sqrt(s).coerceAtLeast(1e-8f); return FloatArray(o.size) { o[it] / s } } }
    }
}
