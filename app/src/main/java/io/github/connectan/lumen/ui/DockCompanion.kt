package io.github.connectan.lumen.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * An optional companion that lives on the dock. A build may supply one (see [HomeExtras]); the public
 * source has none, so nothing here changes anything unless a build adds it.
 */
interface DockCompanion {
    /** Sits right above the dock and reserves its own height, so no icon is ever placed under it. */
    @Composable fun Strip(state: LauncherState, enabled: Boolean, homeAlpha: () -> Float)

    /** Draws over the whole launcher, so the companion is not held to its strip. */
    @Composable fun Overlay(state: LauncherState, enabled: Boolean)

    /** Put on the launcher's root: takes only the touches that land on the companion. */
    @Composable fun touch(state: LauncherState, enabled: Boolean): Modifier

    /** Extra rows for the companion's section of the settings. */
    @Composable fun SettingsRows(enabled: Boolean)
}

object HomeExtras {
    @Volatile var dock: DockCompanion? = null
}
