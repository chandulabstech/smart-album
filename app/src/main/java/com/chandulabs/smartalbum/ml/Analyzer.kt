package com.chandulabs.smartalbum.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.chandulabs.smartalbum.CatalogRow
import com.chandulabs.smartalbum.Photo
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

class Analysis(val rows: List<CatalogRow>, val embedding: FloatArray, val summary: String, val faces: List<FaceResult>)

private val CITIES = listOf(
    Triple("Mumbai", 19.08, 72.88), Triple("Delhi", 28.61, 77.21), Triple("Bengaluru", 12.97, 77.59), Triple("Hyderabad", 17.39, 78.49), Triple("Chennai", 13.08, 80.27),
    Triple("Kolkata", 22.57, 88.36), Triple("Pune", 18.52, 73.86), Triple("Ahmedabad", 23.02, 72.57), Triple("Jaipur", 26.91, 75.79), Triple("Goa", 15.5, 73.83),
    Triple("Kochi", 9.93, 76.27), Triple("Visakhapatnam", 17.69, 83.22), Triple("Vijayawada", 16.51, 80.65), Triple("Tirupati", 13.63, 79.42), Triple("Lucknow", 26.85, 80.95),
    Triple("Chandigarh", 30.73, 76.78), Triple("Varanasi", 25.32, 83.0), Triple("Agra", 27.18, 78.02), Triple("Mysuru", 12.3, 76.65), Triple("Coimbatore", 11.0, 76.96),
    Triple("New York", 40.71, -74.01), Triple("Los Angeles", 34.05, -118.24), Triple("San Francisco", 37.77, -122.42), Triple("Toronto", 43.65, -79.38), Triple("London", 51.51, -0.13),
    Triple("Paris", 48.86, 2.35), Triple("Berlin", 52.52, 13.4), Triple("Rome", 41.9, 12.5), Triple("Dubai", 25.2, 55.27), Triple("Singapore", 1.35, 103.82),
    Triple("Bangkok", 13.76, 100.5), Triple("Kuala Lumpur", 3.14, 101.69), Triple("Hong Kong", 22.32, 114.17), Triple("Tokyo", 35.68, 139.69), Triple("Seoul", 37.57, 126.98),
    Triple("Sydney", -33.87, 151.21), Triple("Istanbul", 41.01, 28.98), Triple("Colombo", 6.93, 79.86), Triple("Kathmandu", 27.72, 85.32), Triple("Dhaka", 23.81, 90.41),
)
private fun rad(x: Double) = Math.toRadians(x)
private fun hav(a: Double, b: Double, c: Double, d: Double): Double {
    val h = sin(rad(c - a) / 2).pow(2) + cos(rad(a)) * cos(rad(c)) * sin(rad(d - b) / 2).pow(2)
    return 12742 * asin(sqrt(h))
}
private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private val DAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

