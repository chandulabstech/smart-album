package com.chandulabs.smartalbum

import android.app.Application
import android.content.ContentUris
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chandulabs.smartalbum.ml.Analyzer
import com.chandulabs.smartalbum.ml.Clip
import com.chandulabs.smartalbum.ml.FaceEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.security.MessageDigest

class SearchResult(val exact: List<Photo>, val related: List<Photo>, val label: String)
class Suggestion(val key: String, val kind: String, val title: String, val subtitle: String, val ids: List<Long>, val cover: Photo?, val a: Long = 0, val b: Long = 0, val faceA: Long = 0, val faceB: Long = 0)
class Category(val name: String, val icon: String, val ids: List<Long>)

private val STOP = "a an the of in on at with and or to for from my me photo photos pic pics picture pictures image images show find all some any".split(" ").toSet()
private val SYN = mapOf("kitten" to "cat", "kitty" to "cat", "puppy" to "dog", "pup" to "dog", "kid" to "child", "kids" to "child", "children" to "child", "people" to "person", "man" to "person", "woman" to "person",
    "meal" to "food", "lunch" to "food", "dinner" to "food", "breakfast" to "food", "sea" to "beach", "ocean" to "beach", "sunrise" to "dawn", "eat" to "eating", "eats" to "eating", "play" to "playing",
    "run" to "running", "swim" to "swimming", "dance" to "dancing", "cook" to "cooking", "pet" to "animal", "pets" to "animal", "bike" to "bicycle")
private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

class AppViewModel(private val app: Application) : AndroidViewModel(app) {
    private val db = AppDb.get(app); val dao = db.dao()
    val clip = ScanEngine.clip(app)
    var status: String get() = ScanEngine.status; set(v) { ScanEngine.status = v }
    val etaText: String get() = ScanEngine.etaText
    val progress: Float? get() = ScanEngine.progress; val scanning: Boolean get() = ScanEngine.scanning
    var modelReady: Boolean get() = ScanEngine.modelReady; set(v) { ScanEngine.modelReady = v }
    var modelDownload by mutableStateOf<Float?>(null); var modelError by mutableStateOf<String?>(null)
    var unlocked by mutableStateOf(false)
    val timeline = dao.timeline().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val favorites = dao.favorites().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val archive = dao.archive().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val trash = dao.trash().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locked = dao.locked().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val folders = dao.folders().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val videos = dao.videos().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val albums = dao.albums().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var scopeState by mutableStateOf(ScanScope.load(app)); var folderDialog by mutableStateOf(false)
    /** Photos waiting for analysis inside the folders the user chose (0 until they choose). */
    val pending = combine(dao.pendingByFolder(), snapshotFlow { scopeState }) { rows, sc -> rows.filter { sc.includes(it.name) }.sumOf { it.n } }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    /** Photos waiting overall; used to ask the user which folders to analyse the first time. */
    val pendingAll = dao.pendingCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    fun setScope(all: Boolean, folders: Set<String>) { ScanScope.save(getApplication(), all, folders); scopeState = ScanScope.load(getApplication()); folderDialog = false; startScan() }
    val total = dao.total().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val people = dao.people().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val albumLinks = dao.albumLinks().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val faceCount = dao.faceCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val catalogSize = dao.catalogSize().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val deleteRequests = MutableSharedFlow<Pair<IntentSender, List<Long>>>(extraBufferCapacity = 1)
    private var embCache: List<Pair<Long, FloatArray>>? = null; private var embGen = -1

