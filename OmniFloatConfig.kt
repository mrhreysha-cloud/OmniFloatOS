package com.omnifloat.os.model

data class OmniFloatConfig(
    val isServiceRunning: Boolean = false,
    val isRightSide: Boolean = true,
    val handleHeightDp: Float = 130f,
    val handleOpacity: Float = 0.85f,
    val lockScreenBypass: Boolean = true,
    val freeformLaunchEnabled: Boolean = true,
    val isBlackoutActive: Boolean = false
)

data class AppShortcutItem(
    val label: String,
    val packageName: String
)
