package gr.hypertransit.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.ui.sheet.SheetBody
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym

/**
 * A page pushed inside the sheet: its own title bar, laid out like the root's search row (48 dp, 12 dp above and
 * below), which is what the collapsed sheet shows, and [body] under it.
 */
@Composable
fun SheetPage(title: String, trailing: @Composable RowScope.() -> Unit = {}, body: @Composable () -> Unit) {
    val model = LocalModel.current
    Column(Modifier.fillMaxSize()) {
        FixedTextScale {
            Box(Modifier.fillMaxWidth().padding(16.dp, 12.dp).height(48.dp)) {
                Text(
                    title, Modifier.align(Alignment.Center).padding(horizontal = 58.dp).semantics { heading() },
                    HT.colors.primary, style = HT.type.headline, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
                Row(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    CircleButton(Sym.Back, stringResource(R.string.back), size = 44.dp) { model.back() }
                    Push()
                    trailing()
                }
            }
        }
        SheetBody(Modifier.fillMaxSize().imePadding(), body)
    }
}

/** Bars of a fixed height cap the font scale instead of clipping the text. */
@Composable
fun FixedTextScale(max: Float = 1.3f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, max)), content = content)
}

/** Space under a page's content, clear of the navigation bar. */
@Composable
fun bottomSpace(extra: Dp = 32.dp): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + extra

/** Scrolling column of cards with the usual 16 dp sides. */
@Composable
fun ScrollPage(spacing: Dp, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(PaddingValues(16.dp, 0.dp, 16.dp, bottomSpace())),
        Arrangement.spacedBy(spacing),
    ) { content() }
}
