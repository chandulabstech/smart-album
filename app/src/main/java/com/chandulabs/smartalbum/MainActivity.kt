package com.chandulabs.smartalbum

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.SystemBarStyle
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.composed
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import android.content.Context
import androidx.compose.runtime.saveable.rememberSaveable
import java.text.SimpleDateFormat
import java.util.*

fun dur(ms: Long): String { val t = ms / 1000; return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t % 3600 / 60, t % 60) else "%d:%02d".format(t / 60, t % 60) }
/** "1 photo" / "5 photos" */
fun pn(n: Number): String = if (n.toInt() == 1) "1 photo" else "${n.toInt()} photos"
private val Blue = Color(0xFF0A84FF)
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val Inter = FontFamily(listOf(400, 500, 600, 700, 800).map { w -> Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) })
private val IosType = Typography().let { t -> Typography(
    displayLarge = t.displayLarge.copy(fontFamily = Inter), displayMedium = t.displayMedium.copy(fontFamily = Inter), displaySmall = t.displaySmall.copy(fontFamily = Inter),
    headlineLarge = t.headlineLarge.copy(fontFamily = Inter), headlineMedium = t.headlineMedium.copy(fontFamily = Inter), headlineSmall = t.headlineSmall.copy(fontFamily = Inter),
    titleLarge = t.titleLarge.copy(fontFamily = Inter), titleMedium = t.titleMedium.copy(fontFamily = Inter), titleSmall = t.titleSmall.copy(fontFamily = Inter),
    bodyLarge = t.bodyLarge.copy(fontFamily = Inter, letterSpacing = (-0.2).sp), bodyMedium = t.bodyMedium.copy(fontFamily = Inter, letterSpacing = (-0.1).sp), bodySmall = t.bodySmall.copy(fontFamily = Inter),
    labelLarge = t.labelLarge.copy(fontFamily = Inter), labelMedium = t.labelMedium.copy(fontFamily = Inter), labelSmall = t.labelSmall.copy(fontFamily = Inter)) }

object Appearance { var mode by mutableStateOf("dark") }
object Hap { var view: android.view.View? = null
    fun tick() { view?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    fun long() { view?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } }

/** Spring "squish" on press, like iOS controls. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressable(scaleTo: Float = .96f, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (down) scaleTo else 1f, spring(dampingRatio = .55f, stiffness = 600f), label = "press")
    this.graphicsLayer { scaleX = sc; scaleY = sc }.combinedClickable(interactionSource = src, indication = null, onLongClick = onLong, onClick = onClick)
}
/** Two-finger pinch changes the number of grid columns (single-finger scrolling is untouched). */
fun Modifier.pinchColumns(cols: Int, set: (Int) -> Unit): Modifier = composed {
    val cur by rememberUpdatedState(cols); val setter by rememberUpdatedState(set)
    pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); var acc = 1f
        do { val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.changes.size >= 2) { acc *= e.calculateZoom(); e.changes.forEach { it.consume() }
                if (acc > 1.3f && cur > 2) { setter(cur - 1); Hap.tick(); acc = 1f } else if (acc < .77f && cur < 7) { setter(cur + 1); Hap.tick(); acc = 1f } }
        } while (e.changes.any { it.pressed }) } }
}
private val darkScheme = darkColorScheme(primary = Blue, onPrimary = Color.White, background = Color(0xFF000000), surface = Color(0xFF1C1C1E), surfaceVariant = Color(0xFF2C2C2E), onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Color(0xFF8E8E93), outlineVariant = Color(0xFF38383A), secondaryContainer = Color(0xFF2C2C2E), surfaceContainer = Color(0xFF1C1C1E), surfaceContainerHigh = Color(0xFF2C2C2E))
private val lightScheme = lightColorScheme(primary = Color(0xFF007AFF), onPrimary = Color.White, background = Color(0xFFF2F2F7), surface = Color.White, surfaceVariant = Color(0xFFE9E9EE), onBackground = Color.Black, onSurface = Color.Black, onSurfaceVariant = Color(0xFF6C6C70), outlineVariant = Color(0xFFD1D1D6), secondaryContainer = Color(0xFFE9E9EE), surfaceContainer = Color.White, surfaceContainerHigh = Color.White)
private val IosShapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp))
private val Sub2: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable fun LargeTitle(title: String, subtitle: String = "", actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) { Text(title, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp); if (subtitle.isNotEmpty()) Text(subtitle, fontSize = 13.sp, color = Sub2) }
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}
@Composable fun SectionTitle(text: String, action: String = "", onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
        if (action.isNotEmpty()) TextButton(onAction, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(action, fontSize = 15.sp) }
    }
}

/** A pushed screen: a titled list of photos (album, category, tool result, favorites…). */
class Sub(val title: String, val flow: kotlinx.coroutines.flow.Flow<List<Photo>>? = null, val loader: (suspend () -> List<Photo>)? = null, val albumId: Long? = null, val mode: String = "", val personId: Long? = null, val auto: Boolean = false)

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ui", MODE_PRIVATE); Appearance.mode = prefs.getString("mode", "dark") ?: "dark"
        setContent { val sysDark = androidx.compose.foundation.isSystemInDarkTheme(); val isDark = when (Appearance.mode) { "dark" -> true; "light" -> false; else -> sysDark }
            DisposableEffect(isDark) { val t = android.graphics.Color.TRANSPARENT; enableEdgeToEdge(statusBarStyle = if (isDark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t), navigationBarStyle = if (isDark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)); onDispose { } }
            MaterialTheme(colorScheme = if (isDark) darkScheme else lightScheme, shapes = IosShapes, typography = IosType) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Root(vm) } } }
    }
}

@Composable
fun Root(vm: AppViewModel) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(false) }
    val perms = remember { if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> granted = r.entries.any { it.key != Manifest.permission.ACCESS_MEDIA_LOCATION && it.value }; if (granted) { vm.importGallery(); vm.prepareModel() } }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) { permLauncher.launch(perms); if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    LaunchedEffect(Unit) { vm.checkUpdate(false) }
    vm.update?.let { u -> AlertDialog({ vm.dismissUpdate() }, title = { Text("Update available") },
        text = { Text("Smart Album ${u.version} is available. You have ${UpdateChecker.current(ctx)}.\n\n" + u.notes.take(300) + "\n\nDownload the new file and open it to update. Your photos, names and albums are kept.") },
        confirmButton = { TextButton({ try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u.url))) } catch (_: Exception) {}; vm.dismissUpdate() }) { Text("Download", fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton({ vm.dismissUpdate() }) { Text("Later") } }) }
    val delLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }
    var pendingIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    val delResult = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) vm.deleted(pendingIds) }
    LaunchedEffect(Unit) { vm.deleteRequests.collect { (sender, ids) -> pendingIds = ids; delResult.launch(androidx.activity.result.IntentSenderRequest.Builder(sender).build()) } }

    var tab by remember { mutableStateOf(0) }
    val stack = remember { mutableStateListOf<Sub>() }
    var viewer by remember { mutableStateOf<Pair<List<Photo>, Int>?>(null) }
    // the Locked folder closes itself as soon as the app goes to the background
    val lifeOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifeOwner) { val ob = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && stack.any { it.mode == "locked" }) { viewer = null; val i = stack.indexOfFirst { it.mode == "locked" }; repeat(stack.size - i) { stack.removeLast() } } }
        lifeOwner.lifecycle.addObserver(ob); onDispose { lifeOwner.lifecycle.removeObserver(ob) } }
    BackHandler(viewer != null || stack.isNotEmpty()) { if (viewer != null) viewer = null else stack.removeLast() }

    val view = androidx.compose.ui.platform.LocalView.current; SideEffect { Hap.view = view }
    var held by remember { mutableStateOf(viewer) }; if (viewer != null) held = viewer
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScanBar(vm, granted) { permLauncher.launch(perms) }
            if (vm.folderDialog) FolderPicker(vm)
            val pendAll by vm.pendingAll.collectAsState(); var askedFolders by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(pendAll, granted) { if (granted && pendAll > 0 && !vm.scopeState.chosen && !askedFolders) { askedFolders = true; vm.folderDialog = true } }
            Box(Modifier.weight(1f)) {
                AnimatedContent(targetState = Triple(tab, stack.size, stack.lastOrNull()), contentKey = { it }, label = "nav", transitionSpec = {
                    val ease = CubicBezierEasing(.2f, .8f, .2f, 1f)
                    if (targetState.second > initialState.second) (slideInHorizontally(tween(380, easing = ease)) { it } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(380, easing = ease)) { -it / 4 } + fadeOut(tween(300)))
                    else if (targetState.second < initialState.second) (slideInHorizontally(tween(380, easing = ease)) { -it / 4 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(380, easing = ease)) { it } + fadeOut(tween(300)))
                    else fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }) { (t, _, sub) ->
                    if (sub != null) SubScreen(vm, sub, { stack.removeLast() }, { stack.add(it) }) { l, i -> viewer = l to i }
                    else when (t) {
                        0 -> PhotosTab(vm, { stack.add(it) }) { l, i -> viewer = l to i }
                        1 -> SearchTab(vm) { l, i -> viewer = l to i }
                        2 -> AlbumsTab(vm) { stack.add(it) }
                        3 -> ExploreTab(vm, { stack.add(it) })
                        else -> LibraryTab(vm, { stack.add(it) })
                    }
                }
            }
        }
        FloatingTabBar(tab, stack.isEmpty(), { tab = it; stack.clear() }, Modifier.align(Alignment.BottomCenter))
        AnimatedVisibility(viewer != null, enter = fadeIn(tween(220)) + scaleIn(tween(300, easing = CubicBezierEasing(.2f, .8f, .2f, 1f)), initialScale = .9f), exit = fadeOut(tween(180)) + scaleOut(tween(220), targetScale = .94f)) {
            held?.let { (list, idx) -> Viewer(vm, list, idx) { viewer = null } }
        }
    }
}

