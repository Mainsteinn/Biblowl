package dev.mainstein.biblowl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.WhatsNew

@Composable
fun WhatsNewDialog(release: WhatsNew.Release, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.whatsNewIn(release.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (item in release.items()) Row {
                    Text("•", color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(item, fontSize = 14.sp)
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(S.gotIt) } },
    )
}

/** The first start: what Biblowl is and what it never does, with the way to the first book. */
@Composable
fun WelcomeDialog(onAdd: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Logo(Modifier.size(48.dp)) },
        title = { Text(S.welcomeTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (line in S.welcomeLines) Row {
                    Text("•", color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(line, fontSize = 14.sp)
                }
            }
        },
        confirmButton = { TextButton({ onDismiss(); onAdd() }) { Text(S.addBooks) } },
        dismissButton = { TextButton(onDismiss) { Text(S.notNow) } },
    )
}

@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    // About 230 kB of text: split into paragraphs so only the visible ones are laid out.
    val parts = remember {
        runCatching { context.assets.open("third_party_notices.txt").bufferedReader().use { it.readText() } }
            .getOrDefault("").split(Regex("\n{2,}"))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(S.licenses) },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp).fillMaxWidth()) {
                // The list at the top reads as prose; the licence texts keep their own line breaks and scroll sideways.
                val firstText = parts.indexOfFirst { it.startsWith("==== ") }.let { if (it < 0) parts.size else it }
                items(parts.size) { i ->
                    val p = parts[i]
                    when {
                        p.startsWith("==== ") -> Text(p.removePrefix("==== ").removeSuffix(" ===="), Modifier.padding(top = 16.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        i < firstText -> SelectionContainer { Text(p, Modifier.padding(bottom = 10.dp), fontSize = 14.sp) }
                        else -> SelectionContainer {
                            Text(p, Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), softWrap = false,
                                fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(S.close) } },
    )
}
