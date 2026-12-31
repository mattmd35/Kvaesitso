package de.mm20.launcher2.ui.mindfullaunch

import android.app.Activity
import android.content.Context
import android.content.Intent
import de.mm20.launcher2.mindfullaunch.MindfulLaunch
import de.mm20.launcher2.search.AppShortcut
import de.mm20.launcher2.search.Application
import de.mm20.launcher2.search.SavableSearchable
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Called by every launch path. If the app is watched, the launch is replaced by the pause screen
 * ([MindfulLaunchActivity]), which opens the app afterwards if the user still wants to.
 */
object MindfulLaunchGate : KoinComponent {
    private val mindfulLaunch: MindfulLaunch by inject()

    /**
     * The searchable waiting behind the pause screen. Same process, so it is simply held here.
     */
    internal var pending: SavableSearchable? = null

    /**
     * Leaving or switching an active focus mode, waiting behind the pause screen.
     */
    internal class FocusChange(val modeName: String, val apply: () -> Unit)

    internal var pendingFocusChange: FocusChange? = null

    /**
     * Runs [apply] right away if no focus mode is on; otherwise only after getting through the
     * pause screen, so leaving focus is a decision too.
     */
    fun changeFocus(context: Context, apply: () -> Unit) {
        val active = mindfulLaunch.currentFocus()
        if (active == null) {
            apply()
            return
        }
        pendingFocusChange = FocusChange(active.mode.name, apply)
        val intent = Intent(context, MindfulLaunchActivity::class.java)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun packageOf(searchable: SavableSearchable): String? = when (searchable) {
        is Application -> searchable.componentName.packageName
        is AppShortcut -> searchable.componentName?.packageName
        else -> null
    }

    /**
     * @return true if the launch was intercepted; the caller must not launch [searchable] itself.
     */
    fun intercept(context: Context, searchable: SavableSearchable): Boolean {
        val packageName = packageOf(searchable) ?: return false
        if (!mindfulLaunch.shouldPause(packageName)) return false
        pending = searchable
        val intent = Intent(context, MindfulLaunchActivity::class.java)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }
}
