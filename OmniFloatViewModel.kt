package com.omnifloat.os.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.omnifloat.os.data.PrefsRepository
import com.omnifloat.os.model.AppShortcutItem
import com.omnifloat.os.model.OmniFloatConfig
import com.omnifloat.os.service.FloatingOverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PermissionState(
    val canDrawOverlays: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false
)

class OmniFloatViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = PrefsRepository.getInstance(application)
    val config: StateFlow<OmniFloatConfig> = repo.config

    private val _permissions = MutableStateFlow(PermissionState())
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    private val _installedApps = MutableStateFlow<List<AppShortcutItem>>(emptyList())
    val installedApps: StateFlow<List<AppShortcutItem>> = _installedApps.asStateFlow()

    init {
        refreshPermissions()
        loadInstalledApps()
    }

    fun refreshPermissions() {
        val ctx = getApplication<Application>()
        val overlayGranted = Settings.canDrawOverlays(ctx)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryIgnored = pm.isIgnoringBatteryOptimizations(ctx.packageName)
        _permissions.value = PermissionState(
            canDrawOverlays = overlayGranted,
            ignoringBatteryOptimizations = batteryIgnored
        )
    }

    private fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val pm = ctx.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val apps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
                .mapNotNull { resolveInfo ->
                    val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == ctx.packageName) return@mapNotNull null
                    val label = resolveInfo.loadLabel(pm).toString()
                    AppShortcutItem(label = label, packageName = pkg)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
            _installedApps.value = apps
        }
    }

    fun toggleService(enable: Boolean) {
        val ctx = getApplication<Application>()
        if (enable && !Settings.canDrawOverlays(ctx)) {
            refreshPermissions()
            return
        }
        repo.updateConfig { it.copy(isServiceRunning = enable) }
        val intent = Intent(ctx, FloatingOverlayService::class.java).apply {
            action = if (enable) FloatingOverlayService.ACTION_START else FloatingOverlayService.ACTION_STOP
        }
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        } else {
            ctx.stopService(intent)
        }
    }

    fun setSide(isRight: Boolean) {
        repo.updateConfig { it.copy(isRightSide = isRight) }
        notifyServiceRefresh()
    }

    fun setHandleHeight(heightDp: Float) {
        repo.updateConfig { it.copy(handleHeightDp = heightDp) }
        notifyServiceRefresh()
    }

    fun setHandleOpacity(opacity: Float) {
        repo.updateConfig { it.copy(handleOpacity = opacity) }
        notifyServiceRefresh()
    }

    fun setLockScreenBypass(enabled: Boolean) {
        repo.updateConfig { it.copy(lockScreenBypass = enabled) }
        notifyServiceRefresh()
    }

    fun setFreeformLaunch(enabled: Boolean) {
        repo.updateConfig { it.copy(freeformLaunchEnabled = enabled) }
    }

    fun triggerBlackout() {
        val ctx = getApplication<Application>()
        if (!Settings.canDrawOverlays(ctx)) return
        val intent = Intent(ctx, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_BLACKOUT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    private fun notifyServiceRefresh() {
        val ctx = getApplication<Application>()
        if (config.value.isServiceRunning && Settings.canDrawOverlays(ctx)) {
            val intent = Intent(ctx, FloatingOverlayService::class.java).apply {
                action = FloatingOverlayService.ACTION_REFRESH
            }
            ctx.startService(intent)
        }
    }
}