@Composable
fun FloatingTabBar(tab: Int, active: Boolean, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val items = listOf(Triple("Photos", Icons.Filled.PhotoLibrary to Icons.Outlined.PhotoLibrary, 0), Triple("Search", Icons.Filled.Search to Icons.Outlined.Search, 1), Triple("Albums", Icons.Filled.Collections to Icons.Outlined.Collections, 2), Triple("Explore", Icons.Filled.Explore to Icons.Outlined.Explore, 3), Triple("Library", Icons.Filled.Folder to Icons.Outlined.Folder, 4))
    Surface(modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 6.dp), shape = RoundedCornerShape(34.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .93f), shadowElevation = 18.dp, border = androidx.compose.foundation.BorderStroke(.5.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(6.dp)) {
            items.forEach { (n, ic, i) -> val sel = tab == i && active
                val bg by animateColorAsState(if (sel) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, tween(220), label = "bg"); val tint by animateColorAsState(if (sel) Blue else Sub2, tween(220), label = "tint")
                Column(Modifier.weight(1f).clip(RoundedCornerShape(28.dp)).background(bg).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { if (!sel) Hap.tick(); onSelect(i) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (sel) ic.first else ic.second, n, tint = tint, modifier = Modifier.size(24.dp)); Text(n, fontSize = 10.sp, color = tint, fontWeight = FontWeight.Medium) }
            }
        }
    }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = .93f), shadowElevation = 12.dp, border = androidx.compose.foundation.BorderStroke(.5.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(4.dp)) { options.forEachIndexed { i, o -> val sel = i == selected
            val bg by animateColorAsState(if (sel) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, tween(200), label = "seg")
            Text(o, Modifier.clip(CircleShape).background(bg).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { if (!sel) Hap.tick(); onSelect(i) }.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium, color = if (sel) MaterialTheme.colorScheme.onSurface else Sub2) } }
    }
}

// ---------------- scan progress bar ----------------
@Composable
fun ModelCard(vm: AppViewModel) {
    val p = vm.modelDownload; val err = vm.modelError
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(if (err != null) "AI models could not be downloaded" else "Getting the AI ready", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(if (err != null) err else "One-time download of about ${com.chandulabs.smartalbum.ml.ModelStore.totalBytes / 1_048_576} MB. After this the app works fully offline. Wi-Fi recommended.", fontSize = 12.sp, color = Sub2, modifier = Modifier.padding(top = 2.dp))
            if (p != null) { LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(5.dp).clip(RoundedCornerShape(3.dp)), trackColor = MaterialTheme.colorScheme.surfaceVariant)
                Text("${(p * 100).toInt()}%  ·  " + (if (vm.etaText.isNotEmpty()) "${vm.etaText}  ·  " else "") + vm.status, fontSize = 12.sp, color = Sub2, modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (err != null) Button({ vm.prepareModel() }, Modifier.padding(top = 10.dp), shape = RoundedCornerShape(50)) { Text("Try again") }
        }
    }
}

/** Lets the user pick which gallery folders Smart Album analyses. */
@Composable
fun FolderPicker(vm: AppViewModel) {
    val folders by vm.folders.collectAsState(); val sc = vm.scopeState
    val sel = remember { mutableStateListOf<String>().also { l -> l.addAll(if (sc.chosen) (if (sc.all) vm.folders.value.map { it.name } else sc.folders) else emptyList()) } }
    AlertDialog(onDismissRequest = { vm.folderDialog = false }, title = { Text("Which folders should Smart Album analyse?") },
        text = { Column { Text("Only photos in the folders you tick are analysed. You can change this later in the Library tab.", fontSize = 13.sp, color = Sub2)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ sel.clear(); sel.addAll(folders.map { it.name }) }) { Text("Select all") }; TextButton({ sel.clear() }) { Text("Select none") } }
            LazyColumn(Modifier.heightIn(max = 340.dp)) { items(folders, key = { it.name }) { f ->
                Row(Modifier.fillMaxWidth().clickable { if (f.name in sel) sel.remove(f.name) else sel.add(f.name) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.name in sel, { if (it) sel.add(f.name) else sel.remove(f.name) }); Column(Modifier.weight(1f)) { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(pn(f.n), fontSize = 12.sp, color = Sub2) } } } } } },
        confirmButton = { TextButton({ vm.setScope(sel.size == folders.size, sel.toSet()) }, enabled = sel.isNotEmpty()) { Text("Analyse selected") } },
        dismissButton = { TextButton({ vm.folderDialog = false }) { Text("Not now") } })
}

@Composable
fun ScanBar(vm: AppViewModel, granted: Boolean, askPerm: () -> Unit) {
    val pending by vm.pending.collectAsState(); val p = vm.progress
    if (granted && (vm.modelDownload != null || vm.modelError != null)) { ModelCard(vm); return }
    val pendingAll by vm.pendingAll.collectAsState()
    if (granted && !vm.scopeState.chosen && pendingAll > 0 && !vm.scanning) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Choose what to analyse", fontWeight = FontWeight.SemiBold, fontSize = 14.sp); Text("${pn(pendingAll)} found · pick the folders you want", fontSize = 12.sp, color = Sub2) }
                Button(onClick = { vm.folderDialog = true }, shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) { Text("Choose") } } }
        return }
    if (granted && !vm.scanning && pending == 0) return
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (!granted) "Gallery access needed" else if (vm.scanning) "Analysing your photos" else "${pn(pending)} to analyse", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(if (p != null) "${(p * 100).toInt()}%" + (if (vm.etaText.isNotEmpty()) " · ${vm.etaText}" else "") + " · ${vm.status}" else vm.status, fontSize = 12.sp, color = Sub2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!granted) TextButton(onClick = askPerm) { Text("Allow") }
                else if (vm.scanning) TextButton(onClick = { vm.stopScan() }) { Text("Pause") }
                else Button(onClick = { vm.startScan() }, shape = RoundedCornerShape(50), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) { Text("Analyse") }
            }
            if (vm.scanning) { val m = Modifier.fillMaxWidth().padding(end = 8.dp, top = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                if (p != null) LinearProgressIndicator(progress = { p }, modifier = m, trackColor = MaterialTheme.colorScheme.surfaceVariant) else LinearProgressIndicator(modifier = m, trackColor = MaterialTheme.colorScheme.surfaceVariant) }
        }
    }
}

// ---------------- photo grid (timeline) ----------------
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoGrid(vm: AppViewModel, photos: List<Photo>, sel: SnapshotStateList<Long>, cols: Int, grouped: Boolean, onOpen: (List<Photo>, Int) -> Unit, onCols: ((Int) -> Unit)? = null) {
    val fmt = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()) }
    val groups = remember(photos, grouped) { if (grouped) photos.groupBy { fmt.format(it.takenAt) } else mapOf("" to photos) }
    val index = remember(photos) { photos.withIndex().associate { it.value.id to it.index } }
    LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize().then(if (onCols != null) Modifier.pinchColumns(cols, onCols) else Modifier), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp), contentPadding = PaddingValues(bottom = 170.dp)) {
        groups.forEach { (day, list) ->
            if (day.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "h$day") { Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 6.dp)) { Text(day, fontWeight = FontWeight.Bold, fontSize = 17.sp); Text("${pn(list.size)}", fontSize = 12.sp, color = Sub2) } }
            items(list, key = { it.id }) { p ->
                val picked = p.id in sel
                Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surface).combinedClickable(
                    onClick = { if (sel.isNotEmpty()) { if (picked) sel.remove(p.id) else sel.add(p.id) } else onOpen(photos, index[p.id] ?: 0) },
                    onLongClick = { Hap.long(); if (picked) sel.remove(p.id) else sel.add(p.id) })) {
                    AsyncImage(ImageRequest.Builder(LocalContext.current).data(p.uri).size(300).crossfade(true).build(), null, Modifier.fillMaxSize().then(if (picked) Modifier.padding(8.dp).clip(RoundedCornerShape(6.dp)) else Modifier), contentScale = ContentScale.Crop)
                    TileBadges(p, picked, sel.isNotEmpty(), Modifier.matchParentSize())
                }
            }
        }
    }
}

