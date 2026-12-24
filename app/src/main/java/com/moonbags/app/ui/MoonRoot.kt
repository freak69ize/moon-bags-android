package com.moonbags.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.MoreVert
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.moonbags.app.R
import com.moonbags.app.data.local.QuoteEntity
import com.moonbags.app.data.remote.SearchCoinDto
import com.moonbags.app.data.media.samsungGalleryIntent
import com.moonbags.app.domain.CompactMoney
import com.moonbags.app.ui.theme.Brass
import com.moonbags.app.ui.theme.Down
import com.moonbags.app.ui.theme.Ink
import com.moonbags.app.ui.theme.MoonTheme
import com.moonbags.app.ui.theme.Up
import com.moonbags.app.data.local.WidgetConfigEntity
import com.moonbags.app.data.settings.UserSettings
import com.moonbags.app.widget.WidgetKinds
import com.moonbags.app.widget.WidgetSnap
import com.moonbags.app.widget.cmcSpot
import com.moonbags.app.widget.edgeSparkBitmap
import com.moonbags.app.widget.render
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private enum class Page { Tape, Widgets, Settings }

private val Night = Color(0xFF131318)
private val CardFace = Color(0xFF3A3842)
private val Pill = Color(0xFF2C2C2E)
private val SheetEase = androidx.compose.animation.core.CubicBezierEasing(0.22f, 0.8f, 0.2f, 1f)

@Composable
private fun BouncyOverlay(opaque: Boolean, onDismissed: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    var closing by remember { mutableStateOf(false) }
    val scale = remember { Animatable(0.9f) }
    val overshoot = remember { android.view.animation.OvershootInterpolator(1.45f) }
    LaunchedEffect(closing) {
        if (!closing) {
            scale.snapTo(0.9f)
            scale.animateTo(1f, tween(280, easing = { overshoot.getInterpolation(it) }))
        } else {
            scale.animateTo(0.9f, tween(260, easing = { overshoot.getInterpolation(it) }))
            onDismissed()
        }
    }
    val view = androidx.compose.ui.platform.LocalView.current
    Box(
        Modifier.fillMaxSize().then(if (opaque) Modifier.background(Night) else Modifier).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
    ) {
        content {
            runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
            closing = true
        }
    }
}

@Composable
fun MoonRoot(vm: MoonViewModel, openWidgets: Boolean = false) {
    val state by vm.state.collectAsStateWithLifecycle()
    var splash by remember { mutableStateOf(true) }
    MoonTheme(state.settings.theme) {
        if (splash) {
            LaunchSplash(state.settings.splashPath) { splash = false }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(vm.splashMillis())
                splash = false
            }
            return@MoonTheme
        }
        var page by remember { mutableStateOf(if (openWidgets) Page.Widgets else Page.Tape) }
        var menu by remember { mutableStateOf("home") }
        BackHandler(enabled = page != Page.Tape) {
            when (page) {
                Page.Widgets -> page = Page.Tape
                Page.Settings -> {
                    val parent = settingsParent(menu)
                    if (parent == null) {
                        page = Page.Tape
                        menu = "home"
                    } else {
                        menu = parent
                    }
                }
                else -> Unit
            }
        }
        Box(Modifier.fillMaxSize().background(Night)) {
            if (!state.settings.settingsPath.isNullOrBlank()) {
                AsyncImage(model = File(state.settings.settingsPath), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = state.settings.settingsDim.coerceIn(0.05f, 0.85f))))
            }
            when (page) {
                Page.Tape -> TapePage(state, vm, onWidgets = { page = Page.Widgets }, onSettings = { page = Page.Settings })
                Page.Widgets -> BouncyOverlay(opaque = state.settings.settingsPath.isNullOrBlank(), onDismissed = { page = Page.Tape }) { close ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 760.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = close) { Text("Close", color = Color.White) }
                            Text("Widgets", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(48.dp))
                        }
                        StudioPage(state, vm)
                    }
                    }
                }
                Page.Settings -> BouncyOverlay(opaque = state.settings.settingsPath.isNullOrBlank(), onDismissed = { page = Page.Tape; menu = "home" }) { close ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        SettingsPage(state, vm, menu, { menu = it }) { close() }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchSplash(path: String?, onSkip: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Ink).clickable(onClick = onSkip), contentAlignment = Alignment.Center) {
        if (!path.isNullOrBlank()) {
            AsyncImage(model = File(path), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        } else {
            Image(
                painter = painterResource(R.drawable.splash_default),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
            )
        }
    }
}

private fun strongTap(view: android.view.View, context: android.content.Context) {
    runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    runCatching {
        val vibrator = context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator ?: return
        if (!vibrator.hasVibrator()) return
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(android.os.VibrationEffect.createOneShot(28, 120))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(28)
        }
    }
}

