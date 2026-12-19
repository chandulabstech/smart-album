package com.chandulabs.smartalbum

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.chandulabs.smartalbum.ml.Analyzer
import com.chandulabs.smartalbum.ml.Clip
import com.chandulabs.smartalbum.ml.FaceEngine
import com.chandulabs.smartalbum.ml.ModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Which gallery folders the user wants analysed. Nothing is analysed until the user has chosen. */
object ScanScope {
    class State(val chosen: Boolean, val all: Boolean, val folders: Set<String>) { fun includes(folder: String) = chosen && (all || folder in folders) }
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("scope", Context.MODE_PRIVATE)
    fun load(c: Context): State { val p = prefs(c); return State(p.getBoolean("chosen", false), p.getBoolean("all", false), p.getStringSet("folders", emptySet())!!.toSet()) }
    fun save(c: Context, all: Boolean, folders: Set<String>) { prefs(c).edit().putBoolean("chosen", true).putBoolean("all", all).putStringSet("folders", folders).apply() }
}

/**
 * Process-wide photo analysis. The screen, the foreground service and the background worker all call the same
 * functions here, and a lock guarantees that only one scan runs at a time.
 */
object ScanEngine {
    var status by mutableStateOf("Ready"); var progress by mutableStateOf<Float?>(null)
    var scanning by mutableStateOf(false); var modelReady by mutableStateOf(false)
    var done by mutableStateOf(0); var total by mutableStateOf(0)
    /** Estimated time left for the current scan, e.g. "about 6 min left"; empty until enough photos are done to judge. */
    var etaText by mutableStateOf("")
    private fun etaFormat(sec: Long): String = when { sec < 45 -> "less than a minute left"; sec < 90 * 60 -> "about ${(sec + 30) / 60} min left"; else -> "about ${sec / 3600} h ${(sec % 3600 + 30) / 60} min left" }
    /** Bumped whenever a photo gets new AI data, so cached embeddings know to refresh. */
    @Volatile var gen = 0

    private val scanLock = Mutex(); private val clusterLock = Mutex(); private val syncLock = Mutex()
    private var clipI: Clip? = null; private var analyzerI: Analyzer? = null

    fun clip(ctx: Context): Clip = clipI ?: synchronized(this) { clipI ?: Clip(ctx.applicationContext).also { clipI = it } }
    private fun analyzer(ctx: Context): Analyzer = analyzerI ?: synchronized(this) { analyzerI ?: Analyzer(ctx.applicationContext, clip(ctx), FaceEngine(ctx.applicationContext)).also { analyzerI = it } }

    /** Loads the AI model if its files are on the phone. Returns false when they still have to be downloaded. */
    fun ensureModel(ctx: Context): Boolean {
        if (modelReady) return true
        if (!ModelStore.available(ctx)) return false
        clip(ctx).load { status = it }; modelReady = true; return true
    }

