package gr.hypertransit.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.User
import gr.hypertransit.app.core.nowSeconds
import gr.hypertransit.app.ui.theme.Allo
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Inter
import gr.hypertransit.app.ui.theme.LocalReduceMotion
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.bold
import gr.hypertransit.app.ui.theme.hexColor
import gr.hypertransit.app.ui.theme.monospacedDigit
import gr.hypertransit.app.ui.theme.semibold
import kotlinx.coroutines.delay

val Line.tint: Color get() = hexColor(color)
val Line.foreground: Color get() = hexColor(textColor)

/** "HyperTransit" in the brand face. It is a logo, so it ignores the font scale. */
@Composable
fun Wordmark(size: Dp, modifier: Modifier = Modifier) {
    val sp = with(LocalDensity.current) { size.toSp() }
    Text(stringResource(R.string.app_name), modifier, HT.colors.primary, style = TextStyle(fontFamily = Allo, fontWeight = FontWeight.Medium, fontSize = sp, letterSpacing = (-0.2).sp), maxLines = 1)
}

// Line badge

@Composable
fun LineBadge(line: Line, compact: Boolean = false) = LineBadge(line.label, line.tint, line.foreground, compact)

@Composable
fun LineBadge(label: String, color: Color, text: Color, compact: Boolean = false) {
    Box(
        Modifier
            .background(color, RoundedCornerShape(if (compact) 6.dp else 8.dp))
            .defaultMinSize(if (compact) 26.dp else 34.dp, if (compact) 20.dp else 26.dp)
            .padding(horizontal = if (compact) 6.dp else 8.dp),
        Alignment.Center,
    ) {
        Text(label, color = text, style = (if (compact) HT.type.caption else HT.type.subheadline).bold.monospacedDigit, maxLines = 1)
    }
}

/** Wrapping rows of badges for line ids; ids the catalog does not know are skipped. */
@Composable
fun LineBadges(ids: List<String>, modifier: Modifier = Modifier, compact: Boolean = true) {
    val catalog = LocalModel.current.catalog
    val gap = if (compact) 4.dp else 6.dp
    FlowRow(modifier, Arrangement.spacedBy(gap), Arrangement.spacedBy(gap)) {
        for (id in ids) catalog.line(id)?.let { LineBadge(it, compact) }
    }
}

// GPS vs timetable

/** Solid = GPS-tracked, hollow = estimated from the timetable. Same language as the map markers. */
@Composable
fun VehicleKindDot(gps: Boolean, color: Color = HT.colors.accent, size: Dp = 10.dp) {
    val label = stringResource(if (gps) R.string.live_gps else R.string.scheduled_estimate)
    Box(
        Modifier
            .size(size)
            .then(if (gps) Modifier.background(color, CircleShape) else Modifier.border(2.dp, color, CircleShape))
            .semantics { contentDescription = label },
    )
}

@Composable
fun VehicleKindLegend(modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        for (gps in listOf(true, false)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                VehicleKindDot(gps)
                Text(stringResource(if (gps) R.string.gps else R.string.scheduled), color = HT.colors.secondary, style = HT.type.caption, maxLines = 1)
            }
        }
        InfoTip(stringResource(R.string.metro_positions_are_estimated_from_timetables))
    }
}

// Cards

@Composable
fun SectionTitle(title: String, trailing: @Composable () -> Unit = {}) {
    // Wraps when a large font leaves no room for both.
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        Arrangement.SpaceBetween,
        Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        Text(title, Modifier.semantics { heading() }, HT.colors.primary, style = HT.type.title3.semibold)
        trailing()
    }
}

/** A titled block of a page: 10 dp between title and card. */
@Composable
fun Section(title: String, trailing: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title, trailing)
        content()
    }
}

/** Grouped card; its rows' corners are concentric with its own. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(HT.colors.card, RoundedCornerShape(26.dp)).padding(6.dp), content = content)
}

@Composable
fun CardRow(onClick: (() -> Unit)?, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.pressable(RoundedCornerShape(20.dp), 0.985f, pressed = HT.colors.primary.copy(alpha = 0.08f), onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
        content,
    )
}

/** Gray line of text filling a card: "No stops within walking distance". */
@Composable
fun CardNote(text: String) {
    Text(text, Modifier.padding(12.dp), HT.colors.secondary, style = HT.type.subheadline)
}

// Loading and empty states

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
        CircularProgressIndicator(Modifier.size(20.dp), HT.colors.secondary, 2.dp, Color.Transparent)
    }
}

/** iOS `ContentUnavailableView`. */
@Composable
fun Unavailable(@DrawableRes sym: Int, title: String, text: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        SymIcon(sym, Modifier.padding(bottom = 10.dp), 48.dp, HT.colors.secondary)
        Text(title, color = HT.colors.primary, style = HT.type.title2.bold, textAlign = TextAlign.Center)
        if (text != null) Text(text, color = HT.colors.secondary, style = HT.type.subheadline, textAlign = TextAlign.Center)
    }
}

// Avatar

@Composable
fun Avatar(user: User?, size: Dp = 48.dp) {
    val letter = (user?.name?.takeIf { it.isNotEmpty() } ?: user?.email?.takeIf { it.isNotEmpty() } ?: "?").take(1).uppercase()
    val accent = HT.colors.accent
    Box(Modifier.size(size).clip(CircleShape).background(Brush.verticalGradient(listOf(lerp(accent, Color.White, 0.22f), accent))), Alignment.Center) {
        Text(letter, color = Color.White, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() }))
        user?.picture?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

// Countdown

/** The current time, renewed every 15 s. */
@Composable
fun rememberNow(): Double {
    val now by produceState(nowSeconds()) {
        while (true) {
            delay(15_000)
            value = nowSeconds()
        }
    }
    return now
}

/** Minutes until a departure ([at], unix seconds). */
@Composable
fun DepartureCountdown(at: Double, live: Boolean, style: TextStyle = HT.type.headline) {
    // The clock can be up to 15 s old when a fresh time arrives, so read it again then.
    val now = maxOf(rememberNow(), remember(at) { nowSeconds() })
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (live) LivePulse()
        AnimatedContent(
            Format.minutesUntil(LocalContext.current, at, now),
            transitionSpec = { (slideInVertically(Motion.snappy()) { it / 2 } + fadeIn()) togetherWith (slideOutVertically(Motion.snappy()) { -it / 2 } + fadeOut()) },
            label = "countdown",
        ) { Text(it, color = HT.colors.primary, style = style.monospacedDigit, maxLines = 1) }
    }
}

@Composable
private fun LivePulse() {
    val alpha = if (LocalReduceMotion.current) 1f else {
        rememberInfiniteTransition("live").animateFloat(1f, 0.35f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), "live").value
    }
    SymIcon(Sym.Live, size = 14.dp, tint = HT.colors.green.copy(alpha = alpha), label = stringResource(R.string.live))
}

/** Pushes what follows to the end of the row. */
@Composable
fun RowScope.Push() = Spacer(Modifier.weight(1f))

/** One line of text that gives way to its neighbours. */
@Composable
fun RowScope.RowText(text: String, style: TextStyle = HT.type.body, color: Color = HT.colors.primary, maxLines: Int = 1) {
    Text(text, Modifier.weight(1f), color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