@Composable
private fun TapePage(state: DeskState, vm: MoonViewModel, onWidgets: () -> Unit, onSettings: () -> Unit) {
    val currency = state.settings.currency
    val sub = parseHex(state.settings.subtextColor)
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchCoinDto>>(emptyList()) }
    var lift by remember { mutableFloatStateOf(0f) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragStart by remember { mutableIntStateOf(-1) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    var order by remember { mutableStateOf(listOf<String>()) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val refreshingNow by rememberUpdatedState(state.refreshing)
    val draggingNow by rememberUpdatedState(draggingId)
    var pull by remember { mutableFloatStateOf(0f) }
    val pullThreshold = with(LocalDensity.current) { 80.dp.toPx() }
    val pullScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull <= 0f || available.y >= 0f || refreshingNow || draggingNow != null) return Offset.Zero
                val eat = kotlin.math.min(pull, -available.y)
                pull -= eat
                return Offset(0f, -eat)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (refreshingNow || draggingNow != null || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                pull = (pull + available.y * 0.22f).coerceAtMost(pullThreshold * 1.1f)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val shouldRefresh = pull >= pullThreshold && draggingNow == null && !refreshingNow
                if (shouldRefresh) vm.refresh()
                val anim = Animatable(pull)
                anim.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 220f)) { pull = value }
                pull = 0f
                return Velocity.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720
        Box(Modifier.fillMaxSize().statusBarsPadding().nestedScroll(pullScroll)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = draggingId == null).padding(bottom = 176.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 840.dp).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("MoonBags", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Row(
                    Modifier.clip(CircleShape).background(Pill).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(40.dp).clickable {
                        strongTap(view, context)
                        onWidgets()
                    }, contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(20.dp)) {
                            drawCircle(Color.White, style = Stroke(width = 2.dp.toPx()))
                        }
                    }
                    Box(Modifier.size(40.dp).clickable {
                        strongTap(view, context)
                        onSettings()
                    }, contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(20.dp)) {
                            val r = 1.6.dp.toPx()
                            val y = size.height / 2f
                            listOf(0.22f, 0.5f, 0.78f).forEach { fraction ->
                                drawCircle(Color.White, r, Offset(size.width * fraction, y))
                            }
                        }
                    }
                }
            }
            state.error?.let { Text(it, color = Down, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
            val watchList = state.settings.watchIds.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val watch = watchList.toSet()
            val rows = state.quotes.filter { it.coinId in watch }

            LaunchedEffect(rows.joinToString { it.coinId }, state.settings.watchIds) {
                val available = rows.map { it.coinId }.toSet()
                order = if (order.isEmpty()) {
                    // Prefer the saved order; append any new coins that aren't in it yet
                    watchList.filter { it in available } + rows.map { it.coinId }.filter { it !in watchList }
                } else {
                    val ids = rows.map { it.coinId }
                    ids.sortedBy { id -> order.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it } }
                }
            }
            val shown = order.mapNotNull { id -> rows.find { it.coinId == id } }
            val volumeNotes by vm.volumeNotes.collectAsStateWithLifecycle()
            val cardVolumes by vm.cardVolumes.collectAsStateWithLifecycle()
            val card = parseHex(state.settings.cardColor).copy(alpha = state.settings.cardAlpha.coerceIn(0.08f, 1f))
            val rowPx = with(LocalDensity.current) { 108.dp.toPx() }
            val dropIndex = if (dragStart < 0) -1 else (dragStart + kotlin.math.round(dragDy / rowPx).toInt()).coerceIn(0, (shown.size - 1).coerceAtLeast(0))
            Column(
                Modifier
                    .offset { IntOffset(0, pull.roundToInt()) }
                    .padding(horizontal = if (wide) 16.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 64.dp), contentAlignment = Alignment.Center) {
                        Text(if (state.refreshing) "Pulling prices…" else "Search a name or contract to add a coin.", color = sub, fontSize = 14.sp)
                    }
                }
                shown.forEachIndexed { index, quote ->
                    val dragging = draggingId == quote.coinId
                    val shift = when {
                        dragging || dragStart < 0 || dropIndex < 0 -> 0f
                        dragStart < dropIndex && index in (dragStart + 1)..dropIndex -> -rowPx
                        dragStart > dropIndex && index in dropIndex until dragStart -> rowPx
                        else -> 0f
                    }
                    val animatedShift by animateFloatAsState(shift, tween(180), label = "shift")
                    WatchedRow(
                        quote,
                        currency,
                        sub,
                        card,
                        volumeNote = volumeNotes[quote.coinId].orEmpty(),
                        volume = cardVolumes[quote.coinId] ?: quote.volume24h,
                        dragging = dragging,
                        lift = if (dragging) dragDy else animatedShift,
                        onRemove = {
                            vm.patch { it.copy(watchIds = watch.filterNot { id -> id == quote.coinId }.joinToString(",")) }
                        },
                        onGrab = {
                            draggingId = quote.coinId
                            dragStart = index
                            dragDy = 0f
                        },
                        onSlide = { dragDy += it },
                        onDrop = {
                            val from = dragStart
                            val to = if (from < 0) from else (from + kotlin.math.round(dragDy / rowPx).toInt()).coerceIn(0, shown.lastIndex)
                            if (from >= 0 && to >= 0 && from != to) {
                                val list = order.toMutableList()
                                val moved = list.removeAt(from)
                                list.add(to, moved)
                                order = list
                                vm.patch { it.copy(watchIds = list.joinToString(",")) }
                            }
                            draggingId = null
                            dragStart = -1
                            dragDy = 0f
                        },
                    )
                }
            }
            }
        }
            if (state.refreshing || pull > 4f) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(28.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            }
        }
        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight()) {
            val progress = lift.coerceIn(0f, 1f)
            val wideSheet = maxWidth >= 600.dp
            val travel = with(LocalDensity.current) { maxHeight.toPx().coerceAtLeast(1f) }
            val sheetWidth = if (wideSheet) minOf(maxWidth * 0.94f, 640.dp) else maxWidth
            val statusTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
            fun glide(target: Float, ms: Int = 280) {
                scope.launch {
                    val anim = Animatable(lift)
                    anim.animateTo(target, tween(ms, easing = SheetEase)) { lift = value }
                }
            }
            BackHandler(enabled = progress > 0.08f) {
                glide(0f, 260)
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 12.dp * (1f - progress), end = 12.dp * (1f - progress), bottom = 12.dp * (1f - progress))
                    .width(sheetWidth)
                    .height(76.dp + (maxHeight - 76.dp) * progress)
                    .clip(RoundedCornerShape(if (progress > 0.92f) 0.dp else 28.dp))
                    .background(parseHex(state.settings.searchBarColor).copy(alpha = state.settings.searchBarAlpha.coerceIn(0.15f, 1f))),
            ) {
                Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 12.dp + statusTop * progress, bottom = 12.dp)) {
                    val dragPill = Modifier.holdToDrag(
                        onDelta = { amount ->
                            if (amount < -6f) glide(1f) else if (amount > 0f) lift = (lift - amount / travel).coerceIn(0f, 1f)
                        },
                        onEnd = { if (lift < 0.98f) glide(if (lift > 0.08f) 1f else 0f) },
                    )
                    if (progress > 0.45f) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).clickable {
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                glide(0f, 260)
                            }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = Color.White)
                            }
                        }
                    }
                    if (progress > 0.55f) {
                        SearchField(query, parseHex(state.settings.searchPillColor), state.settings.pillBorderAlpha, dragPill, onScan = {
                            val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                            GmsBarcodeScanning.getClient(context, options).startScan()
                                .addOnSuccessListener { barcode ->
                                    query = barcode.rawValue.orEmpty()
                                    scope.launch { hits = if (query.length < 2) emptyList() else runCatching { vm.search(query) }.getOrDefault(emptyList()) }
                                }
                        }) {
                            query = it
                            scope.launch { hits = if (it.trim().length < 2) emptyList() else runCatching { vm.search(it) }.getOrDefault(emptyList()) }
                        }
                    } else {
                        Box(
                            Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(parseHex(state.settings.searchPillColor)).border(1.dp, Color.White.copy(alpha = state.settings.pillBorderAlpha), CircleShape).then(dragPill).clickable {
                                glide(1f)
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("SEARCH", color = Color(0xFFC7C7CC), fontSize = 15.sp)
                        }
                    }
                    if (progress > 0.08f) {
                        Column(Modifier.fillMaxWidth().weight(1f).graphicsLayer { alpha = progress }.verticalScroll(rememberScrollState())) {
                            if (hits.isEmpty()) {
                                Text(if (query.trim().length < 2) "Search a name or contract." else "No coins matched.", color = Color(0xFF8E8E93), modifier = Modifier.padding(top = 28.dp), fontSize = 14.sp)
                            }
                            hits.forEach { hit ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(parseHex(state.settings.cardColor).copy(alpha = state.settings.menuAlpha.coerceIn(0.2f, 1f)))
                                        .clickable {
                                            vm.addWatched(hit)
                                            query = ""
                                            hits = emptyList()
                                            glide(0f, 260)
                                        }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                        if (hit.image.isNotBlank()) AsyncImage(model = hit.image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        else Text(hit.symbol.take(1), color = Color.White)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(hit.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(listOf(hit.symbol.uppercase(), hit.chain).filter { it.isNotBlank() }.joinToString(" · "), color = sub, fontSize = 13.sp)
                                    }
                                    MiniSpark(hit.spark, hit.change24h >= 0, Modifier.width(56.dp).height(32.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.width(84.dp), horizontalAlignment = Alignment.End) {
                                        Text(CompactMoney.price(hit.price, currency, 4), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text((if (hit.change24h >= 0) "↗ " else "↘ ") + String.format("%.2f%%", kotlin.math.abs(hit.change24h)), color = if (hit.change24h >= 0) Color(0xFF3DDC84) else Color(0xFFFF6B81), fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun spotLabel(price: Double, currency: String) = CompactMoney.price(price, currency)

private fun Modifier.holdToDrag(onDelta: (Float) -> Unit, onEnd: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = down.position
        val releasedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                if (!change.pressed) return@withTimeoutOrNull false
                if ((change.position - start).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
            }
        }
        if (releasedEarly != null) return@awaitEachGesture
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            onDelta(change.position.y - change.previousPosition.y)
            change.consume()
            if (!change.pressed) break
        }
        onEnd()
    }
}

@Composable
private fun SearchField(value: String, pill: Color, borderAlpha: Float, drag: Modifier, onScan: (() -> Unit)?, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .height(52.dp)
                .clip(CircleShape)
                .background(pill)
                .border(1.dp, Color.White.copy(alpha = borderAlpha), CircleShape)
                .then(drag),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = Color.White, modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp).size(20.dp))
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = Color(0xFFC7C7CC), fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFFC7C7CC)),
                modifier = Modifier.fillMaxSize().padding(horizontal = 44.dp),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (value.isEmpty()) {
                            Text("SEARCH COINMARKETCAP", color = Color(0xFFC7C7CC), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                },
            )
        }
        if (onScan != null) {
            Box(Modifier.size(48.dp).clickable(onClick = onScan), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan QR", tint = Color(0xFFF3F4F6))
            }
        }
    }
}

