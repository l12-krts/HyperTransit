package gr.hypertransit.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon

/**
 * Capsule search field with a magnifier and a clear button. Until it is in use only a tap reaches it: left to
 * itself, a text field also takes a finger that rests before it drags the sheet.
 */
@Composable
fun SearchField(query: TextFieldState, placeholder: String, modifier: Modifier = Modifier, height: Dp = 48.dp) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.background(HT.colors.control, CircleShape).heightIn(min = height).padding(start = 14.dp, end = 4.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        SymIcon(Sym.Search, size = 21.dp, tint = HT.colors.secondary)
        Box(Modifier.weight(1f)) {
            val field = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused }
            PlainTextField(query, placeholder, field, KeyboardType.Text, ImeAction.Search) { keyboard?.hide() }
            if (!focused) Box(Modifier.matchParentSize().pointerInput(Unit) {
                // A flick can be over before a move is seen, and then ends elsewhere.
                detectTapGestures { if (it.y >= 0 && it.y <= size.height) focus.requestFocus() }
            })
        }
        if (query.text.isNotEmpty()) {
            Box(
                Modifier.pressable(CircleShape, 0.9f) {
                    query.clearText()
                    Haptics.select()
                }.size(40.dp),
                Alignment.Center,
            ) { SymIcon(Sym.Clear, size = 20.dp, tint = HT.colors.tertiary, label = stringResource(R.string.clear)) }
        }
    }
}

/** A text field without any box of its own. */
@Composable
fun PlainTextField(
    text: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    action: ImeAction = ImeAction.Done,
    onAction: () -> Unit,
) {
    BasicTextField(
        text, modifier,
        textStyle = HT.type.body.copy(color = HT.colors.primary),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboard, imeAction = action),
        onKeyboardAction = { onAction() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(HT.colors.accent),
        decorator = { field ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (text.text.isEmpty()) {
                    // The pill is narrower than the open sheet: the hint shrinks a little rather than losing its end.
                    BasicText(
                        placeholder, style = HT.type.body.copy(color = HT.colors.tertiary), overflow = TextOverflow.Ellipsis, maxLines = 1,
                        autoSize = TextAutoSize.StepBased(10.sp, HT.type.body.fontSize, 0.5.sp),
                    )
                }
                field()
            }
        },
    )
}
