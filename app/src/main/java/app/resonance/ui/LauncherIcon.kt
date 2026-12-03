package app.resonance.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import app.resonance.ui.theme.AccentOption

/**
 * Each accent has its own launcher activity-alias and adaptive icon. Switching
 * the accent enables that alias and disables the other fifteen, so the home
 * screen icon matches the in-app palette.
 */
object LauncherIcon {
    fun sync(context: Context, option: AccentOption) {
        val manager = context.packageManager
        val target = ComponentName(context.packageName, option.launcherAlias)

        val targetState = manager.getComponentEnabledSetting(target)
        val targetEnabled = targetState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (targetState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                option == AccentOption.Emerald)

        val stale = AccentOption.all.filter { accent ->
            if (accent == option) return@filter false
            val state = manager.getComponentEnabledSetting(
                ComponentName(context.packageName, accent.launcherAlias)
            )
            state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
                !(state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                    accent != AccentOption.Emerald)
        }
        if (targetEnabled && stale.isEmpty()) return

        if (!targetEnabled) {
            manager.setComponentEnabledSetting(
                target,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        stale.forEach { accent ->
            manager.setComponentEnabledSetting(
                ComponentName(context.packageName, accent.launcherAlias),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
