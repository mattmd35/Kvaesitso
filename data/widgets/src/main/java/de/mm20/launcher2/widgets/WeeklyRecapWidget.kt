package de.mm20.launcher2.widgets

import android.content.Context
import de.mm20.launcher2.database.entities.PartialWidgetEntity
import java.util.UUID

/**
 * Screen time and pause screen numbers of the last 7 days, compared to the week before.
 */
data class WeeklyRecapWidget(
    override val id: UUID,
) : Widget() {
    override fun toDatabaseEntity(): PartialWidgetEntity {
        return PartialWidgetEntity(id = id, type = Type, config = null)
    }

    override fun getLabel(context: Context): String {
        return context.getString(R.string.widget_name_weekly_recap)
    }

    companion object {
        const val Type = "weekly_recap"
    }
}
