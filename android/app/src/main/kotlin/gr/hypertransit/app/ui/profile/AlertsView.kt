package gr.hypertransit.app.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.GroupedPage
import gr.hypertransit.app.ui.components.LineBadges
import gr.hypertransit.app.ui.components.Refreshable
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.Unavailable
import gr.hypertransit.app.ui.components.openLink
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.weight

/** Service alerts; a row opens the operator's announcement. */
@Composable
fun AlertsView() {
    val model = LocalModel.current
    val context = LocalContext.current
    SheetPage(stringResource(R.string.alerts)) {
        Refreshable({ model.refreshAlerts() }) {
            GroupedPage {
                Group {
                    if (model.alerts.isEmpty()) Unavailable(Sym.CheckCircle, stringResource(R.string.no_alerts))
                    for (a in model.alerts) {
                        val url = a.url?.takeIf { it.startsWith("http") }
                        GroupRow(url?.let { { context.openLink(it) } }) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(a.title, color = HT.colors.primary, style = HT.type.subheadline.weight(FontWeight.Medium))
                                if (a.lines.isNotEmpty()) LineBadges(a.lines.take(8))
                                a.from?.let { from ->
                                    Text(if (a.until != null) "$from – ${a.until}" else from, color = HT.colors.secondary, style = HT.type.caption)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
