@file:OptIn(androidx.glance.ExperimentalGlanceApi::class)

package com.moonbags.app.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.Spacer
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.moonbags.app.MainActivity
import com.moonbags.app.MoonBagsApp
import com.moonbags.app.R
import com.moonbags.app.data.local.GlobalEntity
import com.moonbags.app.data.local.HoldingEntity
import com.moonbags.app.data.local.MoonDatabase
import com.moonbags.app.data.local.QuoteEntity
import com.moonbags.app.data.local.WidgetConfigEntity
import com.moonbags.app.domain.CompactMoney
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object WidgetKinds {
    const val MCAP = "mcap"
    const val TILE = "tile"
    const val PILL = "pill"
    const val SPARK = "spark"
    const val SPARK_BAR = "sparkbar"
    const val WATCH = "watch"
    const val BOOK = "book"

    fun fromProvider(className: String): String = when {
        className.endsWith("SingleCoinReceiver") -> TILE
        className.endsWith("PillReceiver") -> PILL
        className.endsWith("SparklineBarReceiver") -> SPARK_BAR
        className.endsWith("SparklineReceiver") -> SPARK
        className.endsWith("WatchlistReceiver") -> WATCH
        className.endsWith("PortfolioReceiver") -> BOOK
        else -> MCAP
    }
}

data class WidgetSnap(
    val primary: String,
    val secondary: String,
    val up: Boolean,
    val title: String,
    val lines: List<Pair<String, String>>,
    val spark: List<Double>,
    val background: Bitmap?,
    val scrim: Float,
    val hidden: Boolean,
    val alpha: Float = 0.7f,
    val tapPackage: String = "",
    val acrylic: Boolean = false,
    val acrylicHue: Float = 220f,
    val acrylicSat: Float = 0.55f,
    val acrylicLight: Float = 0.18f,
    val border: Color = Color(0xFFD0BCFF),
    val fill: Color = Color.Transparent,
    val refreshNote: String = "",
    val cornerDp: Int = 22,
    val strokeDp: Float = 2f,
)

private fun plateAlpha(stored: Float): Float {
    val choices = floatArrayOf(0.94f, 0.92f, 0.90f, 0.88f, 0.86f)
    return choices.firstOrNull { kotlin.math.abs(it - stored) < 0.004f } ?: 0.94f
}

private fun widgetFill(alpha: Float) = Color(0xFF121212).copy(alpha = alpha)
private val Paper = Color(0xFFEFE8DC)
private val White = Color(0xFFFFFFFF)
private val Ink = Color(0xFF1D1B20)
private val UpColor = Color(0xFF3DDC84)
private val DownColor = Color(0xFFFF4D4D)

object WidgetSnapshots {
    suspend fun load(context: Context, glanceId: GlanceId, kind: String): WidgetSnap {
        val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        return loadId(context, id, kind)
    }

    suspend fun loadId(context: Context, id: Int, kind: String): WidgetSnap {
        val graph = (context.applicationContext as MoonBagsApp).graph
        val settings = graph.settings.flow.first()
        val existing = graph.db.widgets().get(id)
        val savedCoin = context.getSharedPreferences("widget_coins", android.content.Context.MODE_PRIVATE)
            .getString("coin_$id", null)
        val defaultCoin = if (kind == WidgetKinds.SPARK || kind == WidgetKinds.SPARK_BAR) "" else "bitcoin"
        val config = (existing ?: WidgetConfigEntity(
            appWidgetId = id,
            kind = kind,
            coinId = savedCoin ?: defaultCoin,
            showPrice = kind != WidgetKinds.TILE && kind != WidgetKinds.MCAP,
            backgroundPath = null,
            scrim = settings.scrim,
            hidden = false,
            alpha = 0.7f,
        )).let { base ->
            if (!savedCoin.isNullOrBlank() && base.coinId != savedCoin) base.copy(coinId = savedCoin) else base
        }
        val live = runCatching { graph.market.liveGlobal() }.getOrNull()
        val storedGlobal = graph.db.market().global(settings.currency)
        val global = if (live != null) {
            val fresh = com.moonbags.app.data.local.GlobalEntity(settings.currency, live.first, live.second, live.third, System.currentTimeMillis())
            runCatching { graph.db.market().upsertGlobal(fresh) }
            fresh
        } else storedGlobal
        val stored = graph.db.market().quotes().filter { it.currency == settings.currency }
        val spots = runCatching { graph.market.freshCmc(settings.currency, stored.map { it.symbol to it.coinId }) }.getOrDefault(emptyMap())
        val quotes = stored.map { quote ->
            val spot = spots[quote.symbol.uppercase()] ?: return@map quote
            if (spot.first <= 0.0) quote else quote.copy(
                price = spot.first,
                change24h = spot.second,
                marketCap = if (spot.third > 0.0) spot.third else quote.marketCap,
            )
        }.map { quote ->
            if ((quote.coinId.startsWith("cmc-") || quote.coinId.startsWith("dex")) && quote.sparkline.isBlank()) {
                val spark = runCatching { graph.market.memeSpark(quote.coinId) }.getOrDefault("")
                if (spark.isNotBlank()) quote.copy(sparkline = spark) else quote
            } else quote
        }
        val holdings = graph.db.holdings().all()
        val raw = graph.media.decodeForWidget(config.backgroundPath, 640)
        val tint = runCatching { android.graphics.Color.parseColor(settings.widgetBorder) }.getOrDefault(0xFF3A3842.toInt())
        val plate = plateAlpha(settings.widgetAlpha)
        val background = raw?.let { widgetPlate(it, tint, plate, settings.widgetTint) }
        val coin = graph.db.market().quotes().find { it.coinId == config.coinId }
        val cmcLine = runCatching {
            parseCmcLine(graph.market.geckoSparkline(config.coinId, coin?.symbol.orEmpty(), coin?.name.orEmpty()))
        }.getOrDefault(emptyList())
        return render(config, settings.currency, settings.hideBalances, global, quotes, holdings, background)
            .copy(
                spark = cmcLine,
                alpha = plate,
                tapPackage = settings.tapPackage,
                acrylic = config.acrylic,
                acrylicHue = config.acrylicHue,
                acrylicSat = config.acrylicSat,
                acrylicLight = config.acrylicLight,
                border = runCatching { Color(android.graphics.Color.parseColor(settings.widgetBorder)) }.getOrDefault(Color(0xFFD0BCFF)),
                fill = runCatching { Color(android.graphics.Color.parseColor(settings.widgetFill)) }.getOrDefault(Color.Transparent),
                refreshNote = readRefreshNote(context),
                cornerDp = settings.radiusDp.coerceIn(0, 48),
                strokeDp = settings.widgetStrokeDp.coerceIn(0.5f, 8f),
            )
    }
}