@Composable fun TileBadges(p: Photo, picked: Boolean, selecting: Boolean, m: Modifier) {
    Box(m) {
        if (p.isVideo) Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(12.dp)); Text(dur(p.duration), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium) } }
        if (p.fav && !selecting) Icon(Icons.Filled.Favorite, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(14.dp))
        if (selecting) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(if (picked) Blue else Color(0x33000000)).border(1.5.dp, Color.White, CircleShape), Alignment.Center) { if (picked) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
    }
}

@Composable
fun SelectionBar(vm: AppViewModel, sel: SnapshotStateList<Long>, inTrash: Boolean = false, albumId: Long? = null, onNeedPin: () -> Unit = {}, allIds: List<Long> = emptyList()) {
    if (sel.isEmpty()) return
    var showAlbums by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ sel.clear() }) { Text("Done", fontWeight = FontWeight.SemiBold) }
            Text("${sel.size} selected", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(end = 10.dp))
            if (allIds.isNotEmpty()) { val everything = allIds.all { it in sel }
                BarBtn(Icons.Filled.SelectAll, if (everything) "Deselect all" else "Select all (${allIds.size})") { if (everything) sel.clear() else { sel.clear(); sel.addAll(allIds) } } }
            if (inTrash) {
                BarBtn(Icons.Filled.Restore, "Restore") { vm.restore(sel.toList()); sel.clear() }
                BarBtn(Icons.Filled.DeleteForever, "Delete") { vm.deleteFromDevice(sel.toList()); sel.clear() }
            } else {
                val ctxS = LocalContext.current
                BarBtn(Icons.Filled.Share, "Share") { val us = vm.timeline.value.filter { it.id in sel }.map { android.net.Uri.parse(it.uri) }; if (us.isNotEmpty()) { val i = android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply { type = "*/*"; putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, ArrayList(us)); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }; ctxS.startActivity(android.content.Intent.createChooser(i, "Share ${pn(us.size)}")) } }
                BarBtn(Icons.Filled.Star, "Favorite") { vm.toggleFav(sel.toList()); sel.clear() }
                BarBtn(Icons.Filled.PhotoAlbum, "Album") { showAlbums = true }
                BarBtn(Icons.Filled.Archive, "Archive") { vm.archive(sel.toList()); sel.clear() }
                BarBtn(Icons.Filled.Lock, "Lock") { onNeedPin(); }
                if (albumId != null) BarBtn(Icons.Filled.RemoveCircle, "Remove") { vm.removeFromAlbum(albumId, sel.toList()); sel.clear() }
                BarBtn(Icons.Filled.Delete, "Trash") { vm.trash(sel.toList()); sel.clear() }
            }
        }
    }
    if (showAlbums) AlbumPicker(vm, { showAlbums = false }) { id -> if (id == null) { } ; vm.addToAlbum(id!!, sel.toList()); sel.clear(); showAlbums = false }
}
@Composable fun BarBtn(ic: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) = Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(ic, null, Modifier.size(22.dp), tint = Blue); Text(label, fontSize = 10.sp, color = Blue, maxLines = 1) }

@Composable
fun AlbumPicker(vm: AppViewModel, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    val albums by vm.albums.collectAsState(); var newName by remember { mutableStateOf("") }; val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = onDismiss, confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("Cancel") } }, title = { Text("Add to album") }, text = {
        Column { LazyColumn(Modifier.heightIn(max = 240.dp)) { items(albums) { a -> TextButton({ onPick(a.id) }, Modifier.fillMaxWidth()) { Text(a.name, Modifier.fillMaxWidth()) } } }
            OutlinedTextField(newName, { newName = it }, label = { Text("New album name") }, singleLine = true, trailingIcon = { IconButton(onClick = { if (newName.isNotBlank()) { vm.act { val id = vm.dao.addAlbum(Album(name = newName.trim())); scope.launch { onPick(id) } } } }) { Icon(Icons.Filled.Add, null) } }) } })
}

/** Full-screen passcode entry in the style of the iOS lock screen: dots, number pad, shake on a wrong PIN. */
@Composable
fun PinDialog(vm: AppViewModel, onDismiss: () -> Unit, onOk: () -> Unit) {
    var pin by remember { mutableStateOf("") }; var first by remember { mutableStateOf<String?>(null) }; var hasPin by remember { mutableStateOf<Boolean?>(null) }
    var msg by remember { mutableStateOf("") }; val scope = rememberCoroutineScope(); val shake = remember { Animatable(0f) }
    LaunchedEffect(Unit) { hasPin = vm.hasPin() }
    fun fail(m: String) { msg = m; pin = ""; Hap.long(); scope.launch { for (x in listOf(-16f, 16f, -11f, 11f, -6f, 6f, 0f)) shake.animateTo(x, tween(45)) } }
    fun submit() { if (pin.length < 4) return
        when (hasPin) {
            true -> scope.launch { if (vm.checkPin(pin)) onOk() else fail("Wrong PIN. Try again.") }
            false -> if (first == null) { first = pin; pin = ""; msg = "" } else if (first == pin) scope.launch { vm.checkPin(pin); onOk() } else { first = null; fail("The PINs didn't match. Start again.") }
            null -> {} } }
    fun press(d: String) { if (pin.length >= 8 || hasPin == null) return; Hap.tick(); pin += d; msg = ""
        // an existing PIN unlocks the moment it is right, no OK needed
        if (hasPin == true && pin.length >= 4) { val t = pin; scope.launch { if (vm.checkPin(t)) onOk() } } }
    val title = when { hasPin == null -> ""; hasPin == true -> "Enter PIN"; first == null -> "Create a PIN"; else -> "Confirm your PIN" }
    val sub = when { msg.isNotEmpty() -> msg; hasPin == true -> "Locked folder"; hasPin == false && first == null -> "Choose at least 4 digits to protect your private photos"; hasPin == false -> "Enter the same PIN again"; else -> "" }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xFF30B0C7).copy(alpha = .16f)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Lock, null, tint = Color(0xFF30B0C7), modifier = Modifier.size(30.dp)) }
                Spacer(Modifier.height(18.dp)); Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(sub, fontSize = 14.sp, color = if (msg.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp).heightIn(min = 40.dp))
                Spacer(Modifier.height(14.dp))
                Row(Modifier.offset(x = shake.value.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { repeat(maxOf(4, pin.length)) { i ->
                    Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < pin.length) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .18f))) } }
                Spacer(Modifier.height(30.dp))
                @Composable fun Key(content: @Composable () -> Unit, enabled: Boolean = true, fill: Boolean = true, onClick: () -> Unit) {
                    Box(Modifier.size(76.dp).clip(CircleShape).background(if (fill && enabled) MaterialTheme.colorScheme.onSurface.copy(alpha = .09f) else Color.Transparent).then(if (enabled) Modifier.pressable(.9f, onClick = onClick) else Modifier), contentAlignment = Alignment.Center) { if (enabled) content() } }
                for (row in listOf("123", "456", "789")) { Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { for (c in row) Key({ Text(c.toString(), fontSize = 30.sp, fontWeight = FontWeight.Light) }) { press(c.toString()) } }; Spacer(Modifier.height(16.dp)) }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Key({ Text("Cancel", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }, fill = false, onClick = onDismiss)
                    Key({ Text("0", fontSize = 30.sp, fontWeight = FontWeight.Light) }) { press("0") }
                    Key({ Icon(Icons.Filled.Backspace, "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant) }, enabled = pin.isNotEmpty(), fill = false) { Hap.tick(); pin = pin.dropLast(1) } }
                Spacer(Modifier.height(24.dp))
                if (hasPin == false || pin.length >= 4) Button(onClick = { submit() }, enabled = pin.length >= 4, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text(when { hasPin == true -> "Unlock"; first == null -> "Continue"; else -> "Create PIN" }, fontWeight = FontWeight.SemiBold) }
            } } }
}

