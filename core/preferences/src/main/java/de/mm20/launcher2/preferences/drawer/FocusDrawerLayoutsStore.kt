package de.mm20.launcher2.preferences.drawer

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import de.mm20.launcher2.settings.BaseSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * App drawer layouts of the focus modes, by focus mode id. A mode without an entry uses the
 * normal layout until it is rearranged for the first time.
 */
@Serializable
data class FocusDrawerLayouts(
    val layouts: Map<String, AppDrawerLayout> = emptyMap(),
)

/**
 * Persists [FocusDrawerLayouts] to `drawer_layout_focus.json`. Included in backups.
 */
class FocusDrawerLayoutsStore internal constructor(
    private val context: Context,
) : BaseSettings<FocusDrawerLayouts>(
    context,
    fileName = "drawer_layout_focus.json",
    serializer = FocusDrawerLayoutsSerializer,
    migrations = emptyList(),
    corruptionHandler = ReplaceFileCorruptionHandler { FocusDrawerLayouts() },
) {
    val data: Flow<FocusDrawerLayouts>
        get() = context.dataStore.data

    suspend fun save(focusId: String, layout: AppDrawerLayout) {
        context.dataStore.updateData { it.copy(layouts = it.layouts + (focusId to layout)) }
    }
}

internal object FocusDrawerLayoutsSerializer : Serializer<FocusDrawerLayouts> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    override val defaultValue: FocusDrawerLayouts
        get() = FocusDrawerLayouts()

    @OptIn(ExperimentalSerializationApi::class)
    override suspend fun readFrom(input: InputStream): FocusDrawerLayouts {
        try {
            return json.decodeFromStream(input)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Cannot read json.", e)
        } catch (e: SerializationException) {
            throw CorruptionException("Cannot read json.", e)
        } catch (e: IOException) {
            throw CorruptionException("Cannot read json.", e)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    override suspend fun writeTo(t: FocusDrawerLayouts, output: OutputStream) {
        json.encodeToStream(t, output)
    }
}