@Composable
private fun WatchedRow(
    quote: QuoteEntity,
    currency: String,
    sub: Color,
    card: Color,
    volumeNote: String = "",
    volume: Double = quote.volume24h,
    dragging: Boolean,
    lift: Float,
    onRemove: () -> Unit,
    onGrab: () -> Unit,
    onSlide: (Float) -> Unit,
    onDrop: () -> Unit,
) {
    var drag by remember(quote.coinId) { mutableFloatStateOf(0f) }
    var crossed by remember(quote.coinId) { mutableStateOf(false) }
    val reveal = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
    val view = androidx.compose.ui.platform.LocalView.current
    val up = quote.change24h >= 0
    val shape = RoundedCornerShape(18.dp)
    val muted = Color(0xFF9A9A9A)
    val change = if (up) Color(0xFF3DDC84) else Color(0xFFFF3B30)
    Box(
        Modifier
            .fillMaxWidth()
            .zIndex(if (dragging) 2f else 0f)
            .graphicsLayer {
                translationY = lift
                val scale = if (dragging) 1.04f else 1f
                scaleX = scale
                scaleY = scale
                shadowElevation = if (dragging) 18.dp.toPx() else 0f
                this.shape = shape
                clip = dragging
            }
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
            .clip(shape),
    ) {
        if (!dragging && drag > 1f) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(with(androidx.compose.ui.platform.LocalDensity.current) { drag.toDp().coerceAtMost(96.dp) })
                    .fillMaxHeight()
                    .background(Color(0xFFE10600))
                    .clickable(enabled = drag > 24f, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Text("Delete", color = Color.White, fontSize = 14.sp, maxLines = 1)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .offset { androidx.compose.ui.unit.IntOffset(if (dragging) 0 else drag.roundToInt(), 0) }
                .background(card, shape)
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .pointerInput(quote.coinId) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = down.position
                        val slop = viewConfiguration.touchSlop
                        val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "up"
                                if (!change.pressed) return@withTimeoutOrNull "up"
                                val delta = change.position - start
                                if (delta.getDistance() > slop) {
                                    val sideways = kotlin.math.abs(delta.x) > kotlin.math.abs(delta.y)
                                    if (sideways) change.consume()
                                    return@withTimeoutOrNull if (sideways) "side" else "cancel"
                                }
                            }
                            @Suppress("UNREACHABLE_CODE")
                            "up"
                        }
                        when (outcome) {
                            "up" -> Unit
                            "side" -> {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    val next = (change.position.x - start.x).coerceIn(0f, reveal)
                                    if (!crossed && next >= reveal * 0.35f) {
                                        crossed = true
                                        view.performHapticFeedback(
                                            if (Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.LONG_PRESS,
                                        )
                                    }
                                    if (next < reveal * 0.35f) crossed = false
                                    drag = next
                                    change.consume()
                                    if (!change.pressed) break
                                }
                                drag = if (drag > reveal * 0.35f) reveal else 0f
                                if (drag == 0f) crossed = false
                            }
                            null -> {
                                onGrab()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    onSlide(change.position.y - change.previousPosition.y)
                                    change.consume()
                                    if (!change.pressed) break
                                }
                                onDrop()
                            }
                        }
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text(
                            quote.name,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                tapePrice(quote.price, currency),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                String.format("%.1f%%", kotlin.math.abs(quote.change24h)) + if (up) " ▲" else " ▼",
                                color = change,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                maxLines = 1,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("Holders", color = muted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                        Text(countLabel(quote.holders), color = Color.White, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("Market Cap", color = muted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                        Text(CompactMoney.cap(quote.marketCap, currency), color = Color.White, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("24h Volume", color = muted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                        Text(
                            if (volume > 0.0) CompactMoney.cap(volume, currency) else "—",
                            color = Color.White,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun countLabel(raw: String): String {
    val number = raw.replace(",", "").toDoubleOrNull() ?: return "—"
    if (number <= 0.0) return "—"
    return when {
        number >= 1_000_000_000.0 -> String.format("%.2fB", number / 1_000_000_000.0)
        number >= 1_000_000.0 -> String.format("%.2fM", number / 1_000_000.0)
        number >= 10_000.0 -> String.format("%.1fK", number / 1_000.0)
        else -> String.format("%.0f", number)
    }
}

@Composable
private fun MiniSpark(raw: String, up: Boolean, modifier: Modifier) {
    val values = remember(raw) { raw.split(",").mapNotNull { it.toDoubleOrNull() } }
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = values.min()
        val max = values.max().let { if (it == min) it + 1.0 else it }
        val path = androidx.compose.ui.graphics.Path()
        values.forEachIndexed { index, value ->
            val x = index / (values.size - 1f) * size.width
            val y = (1f - ((value - min) / (max - min)).toFloat()) * size.height
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = if (up) Color(0xFF3DDC84) else Color(0xFFFF6B81), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

private fun tapePrice(price: Double, currency: String) = CompactMoney.price(price, currency)

private fun parseHex(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF8E8E93))

private val BasicColors = listOf(
    "#000000",
    "#FF1F1F",
    "#0066FF",
    "#7A1FFF",
    "#FF1F7A",
    "#00C853",
    "#FF6A00",
    "#FF9500",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneControl(label: String, hex: String, onChange: (String) -> Unit) {
    val color = parseHex(hex)
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }
    fun lighter(step: Float): String {
        val packed = android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], (hsv[2] + step).coerceIn(0.02f, 0.96f)))
        return String.format("#%06X", 0xFFFFFF and packed)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = Color.White)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(color).border(1.dp, Color(0xFFF0F0F0), CircleShape))
            BasicColors.forEach { swatch ->
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(parseHex(swatch))
                        .border(1.dp, Color(0xFFF0F0F0), CircleShape)
                        .clickable { onChange(swatch) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lighter or darker", color = Color.White, modifier = Modifier.weight(1f))
            TextButton(onClick = { onChange(lighter(-0.03f)) }) { Text("−", color = Color.White, fontSize = 22.sp) }
            TextButton(onClick = { onChange(lighter(0.03f)) }) { Text("+", color = Color.White, fontSize = 22.sp) }
        }
    }
}

@Composable
private fun ThinSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, color: Color, sub: Color, decimals: Int = 0, onChange: (Float) -> Unit) {
    Column {
        Text(label, color = Color.White, fontSize = 14.sp)
        Text(if (decimals == 0) value.toInt().toString() else String.format("%.1f", value), color = sub, fontSize = 12.sp)
        Box(
            Modifier.fillMaxWidth().height(28.dp).pointerInput(range) {
                fun apply(x: Float) {
                    val p = (x / size.width).coerceIn(0f, 1f)
                    onChange(range.start + p * (range.endInclusive - range.start))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    apply(down.position.x)
                    drag(down.id) { change ->
                        apply(change.position.x)
                        change.consume()
                    }
                }
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height / 2f
                val p = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                val x = p * size.width
                drawLine(Color.White.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color, Offset(0f, y), Offset(x, y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(color, radius = 8.dp.toPx(), center = Offset(x, y), style = Stroke(width = 2.dp.toPx()))
            }
        }
    }
}

@Composable
private fun QuoteRow(quote: QuoteEntity, currency: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text(quote.symbol, style = MaterialTheme.typography.titleMedium)
            Text(quote.name, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(CompactMoney.price(quote.price, currency))
            Text(CompactMoney.percent(quote.change24h), color = if (quote.change24h >= 0) Up else Down)
            TextButton(onClick = onRemove) { Text("Remove") }
        }
    }
}

@Composable
private fun StudioPage(state: DeskState, vm: MoonViewModel) {
    val settings = state.settings
    val sub = parseHex(settings.subtextColor)
    val card = parseHex(settings.cardColor).copy(alpha = settings.cardAlpha.coerceIn(0.08f, 1f))
    val shape = RoundedCornerShape(18.dp)
    val levels = listOf(6, 8, 10, 12, 14)
    val selected = levels.firstOrNull { kotlin.math.abs((1f - it / 100f) - settings.widgetAlpha) < 0.004f } ?: 6
    val fillAlpha = widgetPlateAlpha(settings.widgetAlpha)
    val volumes by vm.cardVolumes.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<WidgetConfigEntity?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(card).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Widget Transparency", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                levels.forEach { percent ->
                    val on = percent == selected
                    Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                        if (on) {
                            Box(Modifier.matchParentSize().border(2.dp, sub, CircleShape))
                        }
                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(Color.Black)
                                .border(1.dp, Color.White, CircleShape)
                                .clickable { vm.patch { it.copy(widgetAlpha = 1f - percent / 100f) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("$percent%", color = Color.White, fontSize = 11.sp, lineHeight = 13.sp)
                        }
                    }
                }
            }
        }
        state.widgets.forEach { config ->
            val snap = render(
                config,
                settings.currency,
                settings.hideBalances,
                state.global,
                state.quotes,
                state.holdings,
                null,
            )
            val spark = config.kind == WidgetKinds.SPARK || config.kind == WidgetKinds.SPARK_BAR
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (config.kind == WidgetKinds.MCAP) {
                    MarketCapHomePreview(state, snap, fillAlpha)
                } else if (spark) {
                    SparkHomePreview(
                        state,
                        config,
                        snap,
                        fillAlpha,
                        volumes,
                        bar = config.kind == WidgetKinds.SPARK_BAR,
                        onPick = { picking = config },
                    )
                } else {
                    WidgetPreview(settings, config, snap)
                }
            }
        }
    }
    picking?.let { config ->
        CoinPickDialog(
            state = state,
            currentId = config.coinId,
            onClose = { picking = null },
            onPick = { coinId ->
                vm.setWidgetCoin(config, coinId)
                picking = null
            },
        )
    }
}