fun render(
    config: WidgetConfigEntity,
    currency: String,
    hideAll: Boolean,
    global: GlobalEntity?,
    quotes: List<QuoteEntity>,
    holdings: List<HoldingEntity>,
    background: Bitmap?,
): WidgetSnap {
    val coin = quotes.find { it.coinId == config.coinId }
    val hidden = config.kind == WidgetKinds.BOOK && (config.hidden || hideAll)
    fun money(value: Double) = if (hidden) "••••" else CompactMoney.format(value, currency)
    return when (config.kind) {
        WidgetKinds.TILE -> WidgetSnap(
            primary = if (config.showPrice && !config.coinId.startsWith("cmc-")) cmcSpot(coin?.price ?: 0.0, currency) else money(coin?.marketCap ?: 0.0),
            secondary = coin?.symbol ?: "",
            up = (coin?.change24h ?: 0.0) >= 0,
            title = if (config.coinId.startsWith("cmc-")) coin?.name ?: "Meme" else coin?.symbol ?: "COIN",
            lines = emptyList(),
            spark = parseSpark(coin?.sparkline),
            background = background,
            scrim = config.scrim,
            hidden = hidden,
        )
        WidgetKinds.PILL, WidgetKinds.SPARK, WidgetKinds.SPARK_BAR -> WidgetSnap(
            primary = cmcSpot(coin?.price ?: 0.0, currency),
            secondary = CompactMoney.percent(coin?.change24h ?: 0.0),
            up = (coin?.change24h ?: 0.0) >= 0,
            title = coin?.symbol ?: "COIN",
            lines = emptyList(),
            spark = parseSpark(coin?.sparkline),
            background = background,
            scrim = config.scrim,
            hidden = hidden,
        )
        WidgetKinds.WATCH -> WidgetSnap(
            primary = "",
            secondary = "",
            up = true,
            title = "Watchlist",
            lines = quotes.take(8).map { it.symbol to cmcSpot(it.price, currency) },
            spark = emptyList(),
            background = background,
            scrim = config.scrim,
            hidden = hidden,
        )
        WidgetKinds.BOOK -> {
            val valued = holdings.map { holding ->
                val price = quotes.find { it.coinId == holding.coinId }?.price ?: 0.0
                holding.symbol to holding.amount * price
            }.sortedByDescending { it.second }
            WidgetSnap(
                primary = money(valued.sumOf { it.second }),
                secondary = "net worth",
                up = true,
                title = "Moon bags",
                lines = valued.take(3).map { it.first to money(it.second) },
                spark = emptyList(),
                background = background,
                scrim = config.scrim,
                hidden = hidden,
            )
        }
        else -> WidgetSnap(
            primary = CompactMoney.cap(global?.marketCap ?: 0.0, currency),
            secondary = CompactMoney.percent(global?.change24h ?: 0.0),
            up = (global?.change24h ?: 0.0) >= 0,
            title = "Total market cap",
            lines = emptyList(),
            spark = parseSpark(quotes.find { it.coinId == "bitcoin" }?.sparkline ?: coin?.sparkline),
            background = background,
            scrim = config.scrim,
            hidden = hidden,
            alpha = config.alpha,
        )
    }
}

private fun parseSpark(raw: String?): List<Double> {
    if (raw.isNullOrBlank()) return emptyList()
    val all = raw.split(",").mapNotNull { it.toDoubleOrNull() }.filter { it.isFinite() && it > 0.0 }
    val cleaned = smoothSpark(all)
    if (cleaned.size <= 48) return cleaned
    val step = cleaned.size / 48
    return cleaned.filterIndexed { index, _ -> index % step == 0 }
}

