package com.chandulabs.smartalbum.ml

import android.content.Context
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The AI models are not stored in the source repository. On first run they are downloaded once from their original
 * public sources and checked against a SHA-256 hash. Developer builds may still bundle them as assets; those are used first.
 */
object ModelStore {
    class Model(val name: String, val url: String, val size: Long, val sha256: String)
    val models = listOf(
        Model("vision_model_quantized.onnx", "https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/vision_model_quantized.onnx", 89117001, "583fd1110a514667812fee7d684952aaf82a99b959760c8d7dca7e0ab9839299"),
        Model("text_model_quantized.onnx", "https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/onnx/text_model_quantized.onnx", 64504507, "73baab855d406190da9faa498cfedf65f15cf309f4cc7385b7b032e6d08e5c3a"),
        Model("tokenizer.json", "https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main/tokenizer.json", 2224119, "f7f3b7af117d467b58374797691a6438d3e6b9e9cef800dfd5dced7f697a90cd"),
        Model("face_recog.onnx", "https://huggingface.co/immich-app/buffalo_s/resolve/main/recognition/model.onnx", 13616099, "9cc6e4a75f0e2bf0b1aed94578f144d15175f357bdc05e815e5c4a02b319eb4f"),
    )
    val totalBytes get() = models.sumOf { it.size }

    fun dir(ctx: Context) = File(ctx.filesDir, "models").apply { mkdirs() }
    fun file(ctx: Context, name: String) = File(dir(ctx), name)
    fun hasAsset(ctx: Context, name: String) = try { ctx.assets.list("")?.contains(name) == true } catch (_: Exception) { false }
    fun has(ctx: Context, m: Model) = hasAsset(ctx, m.name) || file(ctx, m.name).let { it.exists() && it.length() == m.size }
    fun available(ctx: Context) = models.all { has(ctx, it) }
    /** Opens a model file from bundled assets if present, otherwise from the downloaded copy. */
    fun open(ctx: Context, name: String): InputStream = if (hasAsset(ctx, name)) ctx.assets.open(name) else file(ctx, name).inputStream()

    /** Downloads whatever is missing. [onProgress] gets 0..1 and a short message. Resumes partial downloads. Throws on failure. */
    fun download(ctx: Context, onProgress: (Float, String) -> Unit) {
        val total = totalBytes.toFloat(); var done = models.filter { has(ctx, it) }.sumOf { it.size }
        for (m in models) {
            if (has(ctx, m)) continue
            val out = file(ctx, m.name); val part = File(out.path + ".part")
            var have = if (part.exists()) part.length() else 0L; if (have > m.size) { part.delete(); have = 0 }
            val c = URL(m.url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 60_000; c.instanceFollowRedirects = true; c.setRequestProperty("User-Agent", "SmartAlbum")
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code != 200 && code != 206) { c.disconnect(); error("Download failed (HTTP $code) for ${m.name}") }
            if (code == 200) { have = 0; part.delete() }
            val mb = m.size / 1_048_576
            c.inputStream.use { i -> java.io.FileOutputStream(part, have > 0).use { o -> val buf = ByteArray(1 shl 16); var n: Int
                while (i.read(buf).also { n = it } > 0) { o.write(buf, 0, n); have += n; onProgress(((done + have) / total).coerceIn(0f, 1f), "Downloading AI models (first time only)… ${m.name.substringBefore('_').substringBefore('.')}  ${have / 1_048_576} of $mb MB") } } }
            c.disconnect()
            if (part.length() != m.size || sha(part) != m.sha256) { part.delete(); error("Downloaded file for ${m.name} is corrupted, please try again") }
            part.renameTo(out); done += m.size
        }
        onProgress(1f, "AI models ready")
    }
    private fun sha(f: File): String { val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(1 shl 16); var n: Int; while (i.read(b).also { n = it } > 0) d.update(b, 0, n) }; return d.digest().joinToString("") { "%02x".format(it) } }
}
