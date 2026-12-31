package de.mm20.launcher2.ui.launcher.search.apps.drawer

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.mm20.launcher2.preferences.drawer.AppDrawerLayout
import de.mm20.launcher2.preferences.drawer.AppDrawerLayoutStore
import de.mm20.launcher2.preferences.drawer.FocusDrawerLayoutsStore
import de.mm20.launcher2.mindfullaunch.MindfulLaunch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Holds the custom app drawer layout (order + folders) and the rearrange mode state.
 * Activity scoped, so that item popups (which are rendered in an overlay) can access it.
 *
 * While a focus mode is on, the layout of that mode is shown and edited instead; a mode that
 * was never rearranged starts out with the normal layout.
 */
class AppDrawerVM : ViewModel(), KoinComponent {
    private val store: AppDrawerLayoutStore by inject()
    private val focusStore: FocusDrawerLayoutsStore by inject()
    private val mindfulLaunch: MindfulLaunch by inject()

    /** Id of the focus mode whose layout is shown, null for the normal one. */
    private var focusId: String? = null

    private val _layout = MutableStateFlow(AppDrawerLayout())

    /**
     * The current layout. Edits are applied here immediately (important while dragging) and
     * persisted in the background.
     */
    val layout: StateFlow<AppDrawerLayout> = _layout

    /**
     * True while there are edits that haven't been written to the store yet. Store emissions
     * are ignored in that time, so that the UI doesn't jump back to an older state.
     */
    private var hasUnsavedChanges = false
    private val writeQueue = Channel<Pair<String?, AppDrawerLayout>>(Channel.CONFLATED)

    /**
     * Old to new keys of apps whose key has changed, see [legacyDrawerKey]. Migrated layouts are
     * only written to the store with the next edit.
     */
    var renamedKeys: Map<String, String> = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            _layout.value = _layout.value.migrateKeys(value)
        }

    init {
        val activeFocusId = mindfulLaunch.activeFocus.map { it?.mode?.id }.distinctUntilChanged()
        viewModelScope.launch {
            combine(store.layout, focusStore.data, activeFocusId) { normal, focus, id ->
                Triple(id, normal, focus)
            }.collect { (id, normal, focus) ->
                if (id != focusId) {
                    // Switched modes: drop out of editing, show the other layout right away
                    focusId = id
                    hasUnsavedChanges = false
                    stopEditing()
                    closeFolder()
                }
                if (!hasUnsavedChanges) {
                    val stored = if (id == null) normal else focus.layouts[id] ?: normal
                    _layout.value = stored.migrateKeys(renamedKeys)
                }
            }
        }
        viewModelScope.launch {
            for ((id, layout) in writeQueue) {
                withContext(NonCancellable) {
                    if (id == null) store.save(layout) else focusStore.save(id, layout)
                }
                if (_layout.value == layout) hasUnsavedChanges = false
            }
        }
    }

    private fun setLayout(layout: AppDrawerLayout) {
        hasUnsavedChanges = true
        _layout.value = layout
        writeQueue.trySend(focusId to layout)
    }

    /**
     * Whether the app drawer grid is currently shown, i.e. whether rearranging is possible.
     */
    val canEdit = mutableStateOf(false)
    val isEditing = mutableStateOf(false)
    val openFolderId = mutableStateOf<String?>(null)

    /**
     * Keys of all apps (of all profiles) in their default order. Required to turn the default
     * order into an explicit one on the first edit.
     */
    var allAppKeys: List<String> = emptyList()

    fun startEditing() {
        if (!canEdit.value) return
        closeFolder()
        isEditing.value = true
    }

    fun stopEditing() {
        isEditing.value = false
    }

    fun openFolder(id: String) {
        openFolderId.value = id
    }

    fun closeFolder() {
        openFolderId.value = null
    }

    private fun edit(block: (AppDrawerLayout) -> AppDrawerLayout) {
        val current = layout.value
        val updated = block(current.materialize(allAppKeys))
        if (updated == current) return
        setLayout(updated)
    }

    fun move(draggedKey: String, targetKey: String) {
        edit { it.move(draggedKey, targetKey) }
    }

    fun merge(draggedKey: String, targetKey: String, newFolderName: String) {
        edit { it.merge(draggedKey, targetKey, newFolderName).first }
    }

    fun renameFolder(id: String, name: String) {
        edit { it.renameFolder(id, name) }
    }

    fun removeFromFolder(id: String, appKey: String) {
        edit { it.removeFromFolder(id, appKey) }
    }

    fun dissolveFolder(id: String) {
        if (openFolderId.value == id) closeFolder()
        edit { it.dissolveFolder(id) }
    }

    fun moveInFolder(id: String, fromKey: String, toKey: String) {
        edit { it.moveInFolder(id, fromKey, toKey) }
    }

    /**
     * Go back to the default alphabetical order without folders.
     */
    fun reset() {
        closeFolder()
        setLayout(AppDrawerLayout())
    }
}
