package com.omnifloat.os.data

import android.content.Context
import com.omnifloat.os.model.OmniFloatConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class PrefsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("omnifloat_prefs", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<OmniFloatConfig> = _config.asStateFlow()

    private fun loadConfig(): OmniFloatConfig {
        return OmniFloatConfig(
            isServiceRunning = prefs.getBoolean("is_service_running", false),
            isRightSide = prefs.getBoolean("is_right_side", true),
            handleHeightDp = prefs.getFloat("handle_height_dp", 130f),
            handleOpacity = prefs.getFloat("handle_opacity", 0.85f),
            lockScreenBypass = prefs.getBoolean("lock_screen_bypass", true),
            freeformLaunchEnabled = prefs.getBoolean("freeform_launch_enabled", true),
            isBlackoutActive = false
        )
    }

    fun updateConfig(transform: (OmniFloatConfig) -> OmniFloatConfig) {
        _config.update { current ->
            val updated = transform(current)
            prefs.edit()
                .putBoolean("is_service_running", updated.isServiceRunning)
                .putBoolean("is_right_side", updated.isRightSide)
                .putFloat("handle_height_dp", updated.handleHeightDp)
                .putFloat("handle_opacity", updated.handleOpacity)
                .putBoolean("lock_screen_bypass", updated.lockScreenBypass)
                .putBoolean("freeform_launch_enabled", updated.freeformLaunchEnabled)
                .apply()
            updated
        }
    }

    companion object {
        @Volatile
        private var instance: PrefsRepository? = null

        fun getInstance(context: Context): PrefsRepository {
            return instance ?: synchronized(this) {
                instance ?: PrefsRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