internal fun cmcSpot(value: Double, currency: String): String {
    if (value.isNaN() || value.isInfinite() || value == 0.0) return "—"
    val symbol = CompactMoney.symbol(currency)
    val abs = kotlin.math.abs(value)
    val text = when {
        currency.equals("jpy", true) && abs >= 1.0 -> String.format(java.util.Locale.US, "%,.0f", abs)
        abs >= 1.0 -> String.format(java.util.Locale.US, "%,.2f", abs)
        abs >= 0.01 -> String.format(java.util.Locale.US, "%.4f", abs)
        abs >= 0.0001 -> String.format(java.util.Locale.US, "%.6f", abs)
        else -> String.format(java.util.Locale.US, "%.8f", abs).trimEnd('0').trimEnd('.')
    }
    return (if (value < 0) "-" else "") + symbol + text
}

fun frameBitmap(width: Int, height: Int, color: Int, stroke: Float, radius: Float): Bitmap {
    val w = width.coerceAtLeast(8)
    val h = height.coerceAtLeast(8)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val half = (stroke / 2f).coerceAtLeast(0.5f)
    val rect = RectF(half, half, w - half, h - half)
    val corner = (radius - half).coerceIn(0f, minOf(rect.width(), rect.height()) / 2f)
    val path = Path().apply { addRoundRect(rect, corner, corner, Path.Direction.CW) }
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        this.color = color
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        isDither = true
    })
    return out.freeze()
}

private fun acrylicColor(hue: Float, sat: Float, light: Float, alpha: Float): Color {
    val argb = android.graphics.Color.HSVToColor(
        (alpha.coerceIn(0f, 1f) * 255).toInt(),
        floatArrayOf(hue, sat.coerceIn(0f, 1f), light.coerceIn(0f, 1f)),
    )
    return Color(argb)
}

fun widgetPlate(image: Bitmap, tint: Int, alpha: Float, tintOn: Boolean): Bitmap {
    val width = 320
    val height = 180
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val strength = alpha.coerceIn(0f, 1f)
    val scale = maxOf(width / image.width.toFloat(), height / image.height.toFloat())
    val drawnWidth = image.width * scale
    val drawnHeight = image.height * scale
    val left = (width - drawnWidth) / 2f
    val top = (height - drawnHeight) / 2f
    canvas.drawBitmap(
        image,
        null,
        android.graphics.RectF(left, top, left + drawnWidth, top + drawnHeight),
        Paint(Paint.ANTI_ALIAS_FLAG).apply { this.alpha = (strength * 255).toInt() },
    )
    if (tintOn) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply {
            color = tint
            this.alpha = (strength * 0.45f * 255).toInt()
        })
    }
    return out.freeze()
}

private fun Bitmap.freeze(): Bitmap {
    val software = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this
    return if (software.isMutable) software.copy(Bitmap.Config.ARGB_8888, false) else software
}

private fun parseCmcLine(raw: String?): List<Double> {
    if (raw.isNullOrBlank()) return emptyList()
    val points = raw.split(",").mapNotNull { it.toDoubleOrNull() }.filter { it.isFinite() && it > 0.0 }
    return if (points.size >= 2) points else emptyList()
}

