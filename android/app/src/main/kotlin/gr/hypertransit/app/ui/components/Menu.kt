package gr.hypertransit.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon

/** iOS 26 style menu: large corners, checkmarks in front, icons, short section titles. */
@Composable
fun HTMenu(open: Boolean, onDismiss: () -> Unit, scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        open, onDismiss, Modifier.widthIn(min = 240.dp), DpOffset(0.dp, 8.dp), scroll,
        shape = RoundedCornerShape(28.dp), containerColor = HT.colors.floating, tonalElevation = 0.dp, shadowElevation = 12.dp,
        content = content,
    )
}

@Composable
fun MenuTitle(text: String) {
    Text(text, Modifier.padding(horizontal = 24.dp, vertical = 6.dp).semantics { heading() }, HT.colors.secondary, style = HT.type.footnote)
}

@Composable
fun MenuDivider() = HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), 0.6.dp, HT.colors.separator)

/** [checked] is null for a plain action. */
@Composable
fun MenuItem(text: String, @DrawableRes sym: Int? = null, checked: Boolean? = null, value: String? = null, onClick: () -> Unit) {
    DropdownMenuItem(
        {
            Column {
                Text(text, color = HT.colors.primary, style = HT.type.body)
                if (value != null) Text(value, color = HT.colors.secondary, style = HT.type.footnote)
            }
        },
        onClick,
        Modifier.semantics { if (checked != null) toggleableState = ToggleableState(checked) }.padding(horizontal = 8.dp),
        leadingIcon = sym?.let { { SymIcon(it, size = 20.dp) } },
        trailingIcon = if (checked == true) ({ SymIcon(Sym.Check, size = 18.dp) }) else null,
    )
}
