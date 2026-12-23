package gr.hypertransit.app.ui.lines

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Favorite
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.CircleButton
import gr.hypertransit.app.ui.components.FixedTextScale
import gr.hypertransit.app.ui.components.LineBadge
import gr.hypertransit.app.ui.components.ListSectionHeader
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.SearchField
import gr.hypertransit.app.ui.components.Segmented
import gr.hypertransit.app.ui.components.SwipeRow
import gr.hypertransit.app.ui.components.Unavailable
import gr.hypertransit.app.ui.components.bottomSpace
import gr.hypertransit.app.ui.components.pressable
import gr.hypertransit.app.ui.components.title
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.bold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Every line, in a full-screen window that grows out of the Lines button at [source] and shrinks back into it. */
@Composable
fun LinesWindow(open: Boolean, source: Rect, onClose: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) shown = true
        progress.animateTo(if (open) 1f else 0f, Motion.smooth(0.48))
        shown = open
    }
    PredictiveBackHandler(open) { events ->
        try {
            // Shrinks a little under the finger, then closes the rest of the way.
            events.collect { progress.snapTo(1 - 0.25f * it.progress) }
            onClose()
        } catch (e: CancellationException) {
            scope.launch { progress.animateTo(1f, Motion.smooth(0.3)) }
            throw e
        }
    }
    if (!shown) return

    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black, alpha = 0.25f * progress.value.coerceIn(0f, 1f)) }
            .pointerInput(Unit) {},
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // The whole page shrinks with its width; its height is clipped to the button's.
                    val t = progress.value
                    val from = if (source.width > 0) source else Rect(0f, 0f, size.width, size.height)
                    val width = from.width + (size.width - from.width) * t
                    val height = from.height + (size.height - from.height) * t
                    val scale = width / size.width
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = from.left * (1 - t)
                    translationY = from.top * (1 - t)
                    alpha = (t * 6).coerceIn(0f, 1f)
                    clip = t < 1f
                    val radius = (from.width / 2 + (30.dp.toPx() - from.width / 2) * t) / scale
                    shape = TopWindowShape(height / scale, radius)
                },
        ) { LinesPage(onClose) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LinesPage(onClose: () -> Unit) {
    val model = LocalModel.current
    var mode by remember { mutableStateOf(Mode.METRO) }
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val all = model.catalog.lines
    val sections = remember(all, mode, query) { LineIndex.sections(LineIndex.filter(all.filter { it.mode == mode }, query)) }
    val indexed = sections.size > 3
    val list = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(mode, query) { list.scrollToItem(0) }
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress) keyboard?.hide() }

    Column(Modifier.fillMaxSize().background(HT.colors.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        FixedTextScale {
            Box(Modifier.fillMaxWidth().padding(16.dp, 4.dp).height(44.dp), Alignment.Center) {
                Text(stringResource(R.string.lines), Modifier.semantics { heading() }, HT.colors.primary, style = HT.type.headline)
                CircleButton(Sym.Close, stringResource(R.string.close), Modifier.align(Alignment.CenterStart), 44.dp, onClick = onClose)
            }
            SearchField(search, stringResource(R.string.line_number_or_name), Modifier.padding(16.dp, 8.dp).fillMaxWidth(), 44.dp)
        }
        Segmented(
            Mode.tabs.size, Mode.tabs.indexOf(mode),
            {
                if (Mode.tabs[it] != mode) Haptics.select()
                mode = Mode.tabs[it]
            },
            Modifier.padding(16.dp, 8.dp), { stringResource(Mode.tabs[it].title) },
        ) { SymIcon(Sym.of(Mode.tabs[it]), size = 22.dp) }

        Box(Modifier.fillMaxSize().imePadding()) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = bottomSpace())) {
                item(key = "mode") {
                    Text(stringResource(mode.title), Modifier.padding(16.dp, 10.dp, 16.dp, 8.dp), HT.colors.primary, style = HT.type.headline)
                }
                if (sections.isEmpty()) item(key = "empty") {
                    val municipal = mode == Mode.MUNICIPAL
                    Unavailable(
                        Sym.of(mode), stringResource(if (municipal) R.string.no_municipal_lines_yet else R.string.no_lines),
                        if (municipal) stringResource(R.string.municipal_data_is_being_collected) else null, Modifier.padding(top = 60.dp),
                    )
                }
                for (section in sections) {
                    if (indexed) stickyHeader(key = "#${section.key}") { ListSectionHeader(section.key) }
                    itemsIndexed(section.lines, key = { _, line -> line.id }) { i, line ->
                        LineRow(line, last = i == section.lines.lastIndex) {
                            onClose()
                            model.openLine(line)
                        }
                    }
                }
            }
            if (indexed) {
                // Item 0 is the mode's name; every section starts with its header.
                val starts = remember(sections) { sections.runningFold(1) { at, s -> at + 1 + s.lines.size }.dropLast(1) }
                val scope = rememberCoroutineScope()
                SectionIndex(sections.map { it.key }, Modifier.align(Alignment.CenterEnd)) { scope.launch { list.scrollToItem(starts[it]) } }
            }
        }
    }
}

@Composable
private fun LineRow(line: Line, last: Boolean, onOpen: () -> Unit) {
    val model = LocalModel.current
    val favorite = model.isFavorite(Favorite.Kind.LINE, line.id)
    SwipeRow(
        if (favorite) Sym.StarOff else Sym.Star, stringResource(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
        HT.colors.yellow, HT.colors.background, { model.toggleFavorite(Favorite.Kind.LINE, line.id) },
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().pressable(RectangleShape, pressed = HT.colors.primary.copy(alpha = 0.08f), onClick = onOpen)
                    .heightIn(min = 56.dp).padding(start = 16.dp, end = 28.dp, top = 11.dp, bottom = 11.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                LineBadge(line)
                RowText(line.displayName(prefersGreek), HT.type.subheadline, maxLines = 2)
                if (favorite) SymIcon(Sym.StarFill, size = 16.dp, tint = HT.colors.yellow, label = stringResource(R.string.favorite))
            }
            if (!last) HorizontalDivider(Modifier.padding(start = 24.dp, end = 16.dp), 0.6.dp, HT.colors.separator)
        }
    }
}

/** Letters down the right edge; a finger sliding over them jumps from section to section. */
@Composable
private fun SectionIndex(keys: List<String>, modifier: Modifier, onJump: (Int) -> Unit) {
    val jump by rememberUpdatedState(onJump)
    Column(
        modifier
            // The headers in the list already say the same to TalkBack.
            .clearAndSetSemantics {}
            .pointerInput(keys) {
                awaitEachGesture {
                    var current = -1
                    var change = awaitFirstDown()
                    while (true) {
                        change.consume()
                        val i = (change.position.y / size.height * keys.size).toInt().coerceIn(0, keys.lastIndex)
                        if (i != current) {
                            current = i
                            Haptics.select()
                            jump(i)
                        }
                        change = awaitPointerEvent().changes.firstOrNull { it.id == change.id && it.pressed } ?: break
                    }
                }
            }
            .padding(start = 10.dp, end = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FixedTextScale(1f) {
            for (key in keys) Text(key, Modifier.padding(vertical = 1.dp), HT.colors.accent, style = HT.type.caption2.bold, textAlign = TextAlign.Center)
        }
    }
}