    // ---------- library import + scan ----------
    fun importGallery(userAsked: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        val before = dao.allIds().size; if (userAsked) toast("Scanning your gallery…")
        ScanEngine.importMedia(getApplication())
        // drop rows whose photo no longer exists on the phone
        if (dao.meta("clusterVer")?.v != "3") { dao.allFaces().forEach { dao.assignFace(it.id, null) }; dao.deleteEmptyPeople(); clusterFaces(); dao.putMeta(Meta("clusterVer", "3")) }
        syncPersonAlbums(); status = "Gallery indexed"; if (userAsked) { val added = dao.allIds().size - before; toast(if (added > 0) "Found $added new item${if (added == 1) "" else "s"}, analysing them now" else "Gallery is up to date, nothing new") }; if (dao.pendingCount().first() > 0 && !scanning) startScan()
    }
    /** Analysis runs in a foreground service, so it keeps going with the screen off or the app closed. */
    fun startScan() { if (scanning) return
        if (!scopeState.chosen) { folderDialog = true; return }
        viewModelScope.launch(Dispatchers.Default) {
            if (!com.chandulabs.smartalbum.ml.ModelStore.available(getApplication())) { prepareModel(); return@launch }
            ScanService.start(getApplication()) } }
    fun stopScan() { ScanService.stop(getApplication()) }
    fun prepareModel() = viewModelScope.launch(Dispatchers.Default) { if (!modelReady && modelDownload == null) try {
        modelError = null
        if (!com.chandulabs.smartalbum.ml.ModelStore.available(getApplication())) { modelDownload = 0f
            try { com.chandulabs.smartalbum.ml.ModelStore.download(getApplication()) { p, msg -> modelDownload = p; status = msg } } finally { modelDownload = null } }
        ScanEngine.ensureModel(getApplication()); status = "Ready · AI works offline"
        if (dao.pendingCount().first() > 0 && !scanning) startScan()
    } catch (e: Throwable) { android.util.Log.w("model", "prepare failed", e); modelError = e.message ?: "Could not prepare the AI models"; status = "AI models not ready" } }

    // ---------- search ----------
    suspend fun search(q: String): SearchResult = withContext(Dispatchers.Default) {
        var s = q.lowercase(); var year: Int? = null; var month: String? = null
        Regex("\\b(19|20)\\d\\d\\b").find(s)?.let { year = it.value.toInt(); s = s.replace(it.value, " ") }
        MONTHS.firstOrNull { Regex("\\b$it\\b").containsMatchIn(s) }?.let { month = it; s = s.replace(it, " ") }
        val words0 = s.split(Regex("[^a-z0-9+/'.-]+")).filter { it.isNotEmpty() && it !in STOP }.map { SYN[it] ?: if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }
        var allowed: Set<Long>? = null
        fun restrict(ids: Collection<Long>) { allowed = allowed?.intersect(ids.toSet()) ?: ids.toSet() }
        val named = dao.peopleList().filter { it.name.isNotBlank() }; val usedWords = HashSet<String>()
        for (w in words0) { val m = named.filter { it.name.lowercase().split(" ").contains(w) }; if (m.isNotEmpty()) { restrict(dao.photoIdsOfPeople(m.map { it.id })); usedWords += w } }
        val words = words0.filter { it !in usedWords }
        year?.let { restrict(dao.idsWith("meta.year", it.toString())) }; month?.let { restrict(dao.idsWith("meta.month", it)) }
        val score = HashMap<Long, Float>()
        if (words.isNotEmpty()) {
            val per = words.map { w -> val m = HashMap<Long, Float>(); dao.matchWord(w).forEach { m[it.photoId] = it.s }; if (w.length > 3) dao.containsWord(w).forEach { m.putIfAbsent(it.photoId, it.s) }; m }
            var cand = per[0].keys.filter { id -> per.all { id in it } }
            if (cand.isEmpty() && words.size > 1) cand = per.flatMap { it.keys }.distinct()
            cand.forEach { id -> score[id] = per.sumOf { (it[id] ?: 0f).toDouble() }.toFloat() / words.size }
        } else if (allowed != null) allowed!!.forEach { score[it] = 1f } else timeline.value.forEach { score[it.id] = 1f }
        val ids = score.keys.filter { allowed == null || it in allowed!! }.sortedByDescending { score[it] }.take(600)
        val vis = { p: Photo -> p.trashedAt == null && !p.locked }
        val photos = dao.byIds(ids).filter(vis).associateBy { it.id }; val exact = ids.mapNotNull { photos[it] }
        var related = emptyList<Photo>()
        if (words.isNotEmpty() && modelReady) try {
            val t = clip.embedText("a photo of " + words.joinToString(" ")); val seen = exact.map { it.id }.toSet()
            val g = ScanEngine.gen; val embs = embCache.takeIf { embGen == g } ?: dao.embeddings().map { it.photoId to Clip.fromBytes(it.vec) }.also { embCache = it; embGen = g }
            val top = embs.filter { it.first !in seen && (allowed == null || it.first in allowed!!) }.map { it.first to Clip.dot(t, it.second) }.filter { it.second > .24f }.sortedByDescending { it.second }.take(60).map { it.first }
            val ph = dao.byIds(top).filter(vis).associateBy { it.id }; related = top.mapNotNull { ph[it] }
        } catch (_: Throwable) {}
        SearchResult(exact, related, q)
    }
    suspend fun suggestions(): List<String> = dao.topValues(listOf("subject", "scene", "activity", "event", "animal", "food_type", "meta.place", "meta.year", "meta.month"))