class Analyzer(private val ctx: Context, val clip: Clip, private val faceEngine: FaceEngine) {
    private val faceDet by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL).setMinFaceSize(0.04f).setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build()) }
    private val ocr by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build()) }

    /** Decode a downsampled, correctly rotated bitmap (never the full-size image, keeps memory low). */
    fun decode(uri: Uri, maxSide: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0) return null
        var s = 1; while (max(opts.outWidth, opts.outHeight) / (s * 2) >= maxSide) s *= 2
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s; inPreferredConfig = Bitmap.Config.ARGB_8888 }) } ?: return null
        val rot = try { ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0 } catch (_: Exception) { 0 }
        if (rot == 0) return bmp
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true).also { if (it !== bmp) bmp.recycle() }
    }

    /** A representative frame of a video (about 10% in, so we skip fade-ins). */
    fun videoFrame(uri: Uri, durationMs: Long, maxSide: Int): Bitmap? {
        val r = android.media.MediaMetadataRetriever()
        return try { r.setDataSource(ctx, uri); val f = r.getFrameAtTime(maxOf(0L, durationMs) * 100, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(-1) ?: return null
            val sc = maxSide.toFloat() / max(f.width, f.height); if (sc < 1f) Bitmap.createScaledBitmap(f, (f.width * sc).roundToInt(), (f.height * sc).roundToInt(), true) else f
        } catch (e: Exception) { null } finally { try { r.release() } catch (_: Exception) {} }
    }

    suspend fun analyze(p: Photo): Analysis {
        val uri = Uri.parse(p.uri); val rows = ArrayList<CatalogRow>(); fun add(k: String, v: Any?, s: Float = 1f) { val t = v?.toString()?.trim()?.lowercase(); if (!t.isNullOrEmpty()) rows += CatalogRow(photoId = p.id, key = k, value = t, score = s) }
        val big = (if (p.isVideo) videoFrame(uri, p.duration, 1280) else decode(uri, 1280)) ?: error("cannot decode")
        val sc = 512f / max(big.width, big.height); val bmp = if (sc < 1f) Bitmap.createScaledBitmap(big, (big.width * sc).roundToInt(), (big.height * sc).roundToInt(), true) else big
        // ---- metadata (EXIF, GPS, dates)
        add("meta.file_name", p.name); add("meta.width", p.w); add("meta.height", p.h); add("meta.file_size_kb", p.size / 1024)
        val mp = p.w * p.h / 1e6; add("meta.megapixels", "%.1f".format(Locale.US, mp)); add("meta.aspect_ratio", "%.2f".format(Locale.US, p.w.toFloat() / max(1, p.h)))
        add("meta.orientation", if (p.w > p.h * 1.05) "landscape" else if (p.h > p.w * 1.05) "portrait" else "square")
        add("meta.resolution_class", if (mp >= 12) "high resolution" else if (mp >= 2) "medium resolution" else "low resolution")
        add("meta.file_type", p.name.substringAfterLast('.', "").uppercase())
        if (p.isVideo) { add("media_type", "video"); add("media_type", "videos"); val sec = p.duration / 1000; add("meta.duration_seconds", sec); add("meta.video_length", if (sec < 15) "short clip" else if (sec < 120) "medium video" else "long video") } else add("media_type", "photo")
        var lat: Double? = null; var lon: Double? = null
        try {
            val u = try { MediaStore.setRequireOriginal(uri) } catch (_: Exception) { uri }
            (try { ctx.contentResolver.openInputStream(u) } catch (_: Exception) { ctx.contentResolver.openInputStream(uri) })?.use { st ->
                val ex = ExifInterface(st)
                add("meta.camera_make", ex.getAttribute(ExifInterface.TAG_MAKE)); add("meta.camera_model", ex.getAttribute(ExifInterface.TAG_MODEL)); add("meta.lens", ex.getAttribute(ExifInterface.TAG_LENS_MODEL))
                add("meta.iso", ex.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)); ex.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { add("meta.aperture", "f/%.1f".format(Locale.US, it)) }
                ex.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let { add("meta.exposure_time", if (it < 1) "1/${(1 / it).roundToInt()}s" else "${it}s") }
                ex.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }?.let { add("meta.focal_length_mm", it.roundToInt()) }
                ex.getAttributeInt(ExifInterface.TAG_FLASH, -1).takeIf { it >= 0 }?.let { add("meta.flash", if (it and 1 == 1) "fired" else "off") }
                ex.latLong?.let { lat = it[0]; lon = it[1] }
            }
        } catch (_: Exception) {}
        val cal = Calendar.getInstance().apply { timeInMillis = p.takenAt }; val h = cal.get(Calendar.HOUR_OF_DAY); val mo = cal.get(Calendar.MONTH)
        add("meta.date_taken", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(p.takenAt)); add("meta.time_taken", SimpleDateFormat("HH:mm", Locale.US).format(p.takenAt))
        add("meta.year", cal.get(Calendar.YEAR)); add("meta.month", MONTHS[mo]); add("meta.weekday", DAYS[cal.get(Calendar.DAY_OF_WEEK) - 1])
        add("meta.part_of_day", if (h < 5) "night" else if (h < 12) "morning" else if (h < 17) "afternoon" else if (h < 21) "evening" else "night")
        add("meta.weekend", if (cal.get(Calendar.DAY_OF_WEEK) in listOf(1, 7)) "yes" else "no")
        add("meta.season_by_date", if (mo in listOf(11, 0, 1)) "winter" else if (mo < 5) "spring" else if (mo < 8) "summer" else if (mo < 11) "autumn" else "winter")
        if (lat != null && lon != null && (lat != 0.0 || lon != 0.0)) {
            add("meta.gps_lat", "%.5f".format(Locale.US, lat)); add("meta.gps_lon", "%.5f".format(Locale.US, lon))
            val best = CITIES.minBy { hav(lat!!, lon!!, it.second, it.third) }; val d = hav(lat!!, lon!!, best.second, best.third)
            add("meta.place", if (d < 150) best.first else "near ${best.first} (${d.roundToInt()} km)")
        }
        // ---- colors & quality
        pixelRows(bmp).forEach { (k, v) -> add("look.$k", v) }
        // ---- AI tags (CLIP) + ML Kit evidence, then gating so labels are only kept when there is evidence
        val emb = clip.embedImage(bmp); val raw = clip.classify(emb)
        val img512 = InputImage.fromBitmap(bmp, 0); val imgBig = InputImage.fromBitmap(big, 0)
        val kit = try { labeler.process(img512).await().associate { it.text.lowercase() to it.confidence } } catch (_: Exception) { emptyMap() }
        kit.forEach { (t, c) -> add("object", t, c) }
        var faceList = emptyList<FaceResult>()
        try {
            val faces = faceDet.process(imgBig).await(); val fr = ArrayList<FaceResult>()
            for (f in faces) { try { faceEngine.process(big, f)?.let { fr += it } } catch (e: Throwable) { android.util.Log.w("faces", "embed failed", e) } }
            faceList = fr; add("faces.count", faces.size)
            if (faces.isNotEmpty()) { add("faces.presence", "people"); add("faces.presence", "person")
                faces.forEach { f -> f.smilingProbability?.let { s -> add("faces.expression", if (s > .6) "smiling" else "neutral") }
                    if ((f.leftEyeOpenProbability ?: 1f) < .3f && (f.rightEyeOpenProbability ?: 1f) < .3f) add("faces.eyes", "closed") } }
        } catch (_: Exception) {}
        val nFaces = faceList.size.coerceAtLeast(0)
        val ctype = raw.firstOrNull { it.first == "content_type" }; val isFlat = ctype != null && ctype.third >= .45f && ctype.second in setOf("screenshot", "document or receipt", "map", "meme", "artwork") || kit.containsKey("screenshot") && (kit["screenshot"] ?: 0f) > .7f
        val ANIMALS = setOf("cat", "dog", "bird", "horse", "cow", "fish", "elephant", "monkey", "rabbit", "butterfly", "insect", "sheep", "goat", "lion", "tiger", "bear", "deer", "snake", "turtle", "parrot", "duck", "chicken", "camel")
        val kitAnimals = kit.filter { it.key in ANIMALS && it.value >= .6f }.keys
        val animalGeneric = kit.any { it.key in setOf("pet", "mammal", "animal", "wildlife", "fauna", "vertebrate", "carnivore", "livestock") && it.value >= .6f }
        val FOOD = setOf("food", "dish", "cuisine", "meal", "pizza", "cake", "fruit", "drink", "dessert", "vegetable", "snack", "bread", "fast food", "baked goods", "ingredient", "recipe", "tableware", "junk food", "produce", "tea", "coffee", "beverage", "breakfast", "lunch", "dinner")
        val VEHICLE = setOf("car", "vehicle", "bus", "truck", "bicycle", "motorcycle", "train", "airplane", "boat", "wheel", "tire", "automotive", "motor vehicle", "land vehicle", "aircraft", "watercraft", "van")
        val PERSONISH = setOf("person", "people", "crowd", "selfie", "baby", "toddler", "child", "boy", "girl", "man", "woman", "face", "smile", "skin", "hair", "forehead", "cheek", "chin", "eyebrow", "nose", "lip", "facial expression", "human", "team", "fun", "event", "party")
        val PERSON_SUBJECTS = setOf("person", "group of people", "baby", "child", "selfie")
        val hasPerson = nFaces > 0 || kit.any { it.key in setOf("person", "people", "crowd", "selfie", "baby", "toddler", "child", "boy", "girl", "man", "woman", "face", "smile", "human") && it.value >= .6f }
        val foodOk = kit.any { it.key in FOOD && it.value >= .6f }; val vehOk = kit.any { it.key in VEHICLE && it.value >= .6f }
        val flatDrop = setOf("scene", "activity", "mood", "event", "season", "weather", "time_of_day", "natural_element", "animal", "food_type", "vehicle", "landmark_type", "clothing", "people_count", "shot_type", "composition", "temperature", "setting", "quality")
        val tags = ArrayList<Triple<String, String, Float>>()
        for (t in raw) {
            val g = t.first; val p = t.third; val l = if (g == "setting") (if ("indoor" in t.second) "indoors" else "outdoors") else t.second
            if (isFlat && g in flatDrop) continue
            if (g == "subject" && l in ANIMALS) continue                                  // animals come only from ML Kit evidence below
            if (g == "subject" && l in PERSON_SUBJECTS && !hasPerson) continue
            if (g == "subject" && l in setOf("food", "a drink", "drink") && !foodOk && p < .5f) continue
            if (g == "subject" && l in setOf("car", "motorcycle", "bicycle", "bus", "truck", "train", "airplane", "boat") && !vehOk) continue
            if (g == "animal") continue
            if (g == "food_type" && !foodOk) continue
            if (g == "vehicle" && !vehOk) continue
            if (g == "people_count") continue
            if (g in setOf("shot_type", "clothing") && !hasPerson) continue
            if (g == "style" && l == "scanned document" && !(ctype?.second == "document or receipt" && ctype.third >= .45f)) continue
            if (g == "subject" && p < .2f && !(l in PERSON_SUBJECTS)) continue
            tags += Triple(g, l, p)
        }
        for (a in kitAnimals) { tags += Triple("animal", a, kit[a]!!); tags += Triple("subject", a, kit[a]!!) }
        if (kitAnimals.isEmpty() && animalGeneric) raw.filter { it.first == "animal" }.firstOrNull()?.let { tags += Triple("animal", it.second, it.third) }
        // people count from the real face detector, not from CLIP
        if (nFaces > 0) tags += Triple("people_count", if (nFaces == 1) "one person" else if (nFaces == 2) "two people" else if (nFaces <= 5) "three to five people" else "a crowd of people", 1f)
        tags.forEach { add(it.first, it.second, it.third) }
        try { val t = ocr.process(imgBig).await().text.replace("\\s+".toRegex(), " ").trim(); if (t.length >= 4) add("text.ocr", t.take(1000)) } catch (_: Exception) {}
        if (bmp !== big) bmp.recycle(); big.recycle()
        val top = { k: String -> tags.filter { it.first == k }.map { it.second } }
        val summary = (top("subject") + top("scene") + top("activity") + top("food_type") + top("event")).distinct().take(8).joinToString(", ")
        add("summary", summary)
        return Analysis(rows, emb, summary, faceList)
    }

    private fun pixelRows(src: Bitmap): List<Pair<String, Any>> {
        val r = 128f / max(src.width, src.height); val w = max(8, (src.width * r).roundToInt()); val h = max(8, (src.height * r).roundToInt())
        val b = Bitmap.createScaledBitmap(src, w, h, true); val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); if (b !== src) b.recycle()
        val n = w * h; val lum = FloatArray(n); var R = 0.0; var G = 0.0; var B = 0.0; var sat = 0.0; val hist = IntArray(COLOR_NAMES.size)
        val rg = FloatArray(n); val yb = FloatArray(n)
        for (i in 0 until n) { val c = px[i]; val r0 = (c shr 16) and 0xff; val g0 = (c shr 8) and 0xff; val b0 = c and 0xff; R += r0; G += g0; B += b0
            lum[i] = .299f * r0 + .587f * g0 + .114f * b0; val mx = max(r0, max(g0, b0)); val mn = min(r0, min(g0, b0)); sat += if (mx > 0) (mx - mn).toDouble() / mx else 0.0
            rg[i] = (r0 - g0).toFloat(); yb[i] = .5f * (r0 + g0) - b0
            var best = 0; var bd = Int.MAX_VALUE; for (k in COLOR_NAMES.indices) { val t = COLOR_NAMES[k].second; val d = (t[0] - r0) * (t[0] - r0) + (t[1] - g0) * (t[1] - g0) + (t[2] - b0) * (t[2] - b0); if (d < bd) { bd = d; best = k } }
            hist[best]++ }
        val mean = lum.average(); val sd = sqrt(lum.map { (it - mean) * (it - mean) }.average())
        var lap = 0.0; var lapN = 0; var edges = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) { val i = y * w + x; val l = 4 * lum[i] - lum[i - 1] - lum[i + 1] - lum[i - w] - lum[i + w]; lap += l * l; lapN++; if (abs(l) > 40) edges++ }
        fun sdv(a: FloatArray): Double { val m = a.average(); return sqrt(a.map { (it - m) * (it - m) }.average()) }
        val sharp = lap / max(1, lapN); val ms = sat / n; val avg = doubleArrayOf(R / n, G / n, B / n)
        val dom = hist.indices.sortedByDescending { hist[it] }.filter { hist[it].toDouble() / n > .06 }.take(3).joinToString(", ") { COLOR_NAMES[it].first }
        return listOf("avg_color" to "#%02x%02x%02x".format(avg[0].toInt(), avg[1].toInt(), avg[2].toInt()), "dominant_colors" to dom, "brightness" to mean.roundToInt(), "contrast" to sd.roundToInt(),
            "saturation" to "%.2f".format(Locale.US, ms), "colorfulness" to hypot(sdv(rg), sdv(yb)).roundToInt(), "sharpness" to sharp.roundToInt(), "edge_density" to "%.3f".format(Locale.US, edges.toDouble() / max(1, lapN)),
            "is_black_white" to (if (ms < .06) "yes" else "no"), "light_level" to (if (mean < 60) "dark" else if (mean > 190) "bright" else "normal"),
            "blur_level" to (if (sharp < 60) "blurry" else if (sharp > 400) "very sharp" else "sharp"),
            "color_temperature" to (if (avg[0] > avg[2] * 1.08) "warm" else if (avg[2] > avg[0] * 1.08) "cool" else "neutral"))
    }
}
