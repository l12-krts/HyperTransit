package gr.hypertransit.app.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import gr.hypertransit.app.ui.theme.HT
import kotlinx.coroutines.launch

/** SwiftUI's `.refreshable`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Refreshable(onRefresh: suspend () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberPullToRefreshState()
    var busy by remember { mutableStateOf(false) }
    PullToRefreshBox(
        busy,
        {
            scope.launch {
                busy = true
                try {
                    onRefresh()
                } finally {
                    busy = false
                }
            }
        },
        Modifier.fillMaxSize(), state,
        indicator = { PullToRefreshDefaults.Indicator(state, busy, Modifier.align(Alignment.TopCenter), containerColor = HT.colors.floating, color = HT.colors.secondary) },
    ) { content() }
}
