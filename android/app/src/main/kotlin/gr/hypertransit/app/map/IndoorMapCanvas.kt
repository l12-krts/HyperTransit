package gr.hypertransit.app.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import gr.hypertransit.app.core.IndoorMap

/** The map part of the indoor page: one [level] of a station (null shows every level). */
@Composable
fun IndoorMapCanvas(map: IndoorMap, level: String?, modifier: Modifier = Modifier) {}
