package com.omnifloat.os.service

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.omnifloat.os.MainActivity
import com.omnifloat.os.R
import com.omnifloat.os.data.PrefsRepository

class FloatingOverlayService : LifecycleService() {

    private lateinit var windowManager: WindowManager
    private lateinit var repo: PrefsRepository

    private var edgeHandleView: View? = null
    private var sidebarPanelView: View? = null
    private var floatingWindowView: View? = null
    private var blackoutView: View? = null

    private var lastTapTime = 0L

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        repo = PrefsRepository.getInstance(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        startAsForeground()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_STOP -> {
                removeAllOverlays()
                repo.updateConfig { it.copy(isServiceRunning = false) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_BLACKOUT -> {
                if (edgeHandleView == null) showEdgeHandle()
                showBlackoutCurtain()
            }
            ACTION_REFRESH -> {
                removeEdgeHandle()
                showEdgeHandle()
            }
            else -> {
                if (edgeHandleView == null) {
                    showEdgeHandle()
                }
            }
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("OmniFloat OS Aktif")
            .setContentText("Smart Edge Sidebar siap digunakan di layar")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "OmniFloat Overlay Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun dp(value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics
        ).toInt()
    }

    private fun buildBaseLayoutParams(
        width: Int,
        height: Int,
        focusable: Boolean = false
    ): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!focusable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (repo.config.value.lockScreenBypass) {
            @Suppress("DEPRECATION")
            flags = flags or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        }

        return WindowManager.LayoutParams(
            width,
            height,
            type,
            flags,
            PixelFormat.TRANSLUCENT
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showEdgeHandle() {
        if (edgeHandleView != null) return
        val cfg = repo.config.value

        val handle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#38BDF8"))
                cornerRadius = dp(8f).toFloat()
                setStroke(dp(1f), Color.parseColor("#E0F2FE"))
            }
            alpha = cfg.handleOpacity
        }

        val params = buildBaseLayoutParams(
            width = dp(10f),
            height = dp(cfg.handleHeightDp),
            focusable = false
        ).apply {
            gravity = (if (cfg.isRightSide) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            y = 0
        }

        var initialY = 0
        var initialTouchY = 0f
        var moved = false

        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (kotlin.math.abs(dy) > 12) moved = true
                    params.y = initialY + dy
                    windowManager.updateViewLayout(handle, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleSidebarPanel()
                    }
                    true
                }
                else -> false
            }
        }

        edgeHandleView = handle
        windowManager.addView(handle, params)
    }

    private fun removeEdgeHandle() {
        edgeHandleView?.let {
            runCatching { windowManager.removeView(it) }
        }
        edgeHandleView = null
    }

    private fun toggleSidebarPanel() {
        if (sidebarPanelView != null) {
            removeSidebarPanel()
            return
        }

        val cfg = repo.config.value
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(14f), dp(12f), dp(14f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE0F172A"))
                cornerRadius = dp(20f).toFloat()
                setStroke(dp(1.5f), Color.parseColor("#38BDF8"))
            }
        }

        val header = TextView(this).apply {
            text = "OmniFloat Dock"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 14f
            setPadding(0, 0, 0, dp(8f))
        }
        root.addView(header)

        fun createDockButton(title: String, onClick: () -> Unit): Button {
            return Button(this).apply {
                text = title
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1E293B"))
                    cornerRadius = dp(12f).toFloat()
                }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(40f)
                ).apply {
                    bottomMargin = dp(6f)
                }
                layoutParams = lp
                setOnClickListener {
                    removeSidebarPanel()
                    onClick()
                }
            }
        }

        root.addView(createDockButton("Floating Workspace") {
            openFloatingWorkspace()
        })

        root.addView(createDockButton("AMOLED Blackout") {
            showBlackoutCurtain()
        })

        root.addView(createDockButton("Buka Dashboard") {
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(launch)
        })

        val divider = TextView(this).apply {
            text = "Aplikasi Cepat"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
            setPadding(0, dp(4f), 0, dp(6f))
        }
        root.addView(divider)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(210f)
            )
        }
        val appListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val pm = packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
            .filter { it.activityInfo?.packageName != packageName }
            .distinctBy { it.activityInfo?.packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }
            .take(15)

        for (info in apps) {
            val pkg = info.activityInfo.packageName
            val label = info.loadLabel(pm).toString()
            appListLayout.addView(createDockButton(label) {
                launchAppFreeformOrNormal(pkg)
            })
        }

        scroll.addView(appListLayout)
        root.addView(scroll)

        root.addView(createDockButton("Tutup Dock") {
            // Already closed in click handler
        })

        val params = buildBaseLayoutParams(
            width = dp(210f),
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            focusable = false
        ).apply {
            gravity = (if (cfg.isRightSide) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            x = dp(16f)
        }

        sidebarPanelView = root
        windowManager.addView(root, params)
    }

    private fun removeSidebarPanel() {
        sidebarPanelView?.let {
            runCatching { windowManager.removeView(it) }
        }
        sidebarPanelView = null
    }

    private fun launchAppFreeformOrNormal(pkg: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(pkg) ?: return
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (repo.config.value.freeformLaunchEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val options = ActivityOptions.makeBasic()
                val bounds = Rect(dp(40f), dp(120f), dp(340f), dp(560f))
                options.setLaunchBounds(bounds)
                startActivity(launchIntent, options.toBundle())
                return
            } catch (_: Exception) {
                // Fallback to standard launch if OEM blocks freeform bounds
            }
        }
        startActivity(launchIntent)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun openFloatingWorkspace() {
        if (floatingWindowView != null) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(12f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F50B1220"))
                cornerRadius = dp(18f).toFloat()
                setStroke(dp(1.5f), Color.parseColor("#38BDF8"))
            }
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "OmniFloat Mini Window (Geser)"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val closeBtn = Button(this).apply {
            text = "X"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#DC2626"))
                cornerRadius = dp(8f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(36f), dp(34f))
            setOnClickListener { removeFloatingWorkspace() }
        }

        topBar.addView(title)
        topBar.addView(closeBtn)
        container.addView(topBar)

        val noteInput = EditText(this).apply {
            hint = "Catatan cepat melayang..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = dp(12f).toFloat()
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8f)
            }
            layoutParams = lp
        }
        container.addView(noteInput)

        val params = buildBaseLayoutParams(
            width = dp(280f),
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            focusable = true
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(40f)
            y = dp(140f)
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f

        topBar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(container, params)
                    true
                }
                else -> false
            }
        }

        floatingWindowView = container
        windowManager.addView(container, params)
    }

    private fun removeFloatingWorkspace() {
        floatingWindowView?.let {
            runCatching { windowManager.removeView(it) }
        }
        floatingWindowView = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBlackoutCurtain() {
        if (blackoutView != null) return

        val curtain = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
        }

        val hint = TextView(this).apply {
            text = "AMOLED Blackout Aktif\nKetuk 2x cepat untuk membuka layar"
            setTextColor(Color.parseColor("#334155"))
            textSize = 13f
            gravity = Gravity.CENTER
        }
        curtain.addView(hint)

        curtain.setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - lastTapTime < 450L) {
                removeBlackoutCurtain()
                Toast.makeText(this, "AMOLED Blackout dinonaktifkan", Toast.LENGTH_SHORT).show()
            } else {
                lastTapTime = now
            }
        }

        val params = buildBaseLayoutParams(
            width = WindowManager.LayoutParams.MATCH_PARENT,
            height = WindowManager.LayoutParams.MATCH_PARENT,
            focusable = true
        )

        blackoutView = curtain
        repo.updateConfig { it.copy(isBlackoutActive = true) }
        windowManager.addView(curtain, params)
    }

    private fun removeBlackoutCurtain() {
        blackoutView?.let {
            runCatching { windowManager.removeView(it) }
        }
        blackoutView = null
        repo.updateConfig { it.copy(isBlackoutActive = false) }
    }

    private fun removeAllOverlays() {
        removeBlackoutCurtain()
        removeFloatingWorkspace()
        removeSidebarPanel()
        removeEdgeHandle()
    }

    override fun onDestroy() {
        removeAllOverlays()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "omnifloat_overlay_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.omnifloat.os.ACTION_START"
        const val ACTION_STOP = "com.omnifloat.os.ACTION_STOP"
        const val ACTION_REFRESH = "com.omnifloat.os.ACTION_REFRESH"
        const val ACTION_BLACKOUT = "com.omnifloat.os.ACTION_BLACKOUT"
    }
}
