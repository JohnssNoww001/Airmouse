package com.airmouse.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color

data class AppIconOption(
    val id: String,
    val label: String,
    val aliasClass: String,
    val bgColor: Color,
    val mouseColor: Color,
    val waveColor: Color
)

val AppIconOptions = listOf(
    AppIconOption("classic", "Classic", "com.airmouse.IconClassic", Color(0xFF2456E6), Color.White, Color(0xFF8CF5D2)),
    AppIconOption("nothing", "Nothing", "com.airmouse.IconNothing", Color(0xFF0B0B0C), Color(0xFFF5F5F5), Color(0xFFD71921)),
    AppIconOption("obsidian", "Obsidian", "com.airmouse.IconObsidian", Color(0xFF181A1F), Color(0xFFE3E3E3), Color(0xFFA8C7FA)),
    AppIconOption("forest", "Forest", "com.airmouse.IconForest", Color(0xFF0F6E52), Color.White, Color(0xFFB6F5DC)),
    AppIconOption("coral", "Coral", "com.airmouse.IconCoral", Color(0xFFC74736), Color.White, Color(0xFFFFDAD4)),
    AppIconOption("iris", "Iris", "com.airmouse.IconIris", Color(0xFF5B43C9), Color.White, Color(0xFFDFD4FF)),
    AppIconOption("frost", "Frost", "com.airmouse.IconFrost", Color(0xFFE8F0FE), Color(0xFF1A3A8A), Color(0xFF2456E6))
)

/** Switches the launcher icon via PackageManager activity-alias toggling. */
fun applyAppIcon(context: Context, iconId: String) {
    val pm = context.packageManager
    val pkg = context.packageName
    for (option in AppIconOptions) {
        val state = if (option.id == iconId) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        pm.setComponentEnabledSetting(
            ComponentName(pkg, option.aliasClass),
            state,
            PackageManager.DONT_KILL_APP
        )
    }
}