// ---------------- tabs ----------------
@Composable
fun PhotosTab(vm: AppViewModel, push: (Sub) -> Unit, onOpen: (List<Photo>, Int) -> Unit) {
    val photos by vm.timeline.collectAsState(); val sel = remember { mutableStateListOf<Long>() }; var cols by rememberSaveable { mutableStateOf(3) }; var pin by remember { mutableStateOf(false) }; var mode by rememberSaveable { mutableStateOf(2) }
    val range = remember(photos) { if (photos.isEmpty()) "" else { val f = SimpleDateFormat("MMM yyyy", Locale.getDefault()); val lo = f.format(photos.minOf { it.takenAt }); val hi = f.format(photos.maxOf { it.takenAt }); if (lo == hi) hi else "$lo – $hi" } }
    Box(Modifier.fillMaxSize()) {
        Column {
            if (sel.isEmpty()) LargeTitle(listOf("Years", "Months", "Days", "All Photos")[mode], if (photos.isEmpty()) "" else "$range  ·  ${pn(photos.size)}")
            SelectionBar(vm, sel, onNeedPin = { pin = true }, allIds = photos.map { it.id })
            if (photos.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No photos indexed yet.\nAllow gallery access, then tap “Analyse”.", color = Sub2, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            else when (mode) {
                0 -> PeriodList(photos, true, push)
                1 -> PeriodList(photos, false, push)
                2 -> PhotoGrid(vm, photos, sel, cols, true, onOpen, { cols = it })
                else -> PhotoGrid(vm, photos, sel, cols, false, onOpen, { cols = it })
            }
        }
        if (photos.isNotEmpty() && sel.isEmpty()) Segmented(listOf("Years", "Months", "Days", "All"), mode, { mode = it }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 92.dp))
    }
    if (pin) PinDialog(vm, { pin = false }) { vm.lock(sel.toList()); sel.clear(); pin = false }
}