    /** Adds photos and videos that are on the phone but not yet in the library. */
    suspend fun importMedia(ctx: Context) {
        val app = ctx.applicationContext; val dao = AppDb.get(app).dao()
        status = "Reading your gallery…"; val known = dao.allIds().toHashSet(); val batch = ArrayList<Photo>()
        val noFolder = dao.idsWithoutFolder().toHashSet(); val seen = HashSet<Long>(); var queried = 0
        for (video in listOf(false, true)) {
            val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, if (video) MediaStore.Video.Media.DURATION else MediaStore.MediaColumns._ID)
            try { app.contentResolver.query(base, proj, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) { val id = c.getLong(0); seen += id; if (id in known) { if (id in noFolder) c.getString(7)?.let { dao.setFolder(id, it) }; continue }
                    val taken = c.getLong(2).takeIf { it > 0 } ?: (c.getLong(3) * 1000)
                    batch += Photo(id, ContentUris.withAppendedId(base, id).toString(), c.getString(1) ?: "item$id", taken, c.getInt(4), c.getInt(5), c.getLong(6), folder = c.getString(7) ?: "", isVideo = video, duration = if (video) c.getLong(8) else 0)
                    if (batch.size >= 500) { dao.insertPhotos(batch.toList()); batch.clear() } } }; queried++ } catch (e: CancellationException) { throw e } catch (e: Exception) { android.util.Log.w("import", "query failed (video=$video)", e) }
        }
        if (batch.isNotEmpty()) dao.insertPhotos(batch)
        // forget photos that were deleted outside the app (only when both gallery queries worked, never on an empty result)
        if (queried == 2 && seen.isNotEmpty()) { val gone = known - seen
            if (gone.isNotEmpty()) { for (c in gone.toList().chunked(500)) { dao.deletePhotos(c); c.forEach { dao.clearRows(it); dao.clearFaces(it) } }; dao.deleteEmptyPeople() } }
        status = "Gallery indexed"
    }

    /** Analyses every photo that has not been analysed yet. Returns how many were processed, or -1 if a scan is already running. */
    suspend fun scan(ctx: Context): Int {
        if (!scanLock.tryLock()) return -1
        val app = ctx.applicationContext; val dao = AppDb.get(app).dao(); var n = 0
        try {
            scanning = true
            if (!ensureModel(app)) { status = "AI models not downloaded yet"; return 0 }
            val scope = ScanScope.load(app)
            if (!scope.chosen) { status = "Choose which folders to analyse first"; return 0 }
            val list = dao.pending().filter { scope.includes(it.folder) }; total = list.size; done = 0; etaText = ""; val stamps = ArrayDeque<Long>()
            val analyzer = analyzer(app)
            for (p in list) { currentCoroutineContext().ensureActive()
                progress = done.toFloat() / list.size; status = "Analysing ${done + 1}/${list.size} · ${p.name}"
                try { val a = analyzer.analyze(p); dao.clearRows(p.id); dao.insertRows(a.rows); dao.putEmbedding(Embedding(p.id, Clip.toBytes(a.embedding))); dao.markAnalyzed(p.id, 1, a.summary); gen++
                    dao.clearFaces(p.id); if (a.faces.isNotEmpty()) dao.insertFaces(a.faces.map { Face(photoId = p.id, personId = null, emb = Clip.toBytes(it.embedding), thumb = it.thumb, size = it.size, l = it.box[0], t = it.box[1], r = it.box[2], b = it.box[3]) })
                    if ((done + 1) % 15 == 0) clusterFaces(dao) }
                catch (e: CancellationException) { throw e }
                catch (e: Throwable) { android.util.Log.w("scan", "failed ${p.name}", e); dao.markAnalyzed(p.id, 2, null) }
                done++; n++
                stamps.addLast(System.currentTimeMillis()); if (stamps.size > 25) stamps.removeFirst()
                if (stamps.size >= 5) { val perPhoto = (stamps.last() - stamps.first()) / (stamps.size - 1); etaText = etaFormat(perPhoto * (list.size - done) / 1000) } }
            status = "Grouping faces…"; clusterFaces(dao)
            status = "Done · analysed ${pn(n)}"
        } catch (e: CancellationException) { status = "Paused · $n done"; throw e }
        catch (e: Throwable) { status = "Scan error: ${e.message}"; android.util.Log.e("scan", "scan", e) }
        finally { scanning = false; progress = null; etaText = ""; scanLock.unlock() }
        return n
    }

    suspend fun pendingCount(ctx: Context): Int { val sc = ScanScope.load(ctx); if (!sc.chosen) return 0; return AppDb.get(ctx.applicationContext).dao().pendingByFolder().first().filter { sc.includes(it.name) }.sumOf { it.n } }

    // ---------- people (face groups) ----------
    suspend fun clusterFaces(dao: PhotoDao) = clusterLock.withLock {
        val all = dao.allFaces(); if (all.none { it.personId == null }) return@withLock
        val emb = all.associate { it.id to Clip.fromBytes(it.emb) }
        val sum = HashMap<Long, FloatArray>(); val cnt = HashMap<Long, Int>()
        fun addTo(p: Long, e: FloatArray) { val v = sum.getOrPut(p) { FloatArray(e.size) }; for (i in e.indices) v[i] += e[i]; cnt[p] = (cnt[p] ?: 0) + 1 }
        all.filter { it.personId != null }.forEach { addTo(it.personId!!, emb[it.id]!!) }
        // average-link similarity = dot(face, mean of members): robust against chaining of look-alike faces
        fun avgSim(e: FloatArray, p: Long): Float { val v = sum[p]!!; val n = cnt[p]!!; var d = 0f; for (i in e.indices) d += e[i] * v[i]; return d / n }
        for (f in all.filter { it.personId == null }.sortedByDescending { it.size }) {
            val e = emb[f.id]!!; var best: Long? = null; var bs = -1f
            for (p in sum.keys) { val sc = avgSim(e, p); if (sc > bs) { bs = sc; best = p } }
            val need = if (f.size >= 64) .50f else .55f
            val pid = if (best != null && bs >= need) best else if (f.size >= 64) dao.addPerson(Person(name = "")) else null
            if (pid != null) { dao.assignFace(f.id, pid); addTo(pid, e) }
        }
        // merge clusters of the same person that were split (average-link between clusters)
        var merged = true
        while (merged) { merged = false; val ids = sum.keys.toList(); var bestPair: Pair<Long, Long>? = null; var bv = .52f
            for (i in ids.indices) for (j in i + 1 until ids.size) { val a = sum[ids[i]]!!; val b = sum[ids[j]]!!; var d = 0f; for (k in a.indices) d += a[k] * b[k]; d /= (cnt[ids[i]]!! * cnt[ids[j]]!!); if (d > bv) { bv = d; bestPair = ids[i] to ids[j] } }
            bestPair?.let { (x, y) -> val keep = if (cnt[x]!! >= cnt[y]!!) x else y; val drop = if (keep == x) y else x
                val named = dao.peopleList().associateBy { it.id }; val (kp, dp) = named[keep] to named[drop]
                if (dp != null && dp.name.isNotBlank() && (kp?.name ?: "").isBlank()) dao.renamePerson(keep, dp.name)
                dao.moveFaces(drop, keep); dao.deletePerson(drop)
                val sv = sum[keep]!!; val dv = sum.remove(drop)!!; for (k in sv.indices) sv[k] += dv[k]; cnt[keep] = cnt[keep]!! + cnt.remove(drop)!!; merged = true } }
        syncPersonAlbums(dao)
    }

    /** Every named, visible person gets an album with their name that mirrors their photos; stale ones are removed. */
    suspend fun syncPersonAlbums(dao: PhotoDao) = syncLock.withLock {
        val people = dao.peopleList().filter { it.name.isNotBlank() && !it.hidden }.associateBy { it.id }
        val albums = dao.albumsList().filter { it.personId != null }
        for (a in albums) if (a.personId !in people) { dao.clearAlbum(a.id); dao.deleteAlbum(a.id) }
        for (p in people.values) {
            val existing = albums.firstOrNull { it.personId == p.id }
            val aid = existing?.id ?: dao.addAlbum(Album(name = p.name, personId = p.id))
            if (existing != null && existing.name != p.name) dao.renameAlbum(aid, p.name)
            val want = dao.photoIdsOfPerson(p.id).toSet(); val have = dao.albumIds(aid).toSet()
            (want - have).takeIf { it.isNotEmpty() }?.let { add -> add.chunked(400).forEach { c -> dao.addAuto(c.map { AlbumPhoto(aid, it, false) }) } }
            (have - want).takeIf { it.isNotEmpty() }?.let { rm -> rm.toList().chunked(400).forEach { c -> dao.removeAuto(aid, c) } }
        }
    }
}