    // ---------- smart grouping suggestions ----------
    var dismissedSet by mutableStateOf(setOf<String>())
    fun loadDismissed() = act { dismissedSet = dao.meta("dismissed")?.v?.split('\n')?.filter { it.isNotBlank() }?.toSet() ?: emptySet() }
    fun dismiss(key: String) = act { val n = dismissedSet + key; dao.putMeta(Meta("dismissed", n.joinToString("\n"))); dismissedSet = n }
    fun createAlbumFrom(title: String, ids: List<Long>, key: String) { newAlbum(title, ids); dismiss(key); status = "Album “$title” created" }

    suspend fun smartSuggestions(): List<Suggestion> = withContext(Dispatchers.Default) {
        val vis = timeline.value; if (vis.size < 6) return@withContext emptyList()
        val byId = vis.associateBy { it.id }; val dis = dismissedSet; val out = ArrayList<Suggestion>()
        // only albums the user made count as "already covered" (person albums mirror faces, not events)
        val manual = dao.albumsList().filter { it.personId == null }.map { it.id }.toSet()
        val inAlbums = dao.allAlbumPhotos().filter { it.albumId in manual }.groupBy { it.albumId }.values.map { l -> l.map { it.photoId }.toSet() }
        fun covered(ids: List<Long>) = inAlbums.any { a -> ids.count { it in a } >= ids.size * .7 }
        val cap = { x: String -> x.replaceFirstChar { it.uppercase() } }
        val shots = dao.idsWith("content_type", "screenshot").toSet() + dao.idsWith("style", "screenshot")
        val flat = shots + dao.idsWith("content_type", "document or receipt") + dao.idsWith("content_type", "map")
        val tags = dao.rowsOfKeys(listOf("meta.place", "event", "scene", "object")).groupBy { it.photoId }
        val dfmt = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()); val dshort = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()); val tfmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())

        // ---- A. events & trips: photos taken close together in time, named from what is in them and from the date
        val asc = vis.filter { it.id !in flat }.sortedBy { it.takenAt }; var cur = ArrayList<Photo>(); val events = ArrayList<Suggestion>()
        fun holiday(ts: Long): String? { val c = java.util.Calendar.getInstance().apply { timeInMillis = ts }; val m = c.get(java.util.Calendar.MONTH); val d = c.get(java.util.Calendar.DAY_OF_MONTH)
            return when { m == 11 && d in 24..26 -> "Christmas"; (m == 11 && d == 31) || (m == 0 && d == 1) -> "New Year"; m == 1 && d == 14 -> "Valentine's Day"; m == 0 && d == 26 -> "Republic Day"; m == 7 && d == 15 -> "Independence Day"; m == 9 && d == 31 -> "Halloween"; else -> null } }
        fun flush() { if (cur.size >= 6) { val ids = cur.map { it.id }; val key = "e:${cur.first().id}"; if (key !in dis && !covered(ids)) {
            val n = cur.size; val rs = cur.flatMap { tags[it.id] ?: emptyList() }
            fun cnt(k: String, pred: (String) -> Boolean = { true }) = rs.filter { it.key == k && pred(it.value) }.groupingBy { it.value }.eachCount()
            val place = cnt("meta.place") { !it.startsWith("near") }.maxByOrNull { it.value }?.takeIf { it.value >= n * .5 }
            val ev = cnt("event").maxByOrNull { it.value }?.takeIf { it.value >= n * .3 }; val sc = cnt("scene").maxByOrNull { it.value }?.takeIf { it.value >= n * .4 }; val ob = cnt("object")
            fun has(vararg w: String) = w.sumOf { ob[it] ?: 0 } >= n * .3
            val days = (cur.last().takenAt - cur.first().takenAt) / 86_400_000L
            val kind = when {
                ev?.key == "birthday party" || has("balloon", "birthday", "birthday cake", "cake") -> "Birthday party"
                ev?.key == "wedding" || has("wedding", "bride", "groom", "bridal") -> "Wedding"
                place != null && days >= 1 -> "Trip to ${cap(place.key)}"
                holiday(cur.first().takenAt) != null -> holiday(cur.first().takenAt)!!
                ev?.key == "graduation" -> "Graduation"; ev?.key == "festival" -> "Festival"; ev?.key == "concert" -> "Concert"; ev?.key == "holiday trip" -> "Holiday trip"
                ev != null && ev.key != "family gathering" -> cap(ev.key)
                has("beach", "sea", "sand", "ocean", "coast") -> "Beach day"
                has("food", "dish", "cuisine", "meal", "restaurant") -> "Food outing"
                ev != null -> "Family gathering"
                place != null -> "Day in ${cap(place.key)}"
                sc != null -> cap(sc.key)
                else -> "Photos" }
            val date = if (days >= 1) "${dshort.format(cur.first().takenAt)} – ${dfmt.format(cur.last().takenAt)}" else dfmt.format(cur.first().takenAt)
            val span = if (days < 1) " · ${tfmt.format(cur.first().takenAt)} – ${tfmt.format(cur.last().takenAt)}" else ""
            events += Suggestion(key, "album", "$kind · $date", "${pn(n)}$span", ids, cur[cur.size / 2]) } } }
        for (p in asc) { if (cur.isNotEmpty() && p.takenAt - cur.last().takenAt > 10 * 3_600_000L) { flush(); cur = ArrayList() }; cur.add(p) }; flush()
        out += events.sortedByDescending { it.ids.size }.take(10)

        // ---- B. theme albums (food, pets, sunsets...)
        suspend fun theme(key: String, title: String, sub: String, min: Int, find: suspend () -> List<Long>) { val ids = find().distinct().filter { it in byId && it !in shots }.sortedByDescending { byId[it]!!.takenAt }
            if (ids.size >= min && key !in dis && !covered(ids)) out += Suggestion(key, "album", title, "${pn(ids.size)} · $sub", ids, byId[ids.first()]) }
        theme("t:food", "Food", "meals, snacks and drinks", 8) { dao.idsWithKeys(listOf("food_type")) + dao.idsWith("subject", "food") }
        theme("t:pets", "Pets & animals", "cats, dogs, birds and more", 5) { dao.idsWithKeys(listOf("animal")) }
        theme("t:sunset", "Sunsets & skies", "golden hour and evening skies", 5) { dao.idsWith("subject", "sunset") + dao.idsWith("time_of_day", "sunset") }
        theme("t:selfie", "Selfies", "selfies and self-portraits", 6) { dao.idsWith("content_type", "selfie") + dao.idsWith("subject", "selfie") }
        theme("t:nature", "Nature & landscapes", "trees, flowers and views", 8) { dao.idsWith("subject", "landscape") + dao.idsWith("subject", "flower") + dao.idsWith("subject", "tree") }

        // ---- C. people photographed together
        val named = people.value.filter { it.name.isNotBlank() && !it.hidden }.associateBy { it.id }
        val together = HashMap<Pair<Long, Long>, MutableList<Long>>()
        for ((pid, l) in dao.facePersons().groupBy({ it.photoId }, { it.personId })) { if (pid !in byId) continue; val ps = l.distinct().filter { it in named }.sorted(); for (i in ps.indices) for (j in i + 1 until ps.size) together.getOrPut(ps[i] to ps[j]) { ArrayList() }.add(pid) }
        for ((pair, l) in together.entries.sortedByDescending { it.value.size }.take(4)) { if (l.size < 6) continue; val key = "p:${pair.first}-${pair.second}"; if (key in dis || covered(l)) continue
            out += Suggestion(key, "album", "${named[pair.first]!!.name} & ${named[pair.second]!!.name}", "${pn(l.size)} together", l, byId[l.first()]) }

        // ---- D. people who look like the same person (merge)
        val faces = dao.allFaces().filter { it.personId != null }; val sums = HashMap<Long, FloatArray>(); val cnt = HashMap<Long, Int>()
        for (f in faces) { val e = Clip.fromBytes(f.emb); val sm = sums.getOrPut(f.personId!!) { FloatArray(e.size) }; for (i in e.indices) sm[i] += e[i]; cnt[f.personId] = (cnt[f.personId] ?: 0) + 1 }
        val ppl = people.value.filter { !it.hidden && it.n >= 3 }.associateBy { it.id }; val pids = ppl.keys.filter { (cnt[it] ?: 0) >= 3 }
        val merges = ArrayList<Triple<Float, Long, Long>>()
        for (i in pids.indices) for (j in i + 1 until pids.size) { val a = sums[pids[i]]!!; val b = sums[pids[j]]!!; var dd = 0f; for (k in a.indices) dd += a[k] * b[k]; dd /= (cnt[pids[i]]!! * cnt[pids[j]]!!); if (dd >= .33f && dd < .52f) merges += Triple(dd, pids[i], pids[j]) }
        for ((_, a, b) in merges.sortedByDescending { it.first }.take(4)) { val key = "m:${minOf(a, b)}-${maxOf(a, b)}"; if (key in dis) continue
            val big = if (ppl[a]!!.n >= ppl[b]!!.n) a else b; val small = if (big == a) b else a; val pb = ppl[big]!!; val ps = ppl[small]!!
            out += Suggestion(key, "merge", "Same person?", "${pb.name.ifBlank { "Unnamed" }} (${pb.n}) and ${ps.name.ifBlank { "Unnamed" }} (${ps.n}) look alike", emptyList(), null, a = small, b = big, faceA = ps.coverFaceId, faceB = pb.coverFaceId) }

        // ---- E. naming + clean-up
        val unnamed = people.value.filter { !it.hidden && it.name.isBlank() && it.n >= 5 }
        if (unnamed.size >= 2 && "n:people" !in dis) out += Suggestion("n:people", "name", "Name ${unnamed.size} people", "They appear in 5+ photos each. Naming them creates an album for each.", emptyList(), null, faceA = unnamed[0].coverFaceId, faceB = unnamed[1].coverFaceId)
        val sh = shots.filter { it in byId }; if (sh.size >= 15 && "c:shots" !in dis) out += Suggestion("c:shots", "archive", "Archive ${sh.size} screenshots", "Move them out of your main timeline (still searchable)", sh, byId[sh.first()])
        val sharp = dao.numeric("look.sharpness").filter { it.s < 60 && it.photoId in byId && it.photoId !in flat }.map { it.photoId }
        if (sharp.size >= 10 && "c:blur" !in dis) out += Suggestion("c:blur", "review", "Review ${sharp.size} blurry photos", "Out of focus or shaky. Delete the ones you don't need.", sharp, byId[sharp.first()])
        out
    }
    fun mergeSuggestion(s: Suggestion) { mergePeople(s.a, s.b); dismiss(s.key) }

    // ---------- explore / utilities ----------
    suspend fun categories(): List<Category> = withContext(Dispatchers.IO) {
        suspend fun kv(vararg p: Pair<String, String>) = p.flatMap { dao.idsWith(it.first, it.second) }
        val vis = timeline.value.map { it.id }.toSet()
        listOf(
            Category("Screenshots", "📱", kv("content_type" to "screenshot", "style" to "screenshot")), Category("Documents", "📄", kv("content_type" to "document or receipt", "style" to "scanned document")),
            Category("Selfies", "🤳", kv("content_type" to "selfie", "subject" to "selfie", "style" to "selfie")), Category("People", "🧑", dao.idsWithKeys(listOf("faces.presence"))),
            Category("Food", "🍽️", dao.idsWithKeys(listOf("food_type")) + kv("subject" to "food")), Category("Animals", "🐾", dao.idsWithKeys(listOf("animal"))),
            Category("Nature", "🌿", kv("subject" to "landscape", "subject" to "tree", "subject" to "flower", "subject" to "sunset") + dao.idsWithKeys(listOf("natural_element"))),
            Category("Sunsets", "🌇", kv("subject" to "sunset", "time_of_day" to "sunset")), Category("Night", "🌙", kv("time_of_day" to "night")), Category("Beaches", "🏖️", kv("scene" to "beach")),
            Category("Vehicles", "🚗", dao.idsWithKeys(listOf("vehicle"))), Category("Events", "🎉", dao.idsWithKeys(listOf("event"))), Category("Text in photos", "🔤", dao.idsWithKeys(listOf("text.ocr"))),
            Category("Black & white", "⚫", kv("look.is_black_white" to "yes")),
        ).map { Category(it.name, it.icon, it.ids.distinct().filter { id -> id in vis }) }.filter { it.ids.isNotEmpty() }
    }
    suspend fun tool(kind: String): List<Photo> = withContext(Dispatchers.IO) {
        val vis = timeline.value; val byId = vis.associateBy { it.id }
        when (kind) {
            "blurry" -> dao.numeric("look.sharpness").filter { it.s < 60 }.mapNotNull { byId[it.photoId] }
            "dark" -> dao.numeric("look.brightness").filter { it.s < 45 || it.s > 215 }.mapNotNull { byId[it.photoId] }
            "large" -> vis.sortedByDescending { it.size }.take(60)
            "lowres" -> vis.filter { it.w * it.h < 500_000 }
            else -> emptyList()
        }
    }
    suspend fun memories(): List<Pair<String, List<Photo>>> = withContext(Dispatchers.IO) {
        val now = java.util.Calendar.getInstance(); val out = ArrayList<Pair<String, List<Photo>>>()
        val otd = timeline.value.filter { val c = java.util.Calendar.getInstance().apply { timeInMillis = it.takenAt }; c.get(java.util.Calendar.MONTH) == now.get(java.util.Calendar.MONTH) && Math.abs(c.get(java.util.Calendar.DAY_OF_MONTH) - now.get(java.util.Calendar.DAY_OF_MONTH)) <= 1 && c.get(java.util.Calendar.YEAR) < now.get(java.util.Calendar.YEAR) }
        otd.groupBy { java.util.Calendar.getInstance().apply { timeInMillis = it.takenAt }.get(java.util.Calendar.YEAR) }.forEach { (y, l) -> out += "On this day · ${now.get(java.util.Calendar.YEAR) - y} year(s) ago" to l }
        val byId = timeline.value.associateBy { it.id }
        val place = dao.idsWithKeys(listOf("meta.place")).let { _ -> dao.counts(listOf("meta.place")) }
        for (pl in place) { val ids = dao.idsWith("meta.place", pl.value).mapNotNull { byId[it] }.sortedBy { it.takenAt }; var cur = ArrayList<Photo>()
            fun flush() { if (cur.size >= 4) out += "Trip to ${pl.value.replaceFirstChar { it.uppercase() }} · ${java.text.SimpleDateFormat("MMM yyyy", java.util.Locale.getDefault()).format(cur[0].takenAt)}" to cur.reversed(); cur = ArrayList() }
            for (p in ids) { if (cur.isNotEmpty() && p.takenAt - cur.last().takenAt > 4 * 864e5) flush(); cur.add(p) }; flush() }
        val fav = timeline.value.filter { it.fav }; if (fav.size >= 3) out += "Your favorites" to fav
        out
    }
    suspend fun rows(id: Long) = dao.rows(id)
    suspend fun counts(keys: List<String>) = dao.counts(keys)
    suspend fun albumCovers(): Map<Long, Pair<Int, Photo?>> = withContext(Dispatchers.IO) { dao.albumCounts().associate { c -> c.albumId to (c.n to dao.byIds(dao.albumIds(c.albumId).take(1)).firstOrNull()) } }

    // ---------- actions ----------
    fun act(f: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) { f() }
    fun toggleFav(ids: List<Long>) = act { val ps = dao.byIds(ids); dao.setFav(ids, !ps.all { it.fav }) }
    fun archive(ids: List<Long>, v: Boolean = true) = act { dao.setArchived(ids, v) }
    fun trash(ids: List<Long>) = act { dao.setTrashed(ids, System.currentTimeMillis()) }
    fun restore(ids: List<Long>) = act { dao.setTrashed(ids, null) }
    fun lock(ids: List<Long>, v: Boolean = true) = act { dao.setLocked(ids, v) }
    fun setDescription(id: Long, d: String) = act { dao.setDescription(id, d); dao.clearKey(id, "caption"); if (d.isNotBlank()) dao.insertRows(listOf(CatalogRow(photoId = id, key = "caption", value = d.lowercase()))) }
    fun setDate(id: Long, t: Long) = act { dao.setTakenAt(id, t) }
    fun newAlbum(name: String, ids: List<Long> = emptyList()) = act { val a = dao.addAlbum(Album(name = name)); if (ids.isNotEmpty()) dao.addToAlbum(ids.map { AlbumPhoto(a, it, true) }) }
    fun addToAlbum(albumId: Long, ids: List<Long>) = act { ids.chunked(400).forEach { c -> dao.addToAlbum(c.map { AlbumPhoto(albumId, it, true) }) } }
    suspend fun albumMembers(albumId: Long) = dao.albumIds(albumId).toSet()
    fun removeFromAlbum(albumId: Long, ids: List<Long>) = act { dao.removeFromAlbum(albumId, ids) }
    fun renameAlbum(id: Long, n: String) = act { dao.renameAlbum(id, n) }
    fun deleteAlbum(id: Long) = act { dao.clearAlbum(id); dao.deleteAlbum(id) }
    fun albumPhotos(id: Long) = dao.albumPhotos(id)
    /** Permanently delete from the phone (Android shows its own confirmation). */
    fun deleteFromDevice(ids: List<Long>) { if (ids.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) { val uris = dao.byIds(ids).map { android.net.Uri.parse(it.uri) }
            deleteRequests.tryEmit(MediaStore.createDeleteRequest(getApplication<Application>().contentResolver, uris).intentSender to ids) } }
    fun deleted(ids: List<Long>) = act { dao.deletePhotos(ids); ids.forEach { dao.clearRows(it) } }
    // ---------- people (face groups) ----------
    suspend fun clusterFaces() = ScanEngine.clusterFaces(dao)
    suspend fun syncPersonAlbums() = ScanEngine.syncPersonAlbums(dao)
    fun renamePerson(id: Long, name: String) = act { val n = name.trim(); val other = dao.peopleList().firstOrNull { it.id != id && n.isNotEmpty() && it.name.equals(n, true) }
        if (other != null) { dao.moveFaces(id, other.id); dao.deletePerson(id) } else dao.renamePerson(id, n); syncPersonAlbums() }
    fun mergePeople(from: Long, into: Long) = act { dao.moveFaces(from, into); dao.deletePerson(from); syncPersonAlbums() }
    fun hidePerson(id: Long, h: Boolean) = act { dao.hidePerson(id, h); syncPersonAlbums() }
    fun nameFace(faceId: Long, name: String) = act { val n = name.trim(); if (n.isEmpty()) return@act
        val pid = dao.peopleList().firstOrNull { it.name.equals(n, true) }?.id ?: dao.addPerson(Person(name = n)); dao.assignFace(faceId, pid); dao.deleteEmptyPeople(); syncPersonAlbums() }
    /** Naming a face of an unnamed group names the whole group (all its photos at once); correcting a named face moves only that face. */
    fun nameFaceChip(c: FaceChip, name: String) { if (c.personId != null && c.name.isNullOrBlank()) renamePerson(c.personId, name) else nameFace(c.id, name) }
    suspend fun personPhotos(id: Long): List<Photo> = dao.byIds(dao.photoIdsOfPerson(id)).filter { it.trashedAt == null && !it.locked }.sortedByDescending { it.takenAt }
    suspend fun faceChips(photoId: Long) = dao.faceChips(photoId)
    suspend fun faceThumb(id: Long) = dao.faceThumb(id)
    fun context(): android.content.Context = getApplication()
    // ---------- update check ----------
    private val uprefs = app.getSharedPreferences("update", android.content.Context.MODE_PRIVATE)
    var autoUpdate by mutableStateOf(uprefs.getBoolean("auto", true)); var update by mutableStateOf<UpdateChecker.Info?>(null)
    fun toggleAutoUpdate(on: Boolean) { autoUpdate = on; uprefs.edit().putBoolean("auto", on).apply() }
    fun dismissUpdate() { update?.let { uprefs.edit().putString("dismissed", it.version).apply() }; update = null }
    fun checkUpdate(manual: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        if (!manual && (!autoUpdate || System.currentTimeMillis() - uprefs.getLong("last", 0) < 24 * 3600_000L)) return@launch
        val info = UpdateChecker.latest()
        if (info == null) { if (manual) toast("Couldn't check for updates. Are you online?"); return@launch }
        uprefs.edit().putLong("last", System.currentTimeMillis()).apply()
        val mine = UpdateChecker.current(getApplication())
        if (UpdateChecker.newer(info.version, mine)) { if (manual || uprefs.getString("dismissed", "") != info.version) update = info }
        else if (manual) toast("You're up to date (version $mine)")
    }
    fun toast(msg: String) { android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(getApplication(), msg, android.widget.Toast.LENGTH_LONG).show() } }
    /** Rebuild all face groups from scratch, then carry existing names over to the new groups that contain those same faces. */
    fun regroupFaces() = act {
        toast("Regrouping faces…"); status = "Regrouping faces…"
        val old = dao.peopleList().associateBy { it.id }; val allFaces = dao.allFaces()
        val faceName = allFaces.mapNotNull { f -> old[f.personId]?.takeIf { it.name.isNotBlank() }?.let { f.id to it.name } }.toMap(); val hiddenFaces = allFaces.filter { old[it.personId]?.hidden == true }.map { it.id }.toSet()
        allFaces.forEach { dao.assignFace(it.id, null) }; dao.deleteEmptyPeople(); clusterFaces()
        val taken = HashSet<String>(); var kept = 0
        for ((pid, fs) in dao.allFaces().filter { it.personId != null }.groupBy { it.personId!! }.entries.sortedByDescending { it.value.size }) {
            val votes = fs.mapNotNull { faceName[it.id] }.groupingBy { it }.eachCount(); val top = votes.maxByOrNull { it.value } ?: continue
            if (top.key !in taken && top.value * 2 >= votes.values.sum()) { dao.renamePerson(pid, top.key); taken += top.key; kept++ }
            if (fs.count { it.id in hiddenFaces } * 2 > fs.size) dao.hidePerson(pid, true) }
        syncPersonAlbums(); val n = dao.peopleList().size; status = "Faces regrouped"; toast("Done: $n groups, $kept names kept")
    }

    // PIN for the locked folder
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(("op:$s").toByteArray()).joinToString("") { "%02x".format(it) }
    suspend fun hasPin() = dao.meta("pin") != null
    suspend fun checkPin(p: String): Boolean { val m = dao.meta("pin"); return if (m == null) { dao.putMeta(Meta("pin", hash(p))); true } else (m.v == hash(p)) }
    fun uriOf(p: Photo): Uri = Uri.parse(p.uri)
}