@Composable
fun PeriodList(photos: List<Photo>, years: Boolean, push: (Sub) -> Unit) {
    val groups = remember(photos, years) { val k = SimpleDateFormat(if (years) "yyyy" else "yyyy-MM", Locale.getDefault()); photos.sortedByDescending { it.takenAt }.groupBy { k.format(it.takenAt) }.entries.toList() }
    LazyColumn(contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 170.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items(groups, key = { it.key }) { (k, l) ->
            val cover = l.firstOrNull { it.fav } ?: l[l.size / 2]
            val title = if (years) k else SimpleDateFormat("MMMM", Locale.getDefault()).format(l.first().takenAt); val sub = (if (years) "" else SimpleDateFormat("yyyy", Locale.getDefault()).format(l.first().takenAt) + "  ·  ") + "${pn(l.size)}"
            Box(Modifier.fillMaxWidth().aspectRatio(if (years) 1.2f else 1.55f).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface).pressable(.97f) { push(Sub(if (years) k else "$title ${sub.substringBefore("  ")}", loader = { l })) }) {
                AsyncImage(ImageRequest.Builder(LocalContext.current).data(cover.uri).size(900).crossfade(true).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
                Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) { Text(title, color = Color.White, fontSize = if (years) 40.sp else 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp); Text(sub, color = Color(0xCCFFFFFF), fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
}

@Composable
fun SearchTab(vm: AppViewModel, onOpen: (List<Photo>, Int) -> Unit) {
    var q by remember { mutableStateOf("") }; var res by remember { mutableStateOf<SearchResult?>(null) }; var sug by remember { mutableStateOf<List<String>>(emptyList()) }; val scope = rememberCoroutineScope(); val sel = remember { mutableStateListOf<Long>() }
    LaunchedEffect(Unit) { sug = vm.suggestions() }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun run() { job?.cancel(); val cur = q; job = scope.launch { kotlinx.coroutines.delay(250); res = if (cur.isBlank()) null else vm.search(cur) } }
    Column {
        LargeTitle("Search")
        TextField(q, { q = it; run() }, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), placeholder = { Text("Photos, people, places, text…", color = Sub2) }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null, tint = Sub2) },
            trailingIcon = { if (q.isNotEmpty()) IconButton({ q = ""; res = null }) { Icon(Icons.Filled.Cancel, null, tint = Sub2) } }, shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = Blue), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { run() }))
        val r = res
        if (r == null) FlowRowChips(sug) { q = it; run() }
        else { SelectionBar(vm, sel, allIds = r.exact.map { it.id })
            if (r.exact.isEmpty() && r.related.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Nothing found for “${r.label}”", color = Sub2) }
            else { val all = r.exact + r.related
                LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp), contentPadding = PaddingValues(bottom = 130.dp)) {
                    item(span = { GridItemSpan(maxLineSpan) }) { Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text("${r.exact.size} match${if (r.exact.size == 1) "" else "es"}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        if (r.exact.isNotEmpty()) TextButton({ val all = r.exact.map { it.id }; if (all.all { it in sel }) sel.clear() else { sel.clear(); sel.addAll(all) } }) { Icon(Icons.Filled.SelectAll, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(if (r.exact.all { it.id in sel }) "Deselect all" else "Select all") } } }
                    items(r.exact, key = { "e${it.id}" }) { p -> Thumb(p, sel) { onOpen(all, all.indexOf(p)) } }
                    if (r.related.isNotEmpty()) { item(span = { GridItemSpan(maxLineSpan) }) { Text("Also looks related (AI similarity)", Modifier.padding(12.dp), fontWeight = FontWeight.SemiBold, color = Sub2) }
                        items(r.related, key = { "r${it.id}" }) { p -> Thumb(p, sel) { onOpen(all, all.indexOf(p)) } } }
                } }
        }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Thumb(p: Photo, sel: SnapshotStateList<Long>, onClick: () -> Unit) {
    val picked = p.id in sel
    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surface).combinedClickable(onClick = { if (sel.isNotEmpty()) { if (picked) sel.remove(p.id) else sel.add(p.id) } else onClick() }, onLongClick = { Hap.long(); if (picked) sel.remove(p.id) else sel.add(p.id) })) {
        AsyncImage(ImageRequest.Builder(LocalContext.current).data(p.uri).size(300).crossfade(true).build(), null, Modifier.fillMaxSize().then(if (picked) Modifier.padding(8.dp).clip(RoundedCornerShape(6.dp)) else Modifier), contentScale = ContentScale.Crop)
        TileBadges(p, picked, sel.isNotEmpty(), Modifier.matchParentSize())
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun FlowRowChips(items: List<String>, onClick: (String) -> Unit) = Column { if (items.isNotEmpty()) Text("Try searching for", Modifier.padding(start = 18.dp, top = 12.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Sub2)
    FlowRow(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items.forEach { t -> Text(t, Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface).clickable { onClick(t) }.padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 14.sp) } } }

@Composable
fun AlbumsTab(vm: AppViewModel, push: (Sub) -> Unit) {
    val albums by vm.albums.collectAsState(); var covers by remember { mutableStateOf<Map<Long, Pair<Int, Photo?>>>(emptyMap()) }; var dlg by remember { mutableStateOf(false) }; var name by remember { mutableStateOf("") }
    val links by vm.albumLinks.collectAsState(); LaunchedEffect(albums, links) { covers = vm.albumCovers() }
    val folders by vm.folders.collectAsState(); val vids by vm.videos.collectAsState()
    Column { LargeTitle("Albums", "${albums.size + folders.size} albums") { IconButton({ dlg = true }) { Icon(Icons.Filled.Add, "New album", tint = Blue, modifier = Modifier.size(28.dp)) } }
        LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 130.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (albums.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("My albums") }
            items(albums, key = { "a${it.id}" }) { a -> val c = covers[a.id]
                Column(Modifier.pressable { push(Sub(a.name, flow = vm.albumPhotos(a.id), albumId = a.id, auto = a.personId != null)) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) { if (c?.second != null) AsyncImage(ImageRequest.Builder(LocalContext.current).data(c.second!!.uri).size(500).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Filled.PhotoAlbum, null, tint = Sub2, modifier = Modifier.size(40.dp)) }
                    Text(a.name, Modifier.padding(start = 2.dp, top = 6.dp), fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${c?.first ?: 0}" + (if (a.personId != null) " · Person" else ""), Modifier.padding(start = 2.dp), fontSize = 13.sp, color = Sub2) } }
            if (vids.isNotEmpty()) { item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Media types") }
                item { Column(Modifier.pressable { push(Sub("Videos", flow = vm.videos)) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) { AsyncImage(ImageRequest.Builder(LocalContext.current).data(vids.first().uri).size(500).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Icon(Icons.Filled.Videocam, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).size(22.dp)) }
                    Text("Videos", Modifier.padding(start = 2.dp, top = 6.dp), fontWeight = FontWeight.Medium, fontSize = 15.sp); Text("${vids.size}", Modifier.padding(start = 2.dp), fontSize = 13.sp, color = Sub2) } } }
            if (folders.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Column { SectionTitle("On this device"); Text("Camera, WhatsApp, Instagram, Screenshots and every other folder on your phone.", fontSize = 13.sp, color = Sub2) } }
            items(folders, key = { "f${it.name}" }) { fo ->
                Column(Modifier.pressable { push(Sub(fo.name, flow = vm.dao.inFolder(fo.name))) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) { AsyncImage(ImageRequest.Builder(LocalContext.current).data(fo.coverUri).size(500).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text(fo.name, Modifier.padding(start = 2.dp, top = 6.dp), fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${fo.n}", Modifier.padding(start = 2.dp), fontSize = 13.sp, color = Sub2) } }
        } }
    if (dlg) AlertDialog({ dlg = false }, title = { Text("New album") }, text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton({ if (name.isNotBlank()) vm.newAlbum(name.trim()); name = ""; dlg = false }) { Text("Create") } }, dismissButton = { TextButton({ dlg = false }) { Text("Cancel") } })
}

@Composable
fun ExploreTab(vm: AppViewModel, push: (Sub) -> Unit) {
    var cats by remember { mutableStateOf<List<Category>>(emptyList()) }; var mems by remember { mutableStateOf<List<Pair<String, List<Photo>>>>(emptyList()) }; val photos by vm.timeline.collectAsState(); val catalog by vm.catalogSize.collectAsState()
    LaunchedEffect(catalog, photos.size) { cats = vm.categories(); mems = vm.memories() }
    var sugg by remember { mutableStateOf<List<Suggestion>>(emptyList()) }; val links by vm.albumLinks.collectAsState(); val pplNow by vm.people.collectAsState()
    LaunchedEffect(Unit) { vm.loadDismissed() }
    LaunchedEffect(catalog, photos.size, links, pplNow, vm.dismissedSet) { sugg = vm.smartSuggestions() }
    val byId = remember(photos) { photos.associateBy { it.id } }
    val people by vm.people.collectAsState(); var namingPerson by remember { mutableStateOf<PersonRow?>(null) }
    namingPerson?.let { p -> NameDialog(vm, "Who is this?", p.name, { namingPerson = null }) { n -> vm.renamePerson(p.id, n); namingPerson = null } }
    LazyColumn(contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { LargeTitle("Explore", "${pn(photos.size)}") }
        val albumSug = sugg.filter { it.kind == "album" }; val tidySug = sugg.filter { it.kind != "album" }
        if (albumSug.isNotEmpty()) { item { Column { SectionTitle("Suggested albums"); Text("Events, trips and themes found in your photos.", fontSize = 13.sp, color = Sub2) } }
            item { LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(albumSug, key = { it.key }) { sg -> SuggestionCard(vm, sg, push) } } } }
        if (tidySug.isNotEmpty()) { item { SectionTitle("Tidy up") }
            item { LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(tidySug, key = { it.key }) { sg -> SuggestionCard(vm, sg, push) } } } }
        item { SectionTitle("People", "See all") { push(Sub("All people", mode = "allPeople", loader = { emptyList() })) } }
        item { val shown = people.filter { !it.hidden && (it.n >= 2 || it.name.isNotBlank()) }
            if (shown.isEmpty()) Text(if (vm.scanning) "Finding faces while analysing…" else "People appear after your photos are analysed.", color = Sub2)
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(shown, key = { it.id }) { p ->
                Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.clip(CircleShape).clickable { push(Sub(p.name.ifBlank { "Unnamed" }, personId = p.id, loader = { vm.personPhotos(p.id) })) }) { FaceThumb(vm, p.coverFaceId, 68) }
                    // one tap on the label names the person
                    Text(if (p.name.isBlank()) "✎ Add name" else p.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, color = if (p.name.isBlank()) Blue else Color.Unspecified,
                        modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).clickable { namingPerson = p }.padding(horizontal = 6.dp, vertical = 2.dp)); Text("${pn(p.n)}", fontSize = 11.sp, color = Sub2) } } } }
        if (mems.isNotEmpty()) { item { SectionTitle("Memories") }
            item { LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(mems) { (t, l) -> Card(Modifier.width(230.dp).pressable { push(Sub(t, loader = { l })) }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) { Box(Modifier.height(130.dp)) { AsyncImage(ImageRequest.Builder(LocalContext.current).data(l.first().uri).size(400).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Text(t, Modifier.padding(8.dp), fontWeight = FontWeight.SemiBold, maxLines = 2); Text("${pn(l.size)}", Modifier.padding(start = 8.dp, bottom = 8.dp), fontSize = 12.sp, color = Sub2) } } } } }
        item { SectionTitle("Categories") }
        if (cats.isEmpty()) item { Text("Categories appear after your photos are analysed.", color = Sub2) }
        items(cats.chunked(2)) { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { row.forEach { c -> val cover = byId[c.ids.first()]
            Card(Modifier.weight(1f), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) { Column(Modifier.pressable { push(Sub("${c.icon} ${c.name}", loader = { vm.dao.byIds(c.ids).sortedByDescending { it.takenAt } })) }) { Box(Modifier.height(110.dp)) { if (cover != null) AsyncImage(ImageRequest.Builder(LocalContext.current).data(cover.uri).size(400).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Text("${c.icon} ${c.name}", Modifier.padding(start = 10.dp, top = 8.dp), fontWeight = FontWeight.SemiBold); Text("${pn(c.ids.size)}", Modifier.padding(start = 10.dp, bottom = 8.dp), fontSize = 12.sp, color = Sub2) } }
        }; if (row.size == 1) Spacer(Modifier.weight(1f)) } }
    }
}

@Composable
fun LibraryTab(vm: AppViewModel, push: (Sub) -> Unit) {
    val total by vm.total.collectAsState(); val cat by vm.catalogSize.collectAsState(); val trash by vm.trash.collectAsState(); var pin by remember { mutableStateOf(false) }; var askRegroup by remember { mutableStateOf(false) }
    @Composable fun Row1(ic: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, t: String, sub: String = "", chevron: Boolean = true, onClick: () -> Unit) = ListItem(
        headlineContent = { Text(t, fontSize = 16.sp) }, supportingContent = { if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp) },
        leadingContent = { Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(tint), Alignment.Center) { Icon(ic, null, tint = Color.White, modifier = Modifier.size(18.dp)) } },
        trailingContent = { if (chevron) Icon(Icons.Filled.ChevronRight, null, tint = Sub2) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.clickable(onClick = onClick))
    @Composable fun Group(title: String = "", content: @Composable ColumnScope.() -> Unit) { if (title.isNotEmpty()) Text(title.uppercase(), Modifier.padding(start = 32.dp, top = 18.dp, bottom = 6.dp), fontSize = 12.sp, color = Sub2, fontWeight = FontWeight.Medium)
        else Spacer(Modifier.height(18.dp)); Column(Modifier.padding(horizontal = 14.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface), content = content) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 130.dp)) {
        LargeTitle("Library")
        Group { Row1(Icons.Filled.Favorite, Color(0xFFFF375F), "Favorites") { push(Sub("Favorites", flow = vm.favorites)) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Archive, Color(0xFFFF9F0A), "Archive") { push(Sub("Archive", flow = vm.archive, mode = "archive")) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Delete, Color(0xFF8E8E93), "Recently deleted", "${trash.size} items") { push(Sub("Trash", flow = vm.trash, mode = "trash")) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Lock, Color(0xFF30B0C7), "Locked folder", "PIN protected") { pin = true }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.VisibilityOff, Color(0xFF5E5CE6), "Hidden people") { push(Sub("Hidden people", mode = "hiddenPeople", loader = { emptyList() })) } }
        Group { Row1(Icons.Filled.Videocam, Color(0xFFFF453A), "Videos", pn(vm.videos.collectAsState().value.size).replace("photo", "video")) { push(Sub("Videos", flow = vm.videos)) } }
        Group("Utilities") { Row1(Icons.Filled.BlurOn, Color(0xFF0A84FF), "Blurry photos") { push(Sub("Blurry photos", loader = { vm.tool("blurry") })) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Brightness4, Color(0xFFFFD60A), "Very dark or bright") { push(Sub("Very dark or bright", loader = { vm.tool("dark") })) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Storage, Color(0xFF34C759), "Largest files") { push(Sub("Largest files", loader = { vm.tool("large") })) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.PhotoSizeSelectSmall, Color(0xFFAF52DE), "Low resolution") { push(Sub("Low resolution", loader = { vm.tool("lowres") })) } }
        Group("Maintenance") { Row1(Icons.Filled.FolderOpen, Color(0xFFFF9F0A), "Folders to analyse", if (!vm.scopeState.chosen) "Not chosen yet" else if (vm.scopeState.all) "All folders" else "${vm.scopeState.folders.size} folder${if (vm.scopeState.folders.size == 1) "" else "s"} chosen", chevron = false) { vm.folderDialog = true }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Refresh, Color(0xFF0A84FF), "Scan gallery for new photos", "Look for photos and videos added since the last scan", chevron = false) { vm.importGallery(true) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Bolt, Color(0xFF30D158), "Keep analysing in background", "Allow Smart Album to ignore battery optimisation so analysis is not stopped", chevron = false) { try { vm.context().startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { vm.toast("Open Settings → Battery → Smart Album") } }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Groups, Color(0xFFFF9F0A), "Re-group faces", "Rebuild people groups if they look wrong", chevron = false) { askRegroup = true } }
        Group("Updates") { Row1(Icons.Filled.SystemUpdate, Color(0xFF0A84FF), "Check for updates", "You have version ${UpdateChecker.current(LocalContext.current)}", chevron = false) { vm.checkUpdate(true) }; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Autorenew, Color(0xFF34C759), "Check automatically", if (vm.autoUpdate) "On · once a day, a plain web request to GitHub" else "Off · only when you tap above", chevron = false) { vm.toggleAutoUpdate(!vm.autoUpdate) } }
        Group("Appearance") { val c = LocalContext.current; Row1(Icons.Filled.DarkMode, Color(0xFF5E5CE6), "Theme", when (Appearance.mode) { "dark" -> "Dark"; "light" -> "Light"; else -> "Match system" }, chevron = false) { Appearance.mode = when (Appearance.mode) { "dark" -> "light"; "light" -> "system"; else -> "dark" }; c.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putString("mode", Appearance.mode).apply() } }
        Group("About") { Row1(Icons.Filled.PhotoLibrary, Color(0xFF0A84FF), "Smart Album", "Version ${UpdateChecker.current(LocalContext.current)}  ·  Made by Chandramohan, ChanduLabs", chevron = false) {}; HorizontalDivider(Modifier.padding(start = 58.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row1(Icons.Filled.Info, Color(0xFF8E8E93), "On-device AI", "${pn(total)} · $cat details · runs fully offline", chevron = false) {} }
    }
    if (askRegroup) AlertDialog({ askRegroup = false }, title = { Text("Re-group faces?") }, text = { Text("This rebuilds every people group from scratch using the current matching rules. Names you gave are carried over to the matching new groups, but groups you merged or split by hand may change.") },
        confirmButton = { TextButton({ askRegroup = false; vm.regroupFaces() }) { Text("Re-group", fontWeight = FontWeight.SemiBold) } }, dismissButton = { TextButton({ askRegroup = false }) { Text("Cancel") } })
    if (pin) PinDialog(vm, { pin = false }) { pin = false; push(Sub("Locked folder", flow = vm.locked, mode = "locked")) }
}

@Composable
fun SubScreen(vm: AppViewModel, s: Sub, back: () -> Unit, push: (Sub) -> Unit, onOpen: (List<Photo>, Int) -> Unit) {
    var list by remember { mutableStateOf<List<Photo>>(emptyList()) }; val sel = remember { mutableStateListOf<Long>() }; var menu by remember { mutableStateOf(false) }; var ren by remember { mutableStateOf(false) }; var mergeDlg by remember { mutableStateOf(false) }; var picking by remember { mutableStateOf(false) }; var name by remember { mutableStateOf(if (s.personId != null && s.title == "Unnamed") "" else s.title) }
    if (s.flow != null) { val l by s.flow.collectAsState(emptyList()); list = l } else LaunchedEffect(s) { list = s.loader?.invoke() ?: emptyList() }
    if (picking && s.albumId != null) { AddPhotosPicker(vm, s.albumId, s.title) { picking = false }; return }
    Column {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.Filled.ChevronLeft, "Back", tint = Blue, modifier = Modifier.size(32.dp)) }; Column(Modifier.weight(1f)) { Text(s.title, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); if (s.mode != "allPeople" && s.mode != "hiddenPeople") Text(if (s.title == "Videos") "${list.size} video${if (list.size == 1) "" else "s"}" else pn(list.size), fontSize = 12.sp, color = Sub2) }
            if (s.mode == "trash" && list.isNotEmpty()) TextButton({ vm.deleteFromDevice(list.map { it.id }) }) { Text("Empty") }
            if (s.personId != null) TextButton({ ren = true }) { Text(if (s.title == "Unnamed") "✎ Add name" else "✎ Rename", fontWeight = FontWeight.SemiBold) }
            if (s.personId != null) { IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, null) }
                DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Name / rename") }, { menu = false; ren = true }); DropdownMenuItem({ Text("Merge with another person") }, { menu = false; mergeDlg = true }); DropdownMenuItem({ Text("Hide this person") }, { menu = false; vm.hidePerson(s.personId, true); back() }) } }
            if (s.albumId != null) TextButton({ picking = true }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(2.dp)); Text("Add", fontWeight = FontWeight.SemiBold) }
            if (s.albumId != null && !s.auto) { IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, null) }
                DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Rename") }, { menu = false; ren = true }); DropdownMenuItem({ Text("Delete album") }, { menu = false; vm.deleteAlbum(s.albumId); back() }) } }
        }
        SelectionBar(vm, sel, inTrash = s.mode == "trash", albumId = if (s.auto) null else s.albumId, allIds = list.map { it.id })
        if (s.mode == "allPeople") { val ppl by vm.people.collectAsState(); var np by remember { mutableStateOf<PersonRow?>(null) }
            val vis = ppl.filter { !it.hidden && (it.n >= 2 || it.name.isNotBlank()) }.sortedWith(compareBy<PersonRow> { it.name.isNotBlank() }.thenByDescending { it.n })
            np?.let { p -> NameDialog(vm, "Who is this?", p.name, { np = null }) { n -> vm.renamePerson(p.id, n); np = null } }
            Text("Tap a name to type it. Unnamed people are listed first.", Modifier.padding(horizontal = 14.dp, vertical = 4.dp), fontSize = 12.sp, color = Sub2)
            LazyVerticalGrid(GridCells.Fixed(3), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { items(vis, key = { it.id }) { p ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.clip(CircleShape).clickable { push(Sub(p.name.ifBlank { "Unnamed" }, personId = p.id, loader = { vm.personPhotos(p.id) })) }) { FaceThumb(vm, p.coverFaceId, 84) }
                    Text(if (p.name.isBlank()) "✎ Add name" else p.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, color = if (p.name.isBlank()) Blue else Color.Unspecified,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable { np = p }.padding(horizontal = 8.dp, vertical = 3.dp)); Text("${pn(p.n)}", fontSize = 11.sp, color = Sub2) } } }
            return@Column }
        if (s.mode == "hiddenPeople") { val ppl by vm.people.collectAsState(); val hid = ppl.filter { it.hidden }
            if (hid.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No hidden people", color = Sub2) }
            else LazyColumn { items(hid, key = { it.id }) { p -> ListItem(leadingContent = { FaceThumb(vm, p.coverFaceId, 48) }, headlineContent = { Text(p.name.ifBlank { "Unnamed" }) }, supportingContent = { Text("${pn(p.n)}") }, trailingContent = { TextButton({ vm.hidePerson(p.id, false) }) { Text("Unhide") } }) } }
            return@Column }
        if (list.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { if (s.albumId != null) Button({ picking = true }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Add photos to this album") } else Text("Nothing here", color = Sub2) } else PhotoGrid(vm, list, sel, 3, false, onOpen)
    }
    if (ren && s.personId != null) NameDialog(vm, "Who is this?", name, { ren = false }) { n -> vm.renamePerson(s.personId, n); ren = false; back() }
    else if (ren) AlertDialog({ ren = false }, title = { Text("Rename album") }, text = { OutlinedTextField(name, { name = it }, singleLine = true) }, confirmButton = { TextButton({ vm.renameAlbum(s.albumId!!, name.trim()); ren = false; back() }) { Text("Save") } })
    if (mergeDlg && s.personId != null) MergeDialog(vm, s.personId, { mergeDlg = false }) { into -> vm.mergePeople(s.personId, into); mergeDlg = false; back() }
}

// ---------------- full-screen viewer ----------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Viewer(vm: AppViewModel, list: List<Photo>, start: Int, close: () -> Unit) {
    val pager = rememberPagerState(start) { list.size }; val live by vm.timeline.collectAsState(); val fav by vm.favorites.collectAsState()
    var info by remember { mutableStateOf(false) }; var pin by remember { mutableStateOf(false) }; var albumPick by remember { mutableStateOf(false) }; var chrome by remember { mutableStateOf(true) }; var show by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    LaunchedEffect(show) { while (show) { kotlinx.coroutines.delay(3000); if (pager.currentPage + 1 < list.size) pager.animateScrollToPage(pager.currentPage + 1) else show = false } }
    val cur = list.getOrNull(pager.currentPage) ?: run { close(); return }
    val isFav = fav.any { it.id == cur.id } || (cur.fav && fav.isEmpty())
    var dragY by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - dragY / 900f).coerceIn(0f, 1f))).pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { if (dragY > 260f) close() else dragY = 0f }, onDragCancel = { dragY = 0f }) { _, d -> dragY = (dragY + d).coerceAtLeast(0f) } }) {
        HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer(translationY = dragY, scaleX = 1f - dragY / 3000f, scaleY = 1f - dragY / 3000f)) { i ->
            if (list[i].isVideo) { VideoPage(list[i], pager.currentPage == i) { chrome = !chrome }; return@HorizontalPager }
            var scale by remember { mutableStateOf(1f) }; var off by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
            val sc by animateFloatAsState(scale, spring(dampingRatio = .8f, stiffness = 400f), label = "zoom")
            AsyncImage(ImageRequest.Builder(LocalContext.current).data(list[i].uri).size(2048).build(), list[i].name, Modifier.fillMaxSize().graphicsLayer(scaleX = sc, scaleY = sc, translationX = off.x, translationY = off.y)
                .pointerInput(Unit) { detectTapGestures(onTap = { chrome = !chrome }, onDoubleTap = { if (scale > 1f) { scale = 1f; off = androidx.compose.ui.geometry.Offset.Zero } else scale = 2.6f }) }
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false)
                    do { val e = awaitPointerEvent(); if (e.changes.size >= 2 || scale > 1f) { val z = e.calculateZoom(); val pan = e.calculatePan(); scale = (scale * z).coerceIn(1f, 6f); off = if (scale > 1.01f) off + pan else androidx.compose.ui.geometry.Offset.Zero; e.changes.forEach { if (it.positionChanged()) it.consume() } } } while (e.changes.any { it.pressed }) } }, contentScale = ContentScale.Fit)
        }
        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))).statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Icons.Filled.ChevronLeft, "Back", tint = Color.White, modifier = Modifier.size(32.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Text(SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(cur.takenAt), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp); Text(SimpleDateFormat("h:mm a", Locale.getDefault()).format(cur.takenAt) + "  ·  ${pager.currentPage + 1} of ${list.size}", color = Color(0xFFB0B0B5), fontSize = 12.sp) }
                var m by remember { mutableStateOf(false) }
                IconButton({ m = true }) { Icon(Icons.Filled.MoreVert, null, tint = Color.White) }
                DropdownMenu(m, { m = false }) {
                    DropdownMenuItem({ Text("Archive") }, { m = false; vm.archive(listOf(cur.id)); close() })
                    DropdownMenuItem({ Text("Lock") }, { m = false; pin = true })
                    DropdownMenuItem({ Text("Move to trash") }, { m = false; vm.trash(listOf(cur.id)); close() })
                    fun ext(a: String, label: String, mime: String = if (cur.isVideo) "video/*" else "image/*") { try { ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(a).apply { setDataAndType(android.net.Uri.parse(cur.uri), mime); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION); if (a == android.content.Intent.ACTION_ATTACH_DATA) putExtra("mimeType", mime) }, label)) } catch (e: Exception) { vm.status = "No app found for that" } }
                    DropdownMenuItem({ Text(if (show) "Stop slideshow" else "Slideshow") }, { m = false; show = !show; chrome = !show })
                    DropdownMenuItem({ Text("Edit") }, { m = false; ext(android.content.Intent.ACTION_EDIT, "Edit with") })
                    DropdownMenuItem({ Text("Use as wallpaper / contact photo") }, { m = false; ext(android.content.Intent.ACTION_ATTACH_DATA, "Use as") })
                    DropdownMenuItem({ Text("Open with…") }, { m = false; ext(android.content.Intent.ACTION_VIEW, "Open with") })
                    DropdownMenuItem({ Text("Delete from device") }, { m = false; vm.deleteFromDevice(listOf(cur.id)); close() })
                    DropdownMenuItem({ Text("Share") }, { m = false; ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "*/*"; putExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri.parse(cur.uri)); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share")) })
                }
            }
        }
    }
    var chips by remember { mutableStateOf<List<FaceChip>>(emptyList()) }; var naming by remember { mutableStateOf<FaceChip?>(null) }; val ppl by vm.people.collectAsState()
    LaunchedEffect(cur.id, ppl) { chips = vm.faceChips(cur.id) }
    if (chips.isNotEmpty() && chrome) Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 64.dp), Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().background(Color(0xAA000000)).padding(top = 8.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (chips.any { it.name.isNullOrBlank() }) "Who is this? Tap a face to add a name" else "People in this photo", color = Color(0xFFCCD3DC), fontSize = 12.sp)
            LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 14.dp)) { items(chips, key = { it.id }) { c ->
                Column(Modifier.clickable { naming = c }, horizontalAlignment = Alignment.CenterHorizontally) { RawFace(c.thumb, 54)
                    Text(c.name?.ifBlank { null } ?: "✎ Add name", fontSize = 11.sp, color = if (c.name.isNullOrBlank()) Color(0xFF7FA8FF) else Color.White, maxLines = 1, modifier = Modifier.widthIn(max = 70.dp)) } } } } }
    if (chrome) Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))).navigationBarsPadding().padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            @Composable fun act(ic: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color = Color.White, on: () -> Unit) = IconButton(on, Modifier.size(52.dp)) { Icon(ic, label, tint = tint, modifier = Modifier.size(26.dp)) }
            val ctxB = LocalContext.current
            act(Icons.Outlined.IosShare, "Share") { ctxB.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).apply { type = "*/*"; putExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri.parse(cur.uri)); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share")) }
            act(if (isFav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, "Favorite", if (isFav) Color(0xFFFF375F) else Color.White) { vm.toggleFav(listOf(cur.id)) }
            act(Icons.Outlined.PhotoAlbum, "Add to album") { albumPick = true }
            act(Icons.Outlined.Info, "Info") { info = true }
            act(Icons.Outlined.Delete, "Delete") { vm.trash(listOf(cur.id)); close() }
        }
    }
    naming?.let { c -> NameDialog(vm, "Who is this?", c.name ?: "", { naming = null }) { n -> vm.nameFaceChip(c, n); naming = null } }
    if (info) InfoSheet(vm, cur) { info = false }
    if (pin) PinDialog(vm, { pin = false }) { vm.lock(listOf(cur.id)); pin = false; close() }
    if (albumPick) AlbumPicker(vm, { albumPick = false }) { id -> vm.addToAlbum(id!!, listOf(cur.id)); albumPick = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoSheet(vm: AppViewModel, p: Photo, dismiss: () -> Unit) {
    var rows by remember { mutableStateOf<List<CatalogRow>>(emptyList()) }; var desc by remember { mutableStateOf(p.description ?: "") }
    var chips by remember { mutableStateOf<List<FaceChip>>(emptyList()) }; var naming by remember { mutableStateOf<FaceChip?>(null) }; val ppl by vm.people.collectAsState()
    LaunchedEffect(p.id, ppl) { rows = vm.rows(p.id); chips = vm.faceChips(p.id) }
    naming?.let { c -> NameDialog(vm, "Who is this?", c.name ?: "", { naming = null }) { n -> vm.nameFaceChip(c, n); naming = null } }
    ModalBottomSheet(dismiss, containerColor = MaterialTheme.colorScheme.surface) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Text(p.name, fontWeight = FontWeight.Bold, fontSize = 16.sp); Text("${rows.size} details", color = Sub2, fontSize = 12.sp)
                OutlinedTextField(desc, { desc = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), label = { Text("Description / caption") }, trailingIcon = { TextButton({ vm.setDescription(p.id, desc) }) { Text("Save") } })
                if (chips.isNotEmpty()) { Text("People in this photo (tap to name)", Modifier.padding(top = 8.dp, bottom = 6.dp), color = Blue, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(chips, key = { it.id }) { c -> Column(Modifier.clickable { naming = c }, horizontalAlignment = Alignment.CenterHorizontally) { RawFace(c.thumb, 56); Text(c.name?.ifBlank { null } ?: "Add name", fontSize = 11.sp, color = if (c.name.isNullOrBlank()) Blue else Color.Unspecified) } } } } }
            val groups = rows.filter { it.key != "caption" }.groupBy { if (it.key.contains('.')) it.key.substringBefore('.') else if (it.key == "object" || it.key == "summary") it.key else "ai" }
            val title = mapOf("summary" to "Summary", "ai" to "AI understanding", "object" to "Objects", "faces" to "Faces", "text" to "Text in image", "meta" to "File & camera info", "look" to "Colors & quality")
            listOf("summary", "ai", "object", "faces", "text", "meta", "look").forEach { g -> val l = groups[g]
                if (!l.isNullOrEmpty()) { item { Text(title[g] ?: g, Modifier.padding(top = 14.dp, bottom = 4.dp), color = Blue, fontWeight = FontWeight.SemiBold) }
                    items(l) { r -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { Text(r.key.substringAfter('.').replace('_', ' '), Modifier.weight(.42f), color = Sub2, fontSize = 13.sp); Text(r.value + if (r.score < 1f) "  ${(r.score * 100).toInt()}%" else "", Modifier.weight(.58f), fontSize = 13.sp) } } } }
        }
    }
}


