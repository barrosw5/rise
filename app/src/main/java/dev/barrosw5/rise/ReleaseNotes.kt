package dev.barrosw5.rise

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

// One release as shown in the "Release notes" list
data class ReleaseNote(
    val tag: String,   // "v0.5.0"
    val title: String, // "Rise 0.5.0"
    val body: String,  // the description, in the language of the app when possible
)

sealed interface ReleaseNotesState {
    data object Idle : ReleaseNotesState
    data object Loading : ReleaseNotesState
    data object Failed : ReleaseNotesState
    data class Loaded(val notes: List<ReleaseNote>) : ReleaseNotesState
}

// A release description is written in English. To also have it in Portuguese, add this line
// at the end of the English text, and the Portuguese text after it. On GitHub the line is
// invisible (it is an HTML comment).
private const val PT_MARKER = "<!-- pt -->"

// The part of the description in `language` ("pt" or anything else = English).
// Without a Portuguese part, Portuguese users simply read the English one.
fun releaseBodyFor(body: String, language: String): String {
    val at = body.indexOf(PT_MARKER)
    if (at == -1) return body.trim()
    return if (language == "pt") {
        body.substring(at + PT_MARKER.length).trim()
    } else {
        body.substring(0, at).trim()
    }
}

// The list of releases, newest first; each one can be opened and closed
@Composable
fun ReleaseNotesList(notes: List<ReleaseNote>) {
    Column {
        notes.forEachIndexed { index, note ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            ReleaseNoteItem(note, startOpen = index == 0)
        }
    }
}

@Composable
private fun ReleaseNoteItem(note: ReleaseNote, startOpen: Boolean) {
    var open by rememberSaveable(note.tag) { mutableStateOf(startOpen) }
    Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { open = !open }
                .padding(vertical = 12.dp)
        ) {
            Text(
                note.title.ifBlank { note.tag },
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            Icon(
                if (open) RiseIcons.ChevronUp else RiseIcons.ChevronDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        if (open) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                MarkdownLines(note.body)
            }
        }
    }
}

// Enough Markdown for our release notes: "### heading", "- item", **bold** and `code`
@Composable
private fun MarkdownLines(text: String) {
    val colors = MaterialTheme.colorScheme
    for (raw in text.lines()) {
        val line = raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("#") -> Text(
                line.trimStart('#').trim(),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
            line.startsWith("- ") || line.startsWith("* ") -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("•", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(
                    inlineStyled(line.drop(2)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            else -> Text(
                inlineStyled(line),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

// **bold** and `code` inside one line
private fun inlineStyled(line: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < line.length) {
        when {
            line.startsWith("**", i) -> {
                val end = line.indexOf("**", i + 2)
                if (end == -1) { append(line.substring(i)); i = line.length } else {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.substring(i + 2, end)) }
                    i = end + 2
                }
            }
            line[i] == '`' -> {
                val end = line.indexOf('`', i + 1)
                if (end == -1) { append(line.substring(i)); i = line.length } else {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(line.substring(i + 1, end)) }
                    i = end + 1
                }
            }
            else -> { append(line[i]); i++ }
        }
    }
}
