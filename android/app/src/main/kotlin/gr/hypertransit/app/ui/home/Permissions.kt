package gr.hypertransit.app.ui.home

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

private fun Context.has(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/**
 * Asks for location unless it is allowed, then runs [onAnswer]. Android stops showing the question by itself
 * after two refusals. "Approximate" alone is enough for nearby stops, so it is not asked again.
 */
@Composable
fun rememberLocationRequest(onAnswer: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val answer by rememberUpdatedState(onAnswer)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer() }
    return remember(launcher) {
        { if (context.has(ACCESS_FINE_LOCATION) || context.has(ACCESS_COARSE_LOCATION)) answer() else launcher.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)) }
    }
}

/**
 * Runs an action that shows an ongoing notification, after asking for permission to show it. The action runs
 * whatever the answer: the trip or pin itself works without the notification.
 */
@Composable
fun rememberNotificationGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.invoke()
        pending = null
    }
    return remember(launcher) {
        { action ->
            if (Build.VERSION.SDK_INT < 33 || context.has(POST_NOTIFICATIONS)) action() else {
                pending = action
                launcher.launch(POST_NOTIFICATIONS)
            }
        }
    }
}