// ---------------- people helpers ----------------
@Composable
fun RawFace(bytes: ByteArray?, dp: Int) {
    val bmp = remember(bytes) { bytes?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    Box(Modifier.size(dp.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) { if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}
@Composable
fun FaceThumb(vm: AppViewModel, faceId: Long, dp: Int) {
    var b by remember(faceId) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(faceId) { b = vm.faceThumb(faceId) }
    RawFace(b, dp)
}
@Composable
fun NameDialog(vm: AppViewModel, title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }; val ppl by vm.people.collectAsState(); val sug = ppl.map { it.name }.filter { it.isNotBlank() && it.contains(name, true) && !it.equals(name, true) }.distinct().take(5)
    AlertDialog(onDismiss, title = { Text(title) }, text = { Column {
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words))
        if (sug.isNotEmpty()) { Text("Existing people", Modifier.padding(top = 10.dp), fontSize = 12.sp, color = Sub2); sug.forEach { TextButton({ name = it }) { Text(it) } } } } },
        confirmButton = { TextButton({ if (name.isNotBlank() || initial.isNotBlank()) onSave(name) }) { Text(if (name.isBlank()) "Clear name" else "Save") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
@Composable
fun MergeDialog(vm: AppViewModel, from: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val ppl by vm.people.collectAsState()
    AlertDialog(onDismiss, title = { Text("Merge into…") }, confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("Cancel") } }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp)) { items(ppl.filter { it.id != from && !it.hidden }, key = { it.id }) { p ->
            ListItem(leadingContent = { FaceThumb(vm, p.coverFaceId, 44) }, headlineContent = { Text(p.name.ifBlank { "Unnamed" }) }, supportingContent = { Text("${pn(p.n)}") }, modifier = Modifier.clickable { onPick(p.id) }) } } })
}


