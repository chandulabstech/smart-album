package com.chandulabs.smartalbum.ml

import ai.onnxruntime.*
import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.text.Normalizer
import kotlin.math.exp
import kotlin.math.sqrt

/** CLIP BPE tokenizer (same vocabulary the web version used). */
class ClipTokenizer(ctx: Context) {
    private val vocab = HashMap<String, Int>(); private val ranks = HashMap<String, Int>()
    private val byteEnc = HashMap<Int, Char>(); private val cache = HashMap<String, List<Int>>()
    private val pat = Regex("""<\|startoftext\|>|<\|endoftext\|>|'s|'t|'re|'ve|'m|'ll|'d|[\p{L}]+|[\p{N}]|[^\s\p{L}\p{N}]+""", RegexOption.IGNORE_CASE)
    val sot = 49406; val eot = 49407
    init {
        val j = JSONObject(ModelStore.open(ctx, "tokenizer.json").bufferedReader().use { it.readText() }).getJSONObject("model")
        val v = j.getJSONObject("vocab"); v.keys().forEach { vocab[it] = v.getInt(it) }
        val m = j.getJSONArray("merges"); for (i in 0 until m.length()) ranks[m.getString(i)] = i
        val bs = ArrayList<Int>(); bs += 33..126; bs += 161..172; bs += 174..255; val cs = ArrayList(bs); var n = 0
        for (b in 0..255) if (b !in bs) { bs += b; cs += 256 + n; n++ }
        for (i in bs.indices) byteEnc[bs[i]] = cs[i].toChar()
    }
    private fun bpe(tok: String): List<Int> = cache.getOrPut(tok) {
        var w = tok.map { it.toString() }.toMutableList(); w[w.lastIndex] = w.last() + "</w>"
        while (w.size > 1) {
            var best = Int.MAX_VALUE; var bi = -1
            for (i in 0 until w.size - 1) { val r = ranks[w[i] + " " + w[i + 1]]; if (r != null && r < best) { best = r; bi = i } }
            if (bi < 0) break; w[bi] = w[bi] + w[bi + 1]; w.removeAt(bi + 1)
        }
        w.mapNotNull { vocab[it] }
    }
    fun encode(text: String): List<Int> {
        val t = Normalizer.normalize(text, Normalizer.Form.NFC).replace(Regex("\\s+"), " ").trim().lowercase()
        val ids = arrayListOf(sot)
        for (m in pat.findAll(t)) { val s = m.value.toByteArray(Charsets.UTF_8).map { byteEnc[it.toInt() and 0xff]!! }.joinToString(""); ids += bpe(s) }
        ids += eot; return if (ids.size > 77) ids.take(76) + eot else ids
    }
}

