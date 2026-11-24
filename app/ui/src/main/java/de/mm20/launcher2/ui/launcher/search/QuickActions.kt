package de.mm20.launcher2.ui.launcher.search

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.searchactions.actions.SearchAction
import de.mm20.launcher2.searchactions.actions.SearchActionIcon
import de.mm20.launcher2.services.widgets.WidgetsService
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.widgets.NotesWidget
import de.mm20.launcher2.widgets.NotesWidgetConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * "note buy milk" / "todo call mom" in search: saves the text to the first notes widget (one
 * that isn't linked to a file), or creates a notes widget if there is none.
 */
data class QuickCaptureAction(
    override val label: String,
    val text: String,
    val todo: Boolean,
    private val widgetsService: WidgetsService,
    private val onDone: () -> Unit,
) : SearchAction {
    override val icon: SearchActionIcon = SearchActionIcon.Note
    override val iconColor: Int = 0
    override val customIcon: String? = null

    override fun start(context: Context) {
        val line = if (todo) "- [ ] $text" else text
        scope.launch {
            val widgets = widgetsService.getWidgets().first()
            val notes = widgets.filterIsInstance<NotesWidget>().firstOrNull { it.config.linkedFile == null }
            if (notes != null) {
                val old = notes.config.storedText.trimEnd()
                val updated = if (old.isEmpty()) line else "$old\n$line"
                widgetsService.updateWidget(notes.copy(config = notes.config.copy(storedText = updated)))
            } else {
                widgetsService.addWidget(
                    NotesWidget(UUID.randomUUID(), NotesWidgetConfig(storedText = line)),
                    position = widgets.size,
                )
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    if (todo) R.string.quick_capture_saved_todo else R.string.quick_capture_saved_note,
                    Toast.LENGTH_SHORT
                ).show()
                onDone()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * @return (text, isTodo) if [query] is a capture command
         */
        fun parse(query: String): Pair<String, Boolean>? {
            val q = query.trimStart()
            val lower = q.lowercase()
            for ((prefix, todo) in listOf("todo " to true, "note " to false)) {
                if (lower.startsWith(prefix)) {
                    val text = q.substring(prefix.length).trim()
                    return if (text.isEmpty()) null else text to todo
                }
            }
            return null
        }
    }
}

/**
 * Something copied in the last few minutes: open it (links) or search for it.
 */
data class ClipboardAction(
    override val label: String,
    val text: String,
    val isUrl: Boolean,
    private val onSearch: (String) -> Unit,
) : SearchAction {
    override val icon: SearchActionIcon = if (isUrl) SearchActionIcon.Website else SearchActionIcon.Search
    override val iconColor: Int = 0
    override val customIcon: String? = null

    override fun start(context: Context) {
        if (isUrl) {
            context.tryStartActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(text)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            onSearch(text)
        }
    }

    companion object {
        private const val MaxAgeMs = 3 * 60_000L

        fun fromClipboard(context: Context, onSearch: (String) -> Unit): ClipboardAction? {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
            val clip = try {
                cm.primaryClip
            } catch (e: SecurityException) {
                null
            } ?: return null
            val age = System.currentTimeMillis() - clip.description.timestamp
            if (age > MaxAgeMs) return null
            if (Build.VERSION.SDK_INT >= 33 && clip.description.extras
                    ?.getBoolean("android.content.extra.IS_SENSITIVE") == true
            ) return null
            val text = clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim() ?: return null
            if (text.isEmpty() || text.length > 500) return null
            val isUrl = Regex("^https?://\\S+$").matches(text)
            val short = if (text.length > 28) text.take(27) + "…" else text
            val label = if (isUrl) context.getString(R.string.clipboard_open, Uri.parse(text).host ?: short)
            else context.getString(R.string.clipboard_search, short)
            return ClipboardAction(label, text, isUrl, onSearch)
        }
    }
}