// ---------------- add photos to an album ----------------
@Composable
fun AddPhotosPicker(vm: AppViewModel, albumId: Long, title: String, close: () -> Unit) {
    val all by vm.timeline.collectAsState(); val sel = remember { mutableStateListOf<Long>() }; var existing by remember { mutableStateOf<Set<Long>>(emptySet()) }
    LaunchedEffect(albumId) { existing = vm.albumMembers(albumId) }
    BackHandler(true) { close() }
    val fmt = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()) }; val groups = remember(all) { all.groupBy { fmt.format(it.takenAt) } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(close) { Icon(Icons.Filled.Close, null) }
            Column(Modifier.weight(1f)) { Text("Add photos", fontWeight = FontWeight.Bold, fontSize = 17.sp); Text(title, fontSize = 12.sp, color = Sub2, maxLines = 1) }
            Button({ vm.addToAlbum(albumId, sel.toList()); close() }, enabled = sel.isNotEmpty(), modifier = Modifier.padding(end = 8.dp)) { Text(if (sel.isEmpty()) "Add" else "Add ${sel.size}") }
        }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(1.dp), contentPadding = PaddingValues(bottom = 130.dp)) {
            groups.forEach { (day, list) ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "h$day") { Text("$day · ${list.size}", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Sub2) }
                items(list, key = { it.id }) { p ->
                    val inAlbum = p.id in existing; val picked = p.id in sel
                    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surface).clickable(enabled = !inAlbum) { if (picked) sel.remove(p.id) else sel.add(p.id) }) {
                        AsyncImage(ImageRequest.Builder(LocalContext.current).data(p.uri).size(300).build(), null, Modifier.fillMaxSize().then(if (picked) Modifier.padding(10.dp) else Modifier).graphicsLayer(alpha = if (inAlbum) .35f else 1f), contentScale = ContentScale.Crop)
                        if (inAlbum) Text("In album", Modifier.align(Alignment.BottomCenter).padding(4.dp), fontSize = 10.sp, color = Color.White)
                        else Icon(if (picked) Icons.Filled.CheckCircle else Icons.Outlined.Circle, null, tint = if (picked) Blue else Color.White, modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(22.dp))
                    }
                }
            }
        }
    }
}


