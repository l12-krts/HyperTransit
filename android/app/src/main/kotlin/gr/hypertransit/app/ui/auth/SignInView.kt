package gr.hypertransit.app.ui.auth

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.ui.components.CapsuleButton
import gr.hypertransit.app.ui.components.InfoTip
import gr.hypertransit.app.ui.components.Wordmark
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.LocalReduceMotion
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import kotlinx.coroutines.launch

/** First launch: the whole app is locked to whitelisted Google accounts. */
@Composable
fun SignInView() {
    val model = LocalModel.current
    val activity: Activity? = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val entrance by animateFloatAsState(if (appeared) 1f else 0f, Motion.smooth(0.8), label = "entrance")

    Box(Modifier.fillMaxSize()) {
        LineColors(Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(start = 28.dp, end = 28.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Wordmark(
                44.dp,
                Modifier.graphicsLayer {
                    alpha = entrance
                    scaleX = 0.96f + 0.04f * entrance
                    scaleY = scaleX
                },
            )
            Text(stringResource(R.string.athens_live), Modifier.padding(top = 28.dp), HT.colors.secondary, style = HT.type.title3)
            Spacer(Modifier.weight(1f))
            CapsuleButton(
                {
                    if (activity != null) scope.launch {
                        busy = true
                        try {
                            model.signIn(activity)
                        } finally {
                            busy = false
                        }
                    }
                },
                Modifier.widthIn(max = 480.dp).fillMaxWidth(), HT.colors.accent, enabled = !busy, minHeight = 66.dp,
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), HT.colors.onAccent, 2.dp, Color.Transparent)
                else SymIcon(Sym.Account, size = 22.dp, tint = HT.colors.onAccent)
                Text(stringResource(R.string.continue_with_google), Modifier.padding(start = 10.dp), HT.colors.onAccent, style = HT.type.headline)
            }
            // Keeps the last message while it fades out.
            var message by remember { mutableStateOf("") }
            model.authError?.let { message = it }
            AnimatedVisibility(model.authError != null, enter = fadeIn(Motion.smooth()), exit = fadeOut(Motion.smooth())) {
                Text(message, Modifier.padding(top = 12.dp), HT.colors.red, style = HT.type.footnote, textAlign = TextAlign.Center)
            }
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Text(stringResource(R.string.invite_only), color = HT.colors.secondary, style = HT.type.footnote)
                InfoTip(stringResource(R.string.ask_the_admin_to_add_your_email))
            }
        }
    }
}

/** A soft 3 × 3 field of the network's line colors whose middle drifts slowly (iOS: MeshGradient). */
@Composable
private fun LineColors(modifier: Modifier) {
    val middle = if (LocalReduceMotion.current) 0.5f else {
        rememberInfiniteTransition("field").animateFloat(0.4f, 0.6f, infiniteRepeatable(tween(6000, easing = FastOutSlowInEasing), RepeatMode.Reverse), "field").value
    }
    val center = HT.colors.background
    Canvas(modifier) {
        val reach = size.maxDimension * 0.42f
        FIELD.forEachIndexed { i, color ->
            val x = if (i == 4) middle else (i % 3) / 2f
            val at = Offset(x * size.width, (i / 3) / 2f * size.height)
            val c = color ?: center
            drawRect(Brush.radialGradient(listOf(c.copy(alpha = if (color == null) 0.9f else 0.5f), c.copy(alpha = 0f)), at, reach))
        }
    }
}

private val FIELD = listOf(
    Color(0xFF00A651), Color(0xFFFFD200), Color(0xFF007AC9),
    Color(0xFFEF3E33), null, Color(0xFF6AB023),
    Color(0xFF153CE0), Color(0xFF8E44AD), Color(0xFFF19A1E),
)