@Composable
private fun CoinPickDialog(state: DeskState, currentId: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    val watch = state.settings.watchIds.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val quotes = state.quotes.filter { it.coinId in watch }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("Choose coin") },
        text = {
            Column(Modifier.height(360.dp).verticalScroll(rememberScrollState())) {
                if (quotes.isEmpty()) {
                    Text("Add a coin on the main page first.", color = Color(0xFF8E8E93))
                }
                quotes.forEach { quote ->
                    val on = quote.coinId == currentId
                    TextButton(onClick = { onPick(quote.coinId) }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            (if (on) "✓ " else "") + quote.symbol.uppercase() + " · " + quote.name,
                            modifier = Modifier.fillMaxWidth(),
                            color = if (on) Color(0xFF3DDC84) else Color.White,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun SparkHomePreview(
    state: DeskState,
    config: WidgetConfigEntity,
    snap: WidgetSnap,
    fillAlpha: Float,
    volumes: Map<String, Double>,
    bar: Boolean,
    onPick: () -> Unit,
) {
    val quote = state.quotes.find { it.coinId == config.coinId }
    val currency = state.settings.currency
    val name = quote?.name?.takeIf { it.isNotBlank() } ?: if (config.coinId.isBlank()) "Choose coin" else snap.title
    val price = if (quote == null) "—" else snap.primary
    val up = (quote?.change24h ?: 0.0) >= 0
    val percent = if (quote == null) "—" else String.format(Locale.US, "%.1f%%", kotlin.math.abs(quote.change24h))
    val cap = wholeDollars(quote?.marketCap ?: 0.0, currency)
    val volume = volumes[config.coinId]?.takeIf { it > 0.0 } ?: quote?.volume24h ?: 0.0
    val spark = if (snap.spark.size > 1) snap.spark else quote?.sparkline.orEmpty().split(",").mapNotNull { it.toDoubleOrNull() }
    val muted = Color(0xFF9A9A9A)
    val change = Color(if (up) 0xFF3DDC84 else 0xFFFF3B30)
    val chart = remember(spark, up) {
        if (spark.size < 2) null else edgeSparkBitmap(spark, up, 512, 96, 4f).asImageBitmap()
    }
    Box(
        Modifier
            .then(if (bar) Modifier.fillMaxWidth().height(156.dp) else Modifier.size(180.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF121212).copy(alpha = fillAlpha))
            .clickable(onClick = onPick),
    ) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Icon(painterResource(R.drawable.ic_more), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(price, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    Text(percent + if (quote == null) "" else if (up) " ▲" else " ▼", color = if (quote == null) Color.White else change, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text("Market Cap", color = muted, fontSize = 12.sp, maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        Text(cap, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("24h Volume", color = muted, fontSize = 12.sp, maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        Text(if (volume > 0.0) CompactMoney.cap(volume, currency) else "—", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (chart != null) {
                Image(chart, contentDescription = "Sparkline", modifier = Modifier.fillMaxWidth().height(48.dp), contentScale = ContentScale.FillBounds)
            }
        }
    }
}

@Composable
private fun MarketCapHomePreview(state: DeskState, snap: WidgetSnap, fillAlpha: Float) {
    val currency = state.settings.currency
    val btc = state.quotes.find { it.symbol.equals("BTC", true) }
    val xrp = state.quotes.find { it.symbol.equals("XRP", true) }
    val percentNumber = snap.secondary.removePrefix("+").removePrefix("-").removeSuffix("%").trim().toDoubleOrNull()
    val percent = if (percentNumber != null) String.format(Locale.US, "%.1f%%", kotlin.math.abs(percentNumber)) else snap.secondary.removePrefix("+").removePrefix("-")
    val change = Color(if (snap.up) 0xFF3DDC84 else 0xFFFF3B30)
    val muted = Color(0xFF9A9A9A)
    Box(
        Modifier.fillMaxWidth().height(118.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF121212).copy(alpha = fillAlpha)),
    ) {
        Column(Modifier.fillMaxSize().padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Moon Bags", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(12.dp))
                Icon(painterResource(R.drawable.ic_more), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(2.dp))
            Row(Modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(snap.primary, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text(percent + if (snap.up) " ▲" else " ▼", color = change, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("BITCOIN", color = muted, fontSize = 12.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if ((btc?.price ?: 0.0) > 0.0) cmcSpot(btc?.price ?: 0.0, currency) else "—",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("XRP", color = muted, fontSize = 12.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if ((xrp?.price ?: 0.0) > 0.0) cmcSpot(xrp?.price ?: 0.0, currency) else "—",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun widgetPlateAlpha(stored: Float): Float {
    val choices = floatArrayOf(0.94f, 0.92f, 0.90f, 0.88f, 0.86f)
    return choices.firstOrNull { kotlin.math.abs(it - stored) < 0.004f } ?: 0.94f
}

private fun wholeDollars(value: Double, currency: String): String {
    if (!value.isFinite() || value <= 0.0) return "—"
    return CompactMoney.symbol(currency) + String.format(Locale.US, "%,.0f", value)
}

private fun opaque(hex: String): String {
    val raw = hex.removePrefix("#")
    return if (raw.length >= 8) "#" + raw.takeLast(6) else if (raw.length == 6) "#$raw" else "#000000"
}

@Composable
private fun WidgetPreview(settings: UserSettings, config: WidgetConfigEntity?, snap: WidgetSnap) {
    val shape = RoundedCornerShape(settings.radiusDp.dp)
    val alpha = (1f - (listOf(6, 8, 10, 12, 14).firstOrNull { kotlin.math.abs((1f - it / 100f) - settings.widgetAlpha) < 0.004f } ?: 6) / 100f)
    val border = parseHex(settings.widgetBorder)
    val fill = parseHex(settings.widgetFill)
    Box(Modifier.fillMaxWidth().height(168.dp)) {
        Box(Modifier.matchParentSize().clip(shape)) {
            if (config != null && !config.backgroundPath.isNullOrBlank() && alpha > 0.004f) {
                AsyncImage(
                    model = File(config.backgroundPath),
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alpha = alpha,
                )
                if (settings.widgetTint) {
                    Box(Modifier.matchParentSize().background(border.copy(alpha = 0.45f * alpha)))
                }
            } else if (config?.acrylic == true) {
                val argb = android.graphics.Color.HSVToColor((alpha * 255).toInt(), floatArrayOf(config.acrylicHue, config.acrylicSat.coerceIn(0f, 1f), config.acrylicLight.coerceIn(0f, 1f)))
                Box(Modifier.matchParentSize().background(Color(argb)))
            } else {
                val base = if (fill.alpha > 0.004f) fill else Color(0xFF121212)
                Box(Modifier.matchParentSize().background(base.copy(alpha = alpha)))
            }
        }
        Box(Modifier.matchParentSize().border(settings.widgetStrokeDp.coerceIn(0.5f, 8f).dp, border, shape))
        Column(Modifier.padding(16.dp)) {
            Text(snap.title, color = Brass)
            Text(snap.primary, style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text(snap.secondary, color = if (snap.up) Up else Down)
            TrendLine(snap.spark, snap.up)
            snap.lines.forEach { Text("${it.first}  ${it.second}", color = Color.White) }
        }
    }
}

@Composable
private fun MemePicker(state: DeskState, vm: MoonViewModel) {
    var query by remember { mutableStateOf("") }
    var chain by remember { mutableStateOf("all") }
    var hits by remember { mutableStateOf<List<SearchCoinDto>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, chain) {
        kotlinx.coroutines.delay(250)
        hits = runCatching { vm.searchMemes(query, chain) }.getOrDefault(emptyList())
    }
    Text("Solana and Base memes", color = Brass)
    OutlinedTextField(query, { query = it }, label = { Text("Name or contract address") }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = chain == "all", onClick = { chain = "all" }, label = { Text("Both") })
        FilterChip(selected = chain == "solana", onClick = { chain = "solana" }, label = { Text("Solana") })
        FilterChip(selected = chain == "base", onClick = { chain = "base" }, label = { Text("Base") })
    }
    hits.forEach { hit ->
        OutlinedButton(
            onClick = {
                val target = state.widgets.find { it.kind == WidgetKinds.TILE || it.kind == WidgetKinds.PILL } ?: state.widgets.firstOrNull()
                if (target == null) return@OutlinedButton
                scope.launch { vm.pinMeme(target, hit) }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("${hit.name} · ${hit.chain} · ${CompactMoney.format(hit.marketCap, "usd")}")
        }
    }
}

@Composable
private fun AppPicker(onClose: () -> Unit, onPick: (String, String) -> Unit) {
    val context = LocalContext.current
    val apps = remember {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
        } else {
            context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }
        resolved
            .map { it.loadLabel(context.packageManager).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("Choose app") },
        text = {
            LazyColumn(Modifier.height(360.dp)) {
                items(apps, key = { it.second }) { (label, pkg) ->
                    TextButton(onClick = { onPick(pkg, label) }, modifier = Modifier.fillMaxWidth()) {
                        Text(label, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
    )
}

@Composable
private fun TrendLine(values: List<Double>, up: Boolean) {
    if (values.size < 2) return
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val min = values.min()
        val max = values.max().let { if (it == min) it + 1 else it }
        val path = Path()
        values.forEachIndexed { index, value ->
            val x = index / (values.size - 1f) * size.width
            val y = size.height - ((value - min) / (max - min)).toFloat() * size.height
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = if (up) Up else Down, style = Stroke(width = 4f, cap = StrokeCap.Round))
    }
}

@Composable
private fun BagsPage(state: DeskState, vm: MoonViewModel) {
    val currency = state.settings.currency
    val rows = state.holdings.map { holding ->
        val price = state.quotes.find { it.coinId == holding.coinId }?.price ?: 0.0
        holding to holding.amount * price
    }.sortedByDescending { it.second }
    val total = rows.sumOf { it.second }
    val hidden = state.settings.hideBalances
    val sub = parseHex(state.settings.subtextColor)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text("Net worth", color = Brass)
            Text(if (hidden) "••••" else CompactMoney.format(total, currency), style = MaterialTheme.typography.headlineLarge)
        }
        TextButton(onClick = { vm.patch { it.copy(hideBalances = !hidden) } }) { Text(if (hidden) "Show" else "Hide") }
    }
    var symbol by remember { mutableStateOf("BTC") }
    var amount by remember { mutableStateOf("") }
    OutlinedTextField(symbol, { symbol = it }, label = { Text("Ticker") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, modifier = Modifier.fillMaxWidth())
    Button(
        onClick = {
            val qty = amount.toDoubleOrNull()
            if (qty != null && qty > 0) vm.addManual(symbol, qty)
        },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = sub, contentColor = Color.White),
    ) { Text("Add holding", color = Color.White) }
    var chain by remember { mutableStateOf("eth") }
    var address by remember { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = chain == "eth", onClick = { chain = "eth" }, label = { Text("Ethereum") })
        FilterChip(selected = chain == "sol", onClick = { chain = "sol" }, label = { Text("Solana") })
    }
    OutlinedTextField(address, { address = it }, label = { Text("Public address") }, modifier = Modifier.fillMaxWidth())
    OutlinedButton(onClick = { vm.trackWallet(chain, address) }, modifier = Modifier.fillMaxWidth()) { Text("Fetch public balance") }
    rows.forEach { (holding, value) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("${holding.symbol}  ${holding.source}")
                Text(holding.label, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (hidden) "••••" else CompactMoney.format(value, currency))
                TextButton(onClick = { vm.removeHolding(holding.id) }) { Text("Remove") }
            }
        }
    }
}

@Composable
private fun SettingsPage(state: DeskState, vm: MoonViewModel, menu: String, onMenu: (String) -> Unit, onClose: () -> Unit) {
    val settings = state.settings
    val sub = parseHex(settings.subtextColor)
    val slider = parseHex(settings.sliderColor)
    val line = parseHex(settings.menuLine)
    val parent = settingsParent(menu)
    Column(Modifier.widthIn(max = 760.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (parent == null) onClose() else onMenu(parent) }) { Text(if (parent == null) "Close" else "Back", color = Color.White) }
            Text(settingsTitle(menu), color = Color.White, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(48.dp))
        }
        if (menu == "home") {
            SettingGroup(
                listOf(
                    "general" to "General",
                    "theme" to "Theme Settings",
                    "splash" to "Splash",
                    "tap" to "Widget tap",
                    "keys" to "CMC API Key",
                ),
                line,
                settings.settingsAlpha,
                onMenu,
            )
            MiGalUpgradeCard(settings.settingsAlpha, slider, sub)
        }
        if (menu == "general") {
            SettingPanel(settings.settingsAlpha) {
                Text("Fiat", color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("usd", "eur", "gbp", "jpy").forEach { code ->
                        FilterChip(selected = settings.currency == code, onClick = { vm.patch { it.copy(currency = code) } }, label = { Text(code.uppercase()) })
                    }
                }
                Text("Sync", color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 60).forEach { minutes ->
                        FilterChip(selected = settings.intervalMin == minutes, onClick = { vm.patch { it.copy(intervalMin = minutes) } }, label = { Text(if (minutes == 60) "1 hr" else "$minutes m") })
                    }
                }
                TextButton(onClick = { vm.patch { it.copy(hideBalances = !settings.hideBalances) } }) { Text(if (settings.hideBalances) "Balances hidden" else "Balances visible", color = Color.White) }
            }
        }
        if (menu == "theme") {
            SettingGroup(
                listOf(
                    "theme-cards" to "Cards",
                    "theme-search" to "Search",
                    "theme-background" to "Background",
                    "theme-text" to "Text",
                    "theme-corners" to "Corners",
                ),
                line,
                settings.settingsAlpha,
                onMenu,
            )
        }
        if (menu == "theme-cards") {
            SettingPanel(settings.settingsAlpha) {
                ToneControl("Card background", settings.cardColor) { value -> vm.patch { it.copy(cardColor = value) } }
                ThinSlider("Coin cards", (1f - settings.cardAlpha) * 100f, 0f..92f, slider, sub) { value ->
                    vm.patch { it.copy(cardAlpha = (1f - value / 100f).coerceIn(0.08f, 1f)) }
                }
                ThinSlider("Settings cards", (1f - settings.settingsAlpha) * 100f, 0f..92f, slider, sub) { value ->
                    vm.patch { it.copy(settingsAlpha = (1f - value / 100f).coerceIn(0.05f, 1f)) }
                }
                ToneControl("Divider", settings.menuLine) { value -> vm.patch { it.copy(menuLine = value) } }
            }
        }
        if (menu == "theme-search") {
            SettingPanel(settings.settingsAlpha) {
                ToneControl("Search pill", settings.searchPillColor) { value -> vm.patch { it.copy(searchPillColor = value) } }
                ToneControl("Search bar", settings.searchBarColor) { value -> vm.patch { it.copy(searchBarColor = value) } }
                ThinSlider("Pill border", settings.pillBorderAlpha * 100f, 0f..80f, slider, sub) { value ->
                    vm.patch { it.copy(pillBorderAlpha = (value / 100f).coerceIn(0f, 0.8f)) }
                }
            }
        }
        if (menu == "theme-background") {
            SettingPanel(settings.settingsAlpha) {
                MediaPick("Settings background", border = sub) { uri -> vm.importMedia(uri, "settings") { current, path -> current.copy(settingsPath = path) } }
                if (!settings.settingsPath.isNullOrBlank()) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { vm.patch { it.copy(settingsPath = null) } }) { Text("Remove background", color = Color.White) }
                    }
                }
            }
        }
        if (menu == "theme-text") {
            SettingPanel(settings.settingsAlpha) {
                ToneControl("Slider color", settings.sliderColor) { value -> vm.patch { it.copy(sliderColor = value) } }
                ToneControl("Subtext color", settings.subtextColor) { value -> vm.patch { it.copy(subtextColor = value) } }
                ThinSlider("Type", settings.fontScale, 0.9f..1.2f, slider, sub) { value -> vm.patch { it.copy(fontScale = value) } }
            }
        }
        if (menu == "theme-corners") {
            SettingPanel(settings.settingsAlpha) {
                ThinSlider("Corners", settings.radiusDp.toFloat(), 0f..36f, slider, sub) { value -> vm.patch { it.copy(radiusDp = value.toInt().coerceIn(0, 36)) } }
            }
        }
        if (menu == "splash") {
            SettingPanel(settings.settingsAlpha) {
                ThinSlider("Splash seconds", settings.splashSeconds.toFloat(), 1f..5f, slider, sub) { value -> vm.patch { it.copy(splashSeconds = value.toInt().coerceIn(1, 5)) } }
                MediaPick("Splash image or GIF") { uri -> vm.importMedia(uri, "splash") { current, path -> current.copy(splashPath = path) } }
                TextButton(onClick = { vm.patch { it.copy(splashPath = null) } }) { Text("Reset splash", color = sub) }
            }
        }
        if (menu == "tap") {
            var picking by remember { mutableStateOf(false) }
            BackHandler(enabled = picking) { picking = false }
            SettingPanel(settings.settingsAlpha) {
                Button(
                    onClick = { picking = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = sub, contentColor = Color.White),
                ) {
                    Text(if (settings.tapLabel.isBlank()) "Choose app" else "Opens ${settings.tapLabel}", color = Color.White)
                }
            }
            if (picking) {
                AppPicker(onClose = { picking = false }, onPick = { pkg, label ->
                    vm.patch { it.copy(tapPackage = pkg, tapLabel = label) }
                    picking = false
                })
            }
        }
        if (menu == "keys") {
            var draft by remember { mutableStateOf("") }
            var saved by remember { mutableStateOf(vm.currentCmcKey()) }
            SettingPanel(settings.settingsAlpha) {
                OutlinedTextField(
                    draft,
                    { draft = it },
                    label = { Text("CMC API Key") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Button(
                    onClick = {
                        vm.saveCmcKey(draft)
                        saved = draft.trim()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = sub, contentColor = Color.White),
                ) { Text("Save", color = Color.White) }
                if (saved.isNotBlank()) {
                    Text("Saved key", color = sub, fontSize = 12.sp)
                    Text(saved, color = Color.White, fontSize = 14.sp)
                    Button(
                        onClick = {
                            vm.saveCmcKey("")
                            saved = ""
                            draft = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = sub, contentColor = Color.White),
                    ) { Text("Delete", color = Color.White) }
                }
                Text("Leave this blank to use the built-in key.", color = sub, fontSize = 12.sp)
            }
        }
    }
}

private fun settingsParent(menu: String): String? = when {
    menu == "home" -> null
    menu.startsWith("theme-") -> "theme"
    else -> "home"
}

private fun settingsTitle(menu: String) = when (menu) {
    "home" -> "Settings"
    "theme" -> "Theme Settings"
    "theme-cards" -> "Cards"
    "theme-search" -> "Search"
    "theme-background" -> "Background"
    "theme-text" -> "Text"
    "theme-corners" -> "Corners"
    "general" -> "General"
    "splash" -> "Splash"
    "tap" -> "Widget tap"
    "keys" -> "CMC API Key"
    else -> "Settings"
}

@Composable
private fun SettingGroup(items: List<Pair<String, String>>, line: Color, alpha: Float, onClick: (String) -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = alpha.coerceIn(0.05f, 1f)))) {
        items.forEachIndexed { index, (id, title) ->
            Text(
                title,
                color = Color.White,
                modifier = Modifier.fillMaxWidth().clickable {
                    runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                    onClick(id)
                }.padding(16.dp),
            )
            if (index != items.lastIndex) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(line))
            }
        }
    }
}

@Composable
private fun SettingPanel(alpha: Float, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = alpha.coerceIn(0.05f, 1f))).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun MiGalUpgradeCard(alpha: Float, selector: Color, sub: Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var release by remember { mutableStateOf<MiGalRelease?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var percent by remember { mutableIntStateOf(0) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var awaitInstallPermission by remember { mutableStateOf(false) }
    fun dismiss() {
        downloadJob?.cancel()
        downloadJob = null
        downloading = false
        percent = 0
        awaitInstallPermission = false
        release = null
    }
    fun startDownload(item: MiGalRelease) {
        if (downloadJob?.isActive == true) return
        downloading = true
        percent = 0
        downloadJob = scope.launch {
            try {
                val file = downloadMiGalRelease(context, item.apkUrl) { percent = it }
                installDownloadedApk(context, file)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                downloading = false
                throw cancelled
            } catch (_: Exception) {
                note = "Download failed"
                downloading = false
                percent = 0
                awaitInstallPermission = false
                release = null
            }
        }
    }
    DisposableEffect(lifecycleOwner, awaitInstallPermission, release) {
        val observer = LifecycleEventObserver { _, event ->
            val pending = release
            if (event == Lifecycle.Event.ON_RESUME && awaitInstallPermission && pending != null && canInstallPackages(context)) {
                awaitInstallPermission = false
                startDownload(pending)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = alpha.coerceIn(0.05f, 1f)))
            .clickable(enabled = !busy) {
                if (busy) return@clickable
                busy = true
                note = ""
                scope.launch {
                    try {
                        val latest = fetchLatestMiGalRelease()
                        val installed = installedMiGalVersion(context)
                        if (releaseIsNewer(latest.tag, installed)) {
                            release = latest
                        } else {
                            note = "Moon Bags is up to date"
                        }
                    } catch (_: Exception) {
                        note = "Couldn't check"
                    } finally {
                        busy = false
                    }
                }
            }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Check for Upgrade", color = Color.White)
        if (busy) Text("Checking…", color = sub, fontSize = 12.sp)
        else if (note.isNotBlank()) Text(note, color = sub, fontSize = 12.sp)
    }
    val shown = release
    if (shown != null) {
        Dialog(
            onDismissRequest = { if (!downloading) dismiss() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(shown.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(shown.tag, color = sub, fontSize = 12.sp)
                    if (shown.notes.isNotBlank()) {
                        Text(
                            shown.notes,
                            color = Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                        )
                    }
                    if (downloading) {
                        Text("Downloading", color = Color.White)
                        Text("$percent%", color = selector)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (downloading) return@Button
                                if (!canInstallPackages(context)) {
                                    awaitInstallPermission = true
                                    openUnknownSources(context)
                                } else {
                                    startDownload(shown)
                                }
                            },
                            enabled = !downloading,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = sub, contentColor = Color.White),
                        ) { Text("Update", color = Color.White) }
                        Button(
                            onClick = { dismiss() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = sub, contentColor = Color.White),
                        ) { Text("Later", color = Color.White) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaPick(label: String, border: Color? = null, onUri: (android.net.Uri) -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        onUri(uri)
    }
    val stroke = border?.let { BorderStroke(1.dp, it) }
    if (stroke == null) {
        OutlinedButton(
            onClick = { picker.launch(samsungGalleryIntent(context)) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
        ) { Text(label, color = Color.White) }
    } else {
        OutlinedButton(
            onClick = { picker.launch(samsungGalleryIntent(context)) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            border = stroke,
        ) { Text(label, color = Color.White) }
    }
}