// ---------------- smart grouping suggestions ----------------
@Composable
fun SuggestionCard(vm: AppViewModel, sg: Suggestion, push: (Sub) -> Unit) {
    val open = { push(Sub(sg.title, loader = { vm.dao.byIds(sg.ids).sortedByDescending { it.takenAt } })) }
    Card(Modifier.width(270.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column {
            Box(Modifier.fillMaxWidth().height(120.dp).background(MaterialTheme.colorScheme.surfaceVariant).then(if (sg.ids.isNotEmpty()) Modifier.clickable { open() } else Modifier), Alignment.Center) {
                if (sg.cover != null) AsyncImage(ImageRequest.Builder(LocalContext.current).data(sg.cover.uri).size(500).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { if (sg.faceA != 0L) FaceThumb(vm, sg.faceA, 76); if (sg.kind == "merge") Text("=?", fontWeight = FontWeight.Bold, fontSize = 20.sp); if (sg.faceB != 0L) FaceThumb(vm, sg.faceB, 76) }
                IconButton({ vm.dismiss(sg.key) }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Filled.Close, "Dismiss", tint = Color.White, modifier = Modifier.background(Color(0x88000000), CircleShape).padding(4.dp)) }
            }
            Text(sg.title, Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sg.subtitle, Modifier.padding(horizontal = 12.dp), fontSize = 12.sp, color = Sub2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (sg.kind) {
                    "album" -> { Button({ vm.createAlbumFrom(sg.title, sg.ids, sg.key) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("Create album", fontSize = 13.sp) }; TextButton({ open() }) { Text("Preview") } }
                    "merge" -> { Button({ vm.mergeSuggestion(sg) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("Yes, merge", fontSize = 13.sp) }; TextButton({ vm.dismiss(sg.key) }) { Text("Not the same") } }
                    "archive" -> { Button({ vm.archive(sg.ids); vm.dismiss(sg.key) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("Archive all", fontSize = 13.sp) }; TextButton({ open() }) { Text("Preview") } }
                    "review" -> Button({ open() }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("Review", fontSize = 13.sp) }
                    "name" -> Button({ push(Sub("All people", mode = "allPeople", loader = { emptyList() })) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("Name them", fontSize = 13.sp) }
                }
            }
        }
    }
}


// ---------------- video page in the viewer ----------------
@Composable
fun VideoPage(p: Photo, active: Boolean, onTap: () -> Unit) {
    var playing by remember(active) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        if (active && playing) VideoPlayer(p) { playing = false }
        else Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onTap() }, Alignment.Center) {
            AsyncImage(ImageRequest.Builder(LocalContext.current).data(p.uri).size(1600).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Box(Modifier.size(76.dp).clip(CircleShape).background(Color(0x99000000)).clickable { playing = true }, Alignment.Center) { Icon(Icons.Filled.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(46.dp)) }
            Text(dur(p.duration), Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 120.dp).clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White, fontSize = 12.sp)
        }
    }
}

/** MediaPlayer on a TextureView (draws inside the Compose tree, unlike VideoView's separate surface). */
@Composable
fun VideoPlayer(p: Photo, onEnd: () -> Unit) {
    val ctx = LocalContext.current; var mp by remember { mutableStateOf<android.media.MediaPlayer?>(null) }; var paused by remember { mutableStateOf(false) }; var pos by remember { mutableStateOf(0) }; var len by remember { mutableStateOf(maxOf(1, p.duration.toInt())) }; var seeking by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { try { mp?.release() } catch (_: Exception) {}; mp = null } }
    LaunchedEffect(mp) { while (true) { kotlinx.coroutines.delay(250); val m = mp; if (m != null && !seeking) try { pos = m.currentPosition } catch (_: Exception) {} } }
    Box(Modifier.fillMaxSize()) {
        androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { mp?.let { if (it.isPlaying) { it.pause(); paused = true } else { it.start(); paused = false } } }, factory = { c ->
            android.view.TextureView(c).apply { surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                    val player = android.media.MediaPlayer(); val tv = this@apply
                    try { player.setDataSource(c, android.net.Uri.parse(p.uri)); player.setSurface(android.view.Surface(st))
                        player.setOnVideoSizeChangedListener { _, vw, vh -> if (vw > 0 && vh > 0 && tv.width > 0) { val sc = minOf(tv.width.toFloat() / vw, tv.height.toFloat() / vh); tv.setTransform(android.graphics.Matrix().apply { setScale(vw * sc / tv.width, vh * sc / tv.height, tv.width / 2f, tv.height / 2f) }) } }
                        player.setOnPreparedListener { it.start(); len = maxOf(1, it.duration) }
                        player.setOnCompletionListener { onEnd() }
                        player.setOnErrorListener { _, w, e -> android.util.Log.w("video", "error $w/$e"); onEnd(); true }
                        player.prepareAsync(); mp = player } catch (e: Exception) { android.util.Log.w("video", "setup failed", e); onEnd() } }
                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean { try { mp?.release() } catch (_: Exception) {}; mp = null; return true }
                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {} } } })
        if (paused) Icon(Icons.Filled.PlayArrow, "Paused", tint = Color.White, modifier = Modifier.align(Alignment.Center).size(72.dp).clip(CircleShape).background(Color(0x66000000)).padding(12.dp))
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp, start = 18.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dur(pos.toLong()), color = Color.White, fontSize = 12.sp)
            Slider(pos.toFloat().coerceIn(0f, len.toFloat()), { seeking = true; pos = it.toInt() }, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 0f..len.toFloat(), onValueChangeFinished = { mp?.seekTo(pos); seeking = false },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x55FFFFFF)))
            Text(dur(len.toLong()), color = Color.White, fontSize = 12.sp)
        }
    }
}