class Clip(private val ctx: Context) {
    private val env = OrtEnvironment.getEnvironment()
    private val tok by lazy { ClipTokenizer(ctx) }
    private var vision: OrtSession? = null; private var text: OrtSession? = null
    private var labelEmb: Array<FloatArray>? = null   // flattened in GROUPS order
    private val mean = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f); private val std = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

    private fun session(name: String, o: OrtSession.SessionOptions): OrtSession = ortSession(env, ctx, name, o)
    private fun modelFile(name: String): File {   // copy asset to disk once so ONNX Runtime can memory-map it
        val f = File(ctx.filesDir, name); if (f.exists() && f.length() > 1000) return f
        ctx.assets.open(name).use { i -> File(ctx.filesDir, "$name.tmp").outputStream().use { o -> i.copyTo(o, 1 shl 20) } }
        File(ctx.filesDir, "$name.tmp").renameTo(f); return f
    }
    @Synchronized fun load(onStatus: (String) -> Unit) {
        if (vision != null) return
        onStatus("Preparing AI model (first run only)…")
        val o = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4); setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT) }
        vision = session("vision_model_quantized.onnx", o)
        text = session("text_model_quantized.onnx", OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) })
        val lf = File(ctx.filesDir, "labels-v1.bin")
        if (lf.exists()) { val b = ByteBuffer.wrap(lf.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); val n = b.remaining() / 512
            labelEmb = Array(n) { i -> FloatArray(512).also { b.get(it) } } }
        else {
            onStatus("Building label index (first run only)…")
            val all = GROUPS.flatMap { g -> g.labels.map { g.tpl.replace("{}", it) } }; val out = ArrayList<FloatArray>()
            all.chunked(16).forEachIndexed { i, c -> out += embedTexts(c); onStatus("Building label index… ${minOf(all.size, (i + 1) * 16)}/${all.size}") }
            labelEmb = out.toTypedArray()
            val bb = ByteBuffer.allocate(out.size * 512 * 4).order(ByteOrder.LITTLE_ENDIAN); out.forEach { v -> v.forEach { bb.putFloat(it) } }; lf.writeBytes(bb.array())
        }
    }
    private fun norm(v: FloatArray): FloatArray { var s = 0f; for (x in v) s += x * x; s = sqrt(s).coerceAtLeast(1e-8f); return FloatArray(v.size) { v[it] / s } }

    fun embedTexts(texts: List<String>): List<FloatArray> {
        val enc = texts.map { tok.encode(it) }; val L = enc.maxOf { it.size }
        val ids = Array(texts.size) { i -> LongArray(L) { j -> (enc[i].getOrNull(j) ?: tok.eot).toLong() } }
        val mask = Array(texts.size) { i -> LongArray(L) { j -> if (j < enc[i].size) 1L else 0L } }
        val s = text!!; val inputs = HashMap<String, OnnxTensor>()
        inputs["input_ids"] = OnnxTensor.createTensor(env, ids)
        if ("attention_mask" in s.inputNames) inputs["attention_mask"] = OnnxTensor.createTensor(env, mask)
        s.run(inputs).use { r -> @Suppress("UNCHECKED_CAST") val o = (r.get("text_embeds").get().value as Array<FloatArray>); inputs.values.forEach { it.close() }; return o.map { norm(it) } }
    }
    fun embedText(t: String) = embedTexts(listOf(t))[0]

    fun embedImage(bmp: Bitmap): FloatArray {
        val sc = 224f / minOf(bmp.width, bmp.height); val nw = maxOf(224, Math.round(bmp.width * sc)); val nh = maxOf(224, Math.round(bmp.height * sc))
        val r = Bitmap.createScaledBitmap(bmp, nw, nh, true); val x0 = (nw - 224) / 2; val y0 = (nh - 224) / 2
        val px = IntArray(224 * 224); r.getPixels(px, 0, 224, x0, y0, 224, 224); if (r !== bmp) r.recycle()
        val fb = FloatBuffer.allocate(3 * 224 * 224)
        for (c in 0..2) for (p in px) { val v = ((p shr (16 - 8 * c)) and 0xff) / 255f; fb.put((v - mean[c]) / std[c]) }
        fb.rewind(); OnnxTensor.createTensor(env, fb, longArrayOf(1, 3, 224, 224)).use { t ->
            vision!!.run(mapOf("pixel_values" to t)).use { res -> @Suppress("UNCHECKED_CAST") return norm((res.get("image_embeds").get().value as Array<FloatArray>)[0]) } }
    }

    /** -> (group, label, score) for every group, same logic as the web version. */
    fun classify(emb: FloatArray): List<Triple<String, String, Float>> {
        val le = labelEmb!!; val out = ArrayList<Triple<String, String, Float>>(); var off = 0
        for (g in GROUPS) {
            val lg = FloatArray(g.labels.size) { i -> var d = 0f; val t = le[off + i]; for (k in 0 until 512) d += t[k] * emb[k]; 100f * d }
            off += g.labels.size; val m = lg.max(); val ex = FloatArray(lg.size) { exp(lg[it] - m) }; val sum = ex.sum(); val pr = FloatArray(lg.size) { ex[it] / sum }
            val order = pr.indices.sortedByDescending { pr[it] }
            val pick = if (g.single) order.take(1) else order.filterIndexed { i, ix -> i < g.k && (pr[ix] >= g.min || (i == 0 && pr[ix] >= g.min * .6f)) }
            for (ix in pick) { val l = g.labels[ix].replace(Regex("^(a|an|the)\\s+", RegexOption.IGNORE_CASE), "").trim()
                if (l.startsWith("no ") || l == "none of these") continue; out += Triple(g.name, l, Math.round(pr[ix] * 1000) / 1000f) }
        }
        return out
    }
    companion object { fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }
        fun toBytes(v: FloatArray): ByteArray { val bb = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN); v.forEach { bb.putFloat(it) }; return bb.array() }
        fun fromBytes(b: ByteArray): FloatArray { val fb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); return FloatArray(fb.remaining()).also { fb.get(it) } } }
}


/** Load a model straight from the APK (memory-mapped, no second copy on disk). Falls back to copying if the asset is compressed. */
fun ortSession(env: OrtEnvironment, ctx: Context, name: String, o: OrtSession.SessionOptions): OrtSession {
    if (ModelStore.hasAsset(ctx, name)) {
        try {
            val buf = ctx.assets.openFd(name).use { fd -> java.io.FileInputStream(fd.fileDescriptor).channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
            return env.createSession(buf, o)
        } catch (e: Exception) { android.util.Log.w("ort", "mapped load failed for $name, copying", e) }
        val copy = File(ModelStore.dir(ctx), name)
        if (!copy.exists() || copy.length() < 1000) ctx.assets.open(name).use { i -> File(copy.path + ".tmp").outputStream().use { out -> i.copyTo(out, 1 shl 20) }; File(copy.path + ".tmp").renameTo(copy) }
        return env.createSession(copy.path, o)
    }
    return env.createSession(ModelStore.file(ctx, name).path, o)   // downloaded copy
}
