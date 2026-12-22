package gr.hypertransit.app.ui.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.WhitelistResponse
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.userMessage
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupLabel
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.GroupedPage
import gr.hypertransit.app.ui.components.PlainTextField
import gr.hypertransit.app.ui.components.Refreshable
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.SwipeRow
import gr.hypertransit.app.ui.components.TextAction
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Admin only: who can sign in. */
@Composable
fun WhitelistView() {
    val model = LocalModel.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(WhitelistResponse()) }
    val newEmail = rememberTextFieldState()
    var error by remember { mutableStateOf<String?>(null) }

    /** Runs a request that answers with the whole list; true when it worked. */
    suspend fun update(request: suspend () -> WhitelistResponse): Boolean = try {
        val answer = request()
        list = answer.copy(admin = answer.admin ?: list.admin)
        error = null
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        error = e.userMessage(context)
        false
    }

    fun add() {
        val email = newEmail.text.trim().toString().lowercase()
        if ("@" !in email) return
        scope.launch {
            if (update { model.api.addToWhitelist(email) }) {
                newEmail.clearText()
                Haptics.success()
            }
        }
    }

    PageEffect(Unit) { update { model.api.whitelist() } }

    SheetPage(stringResource(R.string.access_list)) {
        Refreshable({ update { model.api.whitelist() } }) {
            GroupedPage {
                Column {
                    Group {
                        GroupRow(vertical = 9.dp) {
                            PlainTextField(newEmail, stringResource(R.string.email_placeholder), Modifier.weight(1f), KeyboardType.Email, onAction = ::add)
                            TextAction(stringResource(R.string.add), enabled = "@" in newEmail.text, onClick = ::add)
                        }
                    }
                    error?.let { Text(it, Modifier.padding(16.dp, 8.dp), HT.colors.red, style = HT.type.footnote) }
                }
                Group(stringResource(R.string.allowed)) {
                    list.admin?.let { GroupLabel(Sym.Crown, it, iconTint = HT.colors.secondary, color = HT.colors.secondary) }
                    for (e in list.emails) key(e.email) {
                        SwipeRow(Sym.Delete, stringResource(R.string.remove), HT.colors.red, HT.colors.groupedRow, {
                            scope.launch {
                                attempt { model.api.removeFromWhitelist(e.email) }?.let {
                                    list = list.copy(emails = it.emails)
                                    Haptics.soft()
                                }
                            }
                        }) { GroupRow { RowText(e.email) } }
                    }
                }
            }
        }
    }
}