fun edgeSparkBitmap(values: List<Double>, up: Boolean, width: Int, height: Int, strokePx: Float): Bitmap {
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(8), height.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(0xFF121212.toInt())
    val points = values.filter { it.isFinite() && it > 0.0 }
    if (points.size < 2) return bitmap.freeze()
    val min = points.min()
    val max = points.max().let { if (it == min) it + 1 else it }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (up) 0xFF3DDC84.toInt() else 0xFFFF3B30.toInt()
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val top = strokePx / 2f
    val bottom = bitmap.height - strokePx / 2f
    val path = Path()
    points.forEachIndexed { index, value ->
        val x = index / (points.size - 1f) * (bitmap.width - 1f)
        val y = top + ((1f - ((value - min) / (max - min)).toFloat()) * (bottom - top))
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    canvas.drawPath(path, paint)
    return bitmap.freeze()
}

fun sparkBitmap(values: List<Double>, up: Boolean, width: Int = 280, height: Int = 120, strokePx: Float = 3.5f, raw: Boolean = false, fill: Boolean = false): Bitmap {
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(8), height.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
    val points = if (raw) values.filter { it.isFinite() && it > 0.0 } else smoothSpark(values)
    if (points.size < 2) return bitmap.freeze()
    val min = points.min()
    val max = points.max().let { if (it == min) it + 1 else it }
    val color = if (up) 0xFF3DDC84.toInt() else 0xFFFF4D4D.toInt()
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    val pad = strokePx + 1f
    val padX = if (raw || fill) 0f else pad
    val padY = if (fill) strokePx else if (raw) 0f else pad
    val band = if (raw && !fill) minOf(bitmap.height * 0.22f, 28f).coerceAtLeast(16f) else bitmap.height - padY * 2
    val top = if (raw && !fill) bitmap.height - band else padY
    val bottom = if (raw && !fill) (bitmap.height - 1f) else bitmap.height - padY
    val innerW = (bitmap.width - padX * 2 - 1f).coerceAtLeast(1f)
    val innerH = (bottom - top).coerceAtLeast(1f)
    val path = Path()
    points.forEachIndexed { index, value ->
        val x = padX + index / (points.size - 1f) * innerW
        val y = top + ((1f - ((value - min) / (max - min)).toFloat()) * innerH)
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    Canvas(bitmap).drawPath(path, stroke)
    return bitmap.freeze()
}

private fun smoothSpark(values: List<Double>): List<Double> {
    val finite = values.filter { it.isFinite() && it > 0.0 }
    if (finite.size < 2) return finite
    val sorted = finite.sorted()
    val median = sorted[sorted.size / 2]
    val kept = if (median <= 0.0) finite else finite.filter { value ->
        val ratio = value / median
        ratio in 0.2..5.0
    }
    val source = if (kept.size >= 2) kept else finite
    if (source.size < 3) return source
    return source.mapIndexed { index, value ->
        val prev = source[(index - 1).coerceAtLeast(0)]
        val next = source[(index + 1).coerceAtMost(source.lastIndex)]
        (prev + value + next) / 3.0
    }
}

private fun clipToWidget(source: Bitmap, width: Int, height: Int, radius: Float): Bitmap {
    val out = Bitmap.createBitmap(width.coerceAtLeast(8), height.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val path = Path().apply {
        addRoundRect(RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), radius, radius, Path.Direction.CW)
    }
    canvas.clipPath(path)
    canvas.drawBitmap(source, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG))
    return out.freeze()
}

@Composable
private fun Chrome(
    snap: WidgetSnap,
    eye: Boolean = false,
    showTitle: Boolean = true,
    tapBody: Boolean = true,
    clipBackground: Boolean = false,
    contentPadding: androidx.compose.ui.unit.Dp = 16.dp,
    showRefresh: Boolean = true,
    underlay: @Composable () -> Unit = {},
    body: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    val open = launchAction(context, snap.tapPackage)
    val size = LocalSize.current
    val density = context.resources.displayMetrics.density
    val cornerDp = snap.cornerDp.coerceIn(0, 48)
    val systemRadiusPx = if (android.os.Build.VERSION.SDK_INT >= 31) {
        runCatching { context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) }.getOrDefault(0f)
    } else {
        0f
    }
    val cornerPx = maxOf(cornerDp * density, systemRadiusPx)
    val outlineDp = (cornerPx / density).coerceAtLeast(0f)
    val widthPx = (size.width.value * density).toInt().coerceAtLeast(8)
    val heightPx = (size.height.value * density).toInt().coerceAtLeast(8)
    val stroke = snap.strokeDp.coerceIn(0.5f, 8f) * density
    val frame = frameBitmap(
        widthPx,
        heightPx,
        android.graphics.Color.argb((snap.border.alpha * 255).toInt().coerceIn(0, 255), (snap.border.red * 255).toInt(), (snap.border.green * 255).toInt(), (snap.border.blue * 255).toInt()),
        stroke,
        cornerPx,
    )
    val plate = snap.background?.let { raw -> clipToWidget(raw, widthPx, heightPx, cornerPx) }
    Box(
        modifier = run {
            val base = GlanceModifier.fillMaxSize().cornerRadius(outlineDp.dp)
            if (open != null) base.quietClick(open) else base
        },
    ) {
        if (plate != null) {
            Image(provider = ImageProvider(plate), contentDescription = null, modifier = GlanceModifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        } else if (snap.acrylic) {
            Box(modifier = GlanceModifier.fillMaxSize().background(ColorProvider(acrylicColor(snap.acrylicHue, snap.acrylicSat, snap.acrylicLight, snap.alpha)))) {}
        } else {
            val fill = if (snap.fill.alpha > 0.004f) snap.fill.copy(alpha = snap.alpha) else widgetFill(snap.alpha)
            Box(modifier = GlanceModifier.fillMaxSize().background(ColorProvider(fill))) {}
        }
        underlay()
        Image(provider = ImageProvider(frame), contentDescription = null, modifier = GlanceModifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        if (snap.spark.size > 1) {
            val chart = sparkBitmap(
                snap.spark,
                snap.up,
                widthPx,
                heightPx,
                1.5f,
                raw = true,
            )
            Image(
                provider = ImageProvider(chart),
                contentDescription = "CoinMarketCap trend",
                modifier = GlanceModifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
            )
        }
        Column(modifier = GlanceModifier.fillMaxSize().padding(contentPadding)) {
            if (showTitle) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (snap.title.isNotBlank()) {
                        Text(
                            snap.title,
                            modifier = GlanceModifier.defaultWeight(),
                            style = TextStyle(color = ColorProvider(White), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                    if (eye) {
                        Image(
                            provider = ImageProvider(if (snap.hidden) R.drawable.ic_eye_off else R.drawable.ic_eye),
                            contentDescription = "Toggle privacy",
                            modifier = GlanceModifier.size(18.dp).quietClick(privacyClick()),
                        )
                    }
                }
            }
            OpenBody(if (tapBody) open else null, body)
            if (showRefresh) RefreshFoot(snap.refreshNote)
        }
    }
}

private fun launchAction(context: Context, pkg: String): Action? {
    val name = pkg.trim()
    if (name.isBlank()) return null
    val intent = context.packageManager.getLaunchIntentForPackage(name) ?: return null
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    val options = android.app.ActivityOptions.makeBasic().toBundle()
    return actionStartActivity(intent, androidx.glance.action.actionParametersOf(), options)
}

private fun GlanceModifier.quietClick(action: Action): GlanceModifier =
    clickable(action, R.drawable.widget_no_ripple)

@Composable
private fun ColumnScope.OpenBody(open: Action?, body: @Composable ColumnScope.() -> Unit) {
    val modifier = GlanceModifier.fillMaxWidth().defaultWeight()
    if (open == null) Column(modifier) { body() } else Column(modifier.quietClick(open)) { body() }
}

private fun refreshClick() = actionRunCallback<RefreshAction>()
private fun privacyClick() = actionRunCallback<TogglePrivacyAction>()

@Composable
private fun RefreshFoot(note: String, wide: Boolean = true) {
    Row(
        modifier = if (wide) GlanceModifier.fillMaxWidth() else GlanceModifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (note.isNotBlank()) {
            Text(note, style = TextStyle(color = ColorProvider(Color(0xFFEFE8DC).copy(alpha = 0.65f)), fontSize = 10.sp))
        }
        if (wide) Spacer(modifier = GlanceModifier.defaultWeight())
        Image(
            provider = ImageProvider(R.drawable.ic_refresh),
            contentDescription = if (note.isBlank()) "Refresh" else note,
            modifier = GlanceModifier.size(18.dp).background(ColorProvider(Color.Transparent)).quietClick(refreshClick()),
            colorFilter = androidx.glance.ColorFilter.tint(ColorProvider(Color(0xFFE8E6E6).copy(alpha = 0.65f))),
        )
    }
}

class TotalMarketCapWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetSnapshots.load(context, id, WidgetKinds.MCAP)
        val graph = (context.applicationContext as MoonBagsApp).graph
        val settings = graph.settings.flow.first()
        val spots = runCatching {
            graph.market.freshCmc(settings.currency, listOf("BTC" to "bitcoin", "XRP" to "ripple"))
        }.getOrDefault(emptyMap())
        val stored = graph.db.market().quotes()
        val btcSpot = spots["BTC"]
        val xrpSpot = spots["XRP"]
        val btcStored = stored.find { it.symbol.equals("BTC", true) }
        val xrpStored = stored.find { it.symbol.equals("XRP", true) }
        val btc = btcSpot?.first?.takeIf { it > 0.0 } ?: btcStored?.price ?: 0.0
        val xrp = xrpSpot?.first?.takeIf { it > 0.0 } ?: xrpStored?.price ?: 0.0
        val btcChange = btcSpot?.second ?: btcStored?.change24h
        val xrpChange = xrpSpot?.second ?: xrpStored?.change24h
        val percentNumber = snap.secondary.removePrefix("+").removePrefix("-").removeSuffix("%").trim().toDoubleOrNull()
        val percent = if (percentNumber != null) {
            String.format(java.util.Locale.US, "%.1f%%", kotlin.math.abs(percentNumber))
        } else {
            snap.secondary.removePrefix("+").removePrefix("-")
        }
        provideContent {
            MarketCapCard(
                cap = snap.primary,
                percent = percent,
                up = snap.up,
                bitcoin = if (btc > 0.0) cmcSpot(btc, settings.currency) else "—",
                xrp = if (xrp > 0.0) cmcSpot(xrp, settings.currency) else "—",
                bitcoinUp = (btcChange ?: 0.0) >= 0.0,
                xrpUp = (xrpChange ?: 0.0) >= 0.0,
                showBitcoinArrow = btc > 0.0 && btcChange != null,
                showXrpArrow = xrp > 0.0 && xrpChange != null,
                fillAlpha = snap.alpha,
                tapPackage = snap.tapPackage,
            )
        }
    }
}

@Composable
private fun MarketCapCard(
    cap: String,
    percent: String,
    up: Boolean,
    bitcoin: String,
    xrp: String,
    bitcoinUp: Boolean,
    xrpUp: Boolean,
    showBitcoinArrow: Boolean,
    showXrpArrow: Boolean,
    fillAlpha: Float,
    tapPackage: String,
) {
    val open = launchAction(LocalContext.current, tapPackage)
    val widgets = actionStartActivity(
        Intent(LocalContext.current, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("open_widgets", true),
        androidx.glance.action.actionParametersOf(),
        android.app.ActivityOptions.makeBasic().toBundle(),
    )
    val muted = Color(0xFF9A9A9A)
    val change = Color(if (up) 0xFF3DDC84 else 0xFFFF3B30)
    val plate = GlanceModifier
        .fillMaxSize()
        .cornerRadius(18.dp)
        .background(ColorProvider(widgetFill(fillAlpha)))
    Box(modifier = if (open != null) plate.quietClick(open) else plate) {
        Column(modifier = GlanceModifier.fillMaxSize().padding(10.dp)) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Moon Bags",
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(color = ColorProvider(White), fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Image(
                    provider = ImageProvider(R.drawable.ic_refresh),
                    contentDescription = "Refresh",
                    modifier = GlanceModifier.size(18.dp).background(ColorProvider(Color.Transparent)).quietClick(refreshClick()),
                    colorFilter = androidx.glance.ColorFilter.tint(ColorProvider(White)),
                )
                Spacer(modifier = GlanceModifier.width(12.dp))
                Image(
                    provider = ImageProvider(R.drawable.ic_more),
                    contentDescription = "Widget settings",
                    modifier = GlanceModifier.size(18.dp).quietClick(widgets),
                    colorFilter = androidx.glance.ColorFilter.tint(ColorProvider(White)),
                )
            }
            Spacer(modifier = GlanceModifier.height(2.dp))
            Row(modifier = GlanceModifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = GlanceModifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    Text(cap, style = TextStyle(color = ColorProvider(White), fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                }
                Spacer(modifier = GlanceModifier.width(8.dp))
                Box(modifier = GlanceModifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    Text(
                        percent + if (up) " ▲" else " ▼",
                        style = TextStyle(color = ColorProvider(change), fontSize = 15.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                    )
                }
            }
            Spacer(modifier = GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text("BITCOIN", style = TextStyle(color = ColorProvider(muted), fontSize = 12.sp), maxLines = 1)
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(bitcoin, style = TextStyle(color = ColorProvider(White), fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                        if (showBitcoinArrow) {
                            Spacer(modifier = GlanceModifier.width(4.dp))
                            Text(
                                if (bitcoinUp) "▲" else "▼",
                                style = TextStyle(color = ColorProvider(Color(if (bitcoinUp) 0xFF3DDC84 else 0xFFFF3B30)), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(modifier = GlanceModifier.width(16.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text("XRP", style = TextStyle(color = ColorProvider(muted), fontSize = 12.sp), maxLines = 1)
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(xrp, style = TextStyle(color = ColorProvider(White), fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                        if (showXrpArrow) {
                            Spacer(modifier = GlanceModifier.width(4.dp))
                            Text(
                                if (xrpUp) "▲" else "▼",
                                style = TextStyle(color = ColorProvider(Color(if (xrpUp) 0xFF3DDC84 else 0xFFFF3B30)), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

class SingleCoinWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetSnapshots.load(context, id, WidgetKinds.TILE)
        val chart = sparkBitmap(snap.spark, snap.up, 240, 72, 2f)
        provideContent {
            val open = launchAction(LocalContext.current, snap.tapPackage)
            val size = LocalSize.current
            val tight = size.width < 220.dp || size.height < 72.dp
            val roomy = size.width >= 300.dp && size.height >= 84.dp
            val chartWidth = when {
                tight -> 72.dp
                roomy -> 132.dp
                else -> 84.dp
            }
            Chrome(snap, showTitle = false, tapBody = false, contentPadding = if (tight) 8.dp else if (roomy) 14.dp else 12.dp) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val body = GlanceModifier.defaultWeight().background(ColorProvider(Color.Transparent))
                    Column(modifier = if (open != null) body.quietClick(open) else body) {
                        Text(snap.title, style = TextStyle(color = ColorProvider(Paper), fontSize = if (tight) 11.sp else if (roomy) 18.sp else 13.sp, fontWeight = FontWeight.Bold))
                        Text(snap.primary, style = TextStyle(color = ColorProvider(White), fontSize = if (roomy) 16.sp else 12.sp))
                    }
                    if (snap.spark.size > 1) {
                        val chartMod = GlanceModifier.width(chartWidth).height(if (roomy) 44.dp else 32.dp).background(ColorProvider(Color.Transparent))
                        Image(
                            provider = ImageProvider(chart),
                            contentDescription = "Trend",
                            modifier = if (open != null) chartMod.quietClick(open) else chartMod,
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                }
            }
        }
    }
}

class PillWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetSnapshots.load(context, id, WidgetKinds.PILL)
        provideContent {
            val open = launchAction(LocalContext.current, snap.tapPackage)
            Chrome(snap, showTitle = false, tapBody = false, showRefresh = false, contentPadding = 8.dp) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val body = GlanceModifier.defaultWeight()
                    Column(modifier = if (open != null) body.quietClick(open) else body) {
                        Text(snap.title, style = TextStyle(color = ColorProvider(White), fontSize = 8.8.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                        Text(snap.primary, style = TextStyle(color = ColorProvider(Paper), fontSize = 14.4.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    }
                    Text(snap.secondary, style = TextStyle(color = ColorProvider(if (snap.up) UpColor else DownColor), fontSize = 10.4.sp), maxLines = 1)
                    RefreshFoot(snap.refreshNote, wide = false)
                }
            }
        }
    }
}

private data class CoinCard(
    val name: String,
    val price: String,
    val percent: String,
    val up: Boolean,
    val cap: String,
    val volume: String,
    val spark: List<Double>,
)

private suspend fun loadCoinCard(context: Context, glanceId: GlanceId, snap: WidgetSnap): CoinCard {
    val graph = (context.applicationContext as MoonBagsApp).graph
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
    val savedCoin = context.getSharedPreferences("widget_coins", Context.MODE_PRIVATE).getString("coin_$appWidgetId", null)
    val coinId = graph.db.widgets().get(appWidgetId)?.coinId?.takeIf { it.isNotBlank() }
        ?: savedCoin?.takeIf { it.isNotBlank() }
        ?: ""
    if (coinId.isBlank()) {
        return CoinCard(name = "Choose coin", price = "—", percent = "—", up = true, cap = "—", volume = "—", spark = emptyList())
    }
    val quote = graph.db.market().quotes().find { it.coinId == coinId }
    val currency = quote?.currency?.ifBlank { "usd" } ?: "usd"
    val fetched = runCatching { graph.market.screenerVolume(coinId) }.getOrDefault(0.0)
    val stored = graph.market.cardVolumes.value[coinId] ?: quote?.volume24h ?: 0.0
    val facts = when {
        fetched > 0.0 -> fetched
        coinId.startsWith("dex") -> stored
        else -> {
            val listed = runCatching { graph.market.widgetVolume(coinId, quote?.symbol.orEmpty(), quote?.name.orEmpty()) }.getOrDefault(0.0)
            if (listed > 0.0) listed else stored
        }
    }
    val name = quote?.name?.ifBlank { null } ?: snap.title
    val percentNumber = snap.secondary.removePrefix("+").removePrefix("-").removeSuffix("%").toDoubleOrNull()
    val percent = if (percentNumber != null) String.format(java.util.Locale.US, "%.1f%%", kotlin.math.abs(percentNumber)) else snap.secondary.removePrefix("+").removePrefix("-")
    val spark = if (snap.spark.size > 1) snap.spark else parseCmcLine(runCatching { graph.market.geckoSparkline(coinId, quote?.symbol.orEmpty(), name) }.getOrDefault(""))
    return CoinCard(
        name = name,
        price = snap.primary,
        percent = percent,
        up = snap.up,
        cap = cardDollars(quote?.marketCap ?: 0.0, currency),
        volume = CompactMoney.cap(facts, currency),
        spark = spark,
    )
}

private fun cardDollars(value: Double, currency: String): String {
    if (!value.isFinite() || value <= 0.0) return "—"
    return CompactMoney.symbol(currency) + String.format(java.util.Locale.US, "%,.0f", value)
}

@Composable
private fun CoinCardLayout(card: CoinCard, fillAlpha: Float, tapPackage: String) {
    val context = LocalContext.current
    val tap = launchAction(context, tapPackage)
    val widgets = actionStartActivity(
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("open_widgets", true),
        androidx.glance.action.actionParametersOf(),
        android.app.ActivityOptions.makeBasic().toBundle(),
    )
    val muted = Color(0xFF9A9A9A)
    val change = Color(if (card.up) 0xFF3DDC84 else 0xFFFF3B30)
    val plate = GlanceModifier
        .fillMaxSize()
        .cornerRadius(18.dp)
        .background(ColorProvider(widgetFill(fillAlpha)))
    Box(modifier = if (tap != null) plate.quietClick(tap) else plate) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
        Column(modifier = GlanceModifier.fillMaxWidth().padding(10.dp)) {
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        card.name,
                        modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(color = ColorProvider(White), fontSize = 15.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                    Image(
                        provider = ImageProvider(R.drawable.ic_refresh),
                        contentDescription = "Refresh",
                        modifier = GlanceModifier.size(18.dp).background(ColorProvider(Color.Transparent)).quietClick(refreshClick()),
                        colorFilter = androidx.glance.ColorFilter.tint(ColorProvider(White)),
                    )
                    Spacer(modifier = GlanceModifier.width(12.dp))
                    Image(
                        provider = ImageProvider(R.drawable.ic_more),
                        contentDescription = "Widget settings",
                        modifier = GlanceModifier.size(18.dp).quietClick(widgets),
                        colorFilter = androidx.glance.ColorFilter.tint(ColorProvider(White)),
                    )
                }
                Spacer(modifier = GlanceModifier.height(2.dp))
                Row(modifier = GlanceModifier.height(26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = GlanceModifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                        Text(card.price, style = TextStyle(color = ColorProvider(White), fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    }
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Box(modifier = GlanceModifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                        Text(
                            card.percent + if (card.up) " ▲" else " ▼",
                            style = TextStyle(color = ColorProvider(change), fontSize = 15.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(modifier = GlanceModifier.height(8.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text("Market Cap", style = TextStyle(color = ColorProvider(muted), fontSize = 12.sp), maxLines = 1)
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(card.cap, style = TextStyle(color = ColorProvider(White), fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                }
                Spacer(modifier = GlanceModifier.width(16.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text("24h Volume", style = TextStyle(color = ColorProvider(muted), fontSize = 12.sp), maxLines = 1)
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(card.volume, style = TextStyle(color = ColorProvider(White), fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                }
            }
        }
        Spacer(modifier = GlanceModifier.defaultWeight())
        if (card.spark.size >= 2) {
            val size = LocalSize.current
            val density = LocalContext.current.resources.displayMetrics.density
            val chart = edgeSparkBitmap(
                card.spark,
                card.up,
                minOf(512, (size.width.value * density).toInt().coerceAtLeast(32)),
                (48f * density).toInt().coerceIn(40, 240),
                2f * density,
            )
            Image(
                provider = ImageProvider(chart),
                contentDescription = "Sparkline",
                modifier = GlanceModifier.fillMaxWidth().height(48.dp),
                contentScale = ContentScale.FillBounds,
            )
        }
        }
    }
}

class SparklineWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetSnapshots.load(context, id, WidgetKinds.SPARK)
        val card = loadCoinCard(context, id, snap)
        provideContent { CoinCardLayout(card, snap.alpha, snap.tapPackage) }
    }
}

class SparklineBarWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetSnapshots.load(context, id, WidgetKinds.SPARK_BAR)
        val card = loadCoinCard(context, id, snap)
        provideContent { CoinCardLayout(card, snap.alpha, snap.tapPackage) }
    }
}

class WatchlistWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetSnapshots.load(context, id, WidgetKinds.WATCH)
        provideContent {
            Chrome(snap) {
                LazyColumn {
                    items(snap.lines, itemId = { it.first.hashCode().toLong() }) { line ->
                        Row(modifier = GlanceModifier.fillMaxWidth().padding(2.dp)) {
                            Text(line.first, style = TextStyle(color = ColorProvider(Paper), fontSize = 13.sp))
                            Text(line.second, style = TextStyle(color = ColorProvider(White), fontSize = 13.sp, textAlign = TextAlign.End))
                        }
                    }
                }
            }
        }
    }
}

class PortfolioWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetSnapshots.load(context, id, WidgetKinds.BOOK)
        provideContent {
            Chrome(snap, eye = true) {
                Text(snap.primary, style = TextStyle(color = ColorProvider(Paper), fontSize = 26.sp, fontWeight = FontWeight.Bold))
                snap.lines.forEach { line ->
                    Text("${line.first}  ${line.second}", style = TextStyle(color = ColorProvider(Paper), fontSize = 12.sp))
                }
            }
        }
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        context.widgetPulse(done = false)
        writeRefresh(context, "busy", 0L)
        try {
            val graph = (context.applicationContext as MoonBagsApp).graph
            val settings = graph.settings.flow.first()
            val ids = settings.watchIds.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            graph.market.refresh(settings.currency, ids)
            writeRefresh(context, "ok", System.currentTimeMillis())
        } catch (_: Exception) {
            writeRefresh(context, "fail", System.currentTimeMillis())
        }
        context.widgetPulse(done = true)
        updateAllWidgets(context)
    }
}

private fun Context.widgetPulse(done: Boolean) {
    runCatching {
        val vibrator = if (android.os.Build.VERSION.SDK_INT >= 31) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
        } ?: return
        if (!vibrator.hasVibrator()) return
        if (!done && android.os.Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(
                android.os.VibrationEffect.createOneShot(18, 70),
                android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_NOTIFICATION),
            )
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val effect = if (done) android.os.VibrationEffect.EFFECT_TICK else android.os.VibrationEffect.EFFECT_CLICK
            vibrator.vibrate(android.os.VibrationEffect.createPredefined(effect))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(if (done) 12 else 18)
        }
    }
}

private const val REFRESH_PREFS = "widget_refresh"

private fun writeRefresh(context: Context, status: String, at: Long) {
    context.getSharedPreferences(REFRESH_PREFS, Context.MODE_PRIVATE).edit().putString("status", status).putLong("at", at).apply()
}

private fun readRefreshNote(context: Context): String {
    val prefs = context.getSharedPreferences(REFRESH_PREFS, Context.MODE_PRIVATE)
    return when (prefs.getString("status", "idle")) {
        "busy" -> "Refreshing"
        "fail" -> "Failed"
        "ok" -> {
            val at = prefs.getLong("at", 0L)
            if (at == 0L) "" else android.text.format.DateFormat.format("h:mm", at).toString()
        }
        else -> ""
    }
}

class TogglePrivacyAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        MoonDatabase.get(context).widgets().toggleHidden(id)
        PortfolioWidget().update(context, glanceId)
    }
}

suspend fun updateWidget(context: Context, kind: String, appWidgetId: Int) {
    val themed = context.widgetThemed()
    val widget = widgetFor(kind)
    val manager = GlanceAppWidgetManager(themed)
    val match = manager.getGlanceIds(widget.javaClass).firstOrNull { manager.getAppWidgetId(it) == appWidgetId }
    if (match != null) widget.update(themed, match) else widget.updateAll(themed)
}

suspend fun updateAllWidgets(context: Context) {
    val themed = context.widgetThemed()
    listOf(WidgetKinds.MCAP, WidgetKinds.TILE, WidgetKinds.PILL, WidgetKinds.SPARK, WidgetKinds.SPARK_BAR, WidgetKinds.WATCH, WidgetKinds.BOOK)
        .forEach { kind ->
            runCatching { widgetFor(kind).updateAll(themed) }
        }
}

private fun Context.widgetThemed(): Context =
    android.view.ContextThemeWrapper(this, com.moonbags.app.R.style.Theme_MoonBags_Widget)

fun widgetFor(kind: String): GlanceAppWidget = when (kind) {
    WidgetKinds.TILE -> SingleCoinWidget()
    WidgetKinds.PILL -> PillWidget()
    WidgetKinds.SPARK -> SparklineWidget()
    WidgetKinds.SPARK_BAR -> SparklineBarWidget()
    WidgetKinds.WATCH -> WatchlistWidget()
    WidgetKinds.BOOK -> PortfolioWidget()
    else -> TotalMarketCapWidget()
}

open class MoonWidgetReceiver(private val widget: GlanceAppWidget) : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = widget

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context.widgetThemed(), intent)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                appWidgetIds.forEach { MoonDatabase.get(context).widgets().delete(it) }
            } finally {
                pending.finish()
            }
        }
    }
}

class TotalMarketCapReceiver : MoonWidgetReceiver(TotalMarketCapWidget())
class SingleCoinReceiver : MoonWidgetReceiver(SingleCoinWidget())
class PillReceiver : MoonWidgetReceiver(PillWidget())
class SparklineReceiver : MoonWidgetReceiver(SparklineWidget())
class SparklineBarReceiver : MoonWidgetReceiver(SparklineBarWidget())
class WatchlistReceiver : MoonWidgetReceiver(WatchlistWidget())
class PortfolioReceiver : MoonWidgetReceiver(PortfolioWidget())

