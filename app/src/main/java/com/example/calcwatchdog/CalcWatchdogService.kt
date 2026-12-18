package com.example.calcwatchdog

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class CalcWatchdogService : Service() {

    companion object {
        const val ACTION_START = "com.example.calcwatchdog.ACTION_START"
        const val ACTION_STOP = "com.example.calcwatchdog.ACTION_STOP"
        private const val CHANNEL_ID = "calc_watchdog_channel"
        private const val NOTIFICATION_ID = 2002

        var isRunning by mutableStateOf(false)
            private set
        var relaunchCount by mutableIntStateOf(0)
            private set
        var detectedCalcPackage by mutableStateOf<String?>(null)
            private set
        var lastStatus by mutableStateOf("Сервіс не активний")
            private set

        private val knownCalcPackages = listOf(
            "com.google.android.calculator",
            "com.android.calculator2",
            "com.sec.android.app.popupcalculator",
            "com.miui.calculator"
        )

        fun findCalculatorPackage(context: Context): String? {
            val pm = context.packageManager

            val catIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_CALCULATOR)
            }
            pm.resolveActivity(catIntent, 0)?.activityInfo?.packageName?.let { return it }

            for (pkg in knownCalcPackages) {
                if (pm.getLaunchIntentForPackage(pkg) != null) return pkg
            }

            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val allApps = pm.queryIntentActivities(launcherIntent, 0)
            for (info in allApps) {
                val pkg = info.activityInfo.packageName
                val label = info.loadLabel(pm).toString().lowercase()
                if (pkg.lowercase().contains("calc") || label.contains("calc") || label.contains("калькулятор")) {
                    return pkg
                }
            }
            return null
        }
    }

    private var scheduler: ScheduledExecutorService? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var calcPackage: String? = null
    private var lastForegroundPackage: String? = null
    private var lastEventTime: Long = 0L
    private var lastLaunchTime: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopWatchdog()
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()
        val notification = buildNotification("Стеження за Калькулятором активне")
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)

        calcPackage = findCalculatorPackage(this)
        mainHandler.post { detectedCalcPackage = calcPackage }

        if (calcPackage == null) {
            mainHandler.post { lastStatus = "Калькулятор не знайдено на пристрої" }
            stopSelf()
            return START_NOT_STICKY
        }

        startWatchdog()
        return START_STICKY
    }

    private fun startWatchdog() {
        if (scheduler != null && !scheduler!!.isShutdown) return

        val now = System.currentTimeMillis()
        lastEventTime = now - 5_000L
        mainHandler.post {
            isRunning = true
            lastStatus = "Запуск Калькулятора..."
        }

        // Одразу відкриваємо Калькулятор при старті сервісу
        launchCalculator()

        // Кожні 1.5 секунди перевіряємо, чи не закрили Калькулятор
        scheduler = Executors.newSingleThreadScheduledExecutor().also { exec ->
            exec.scheduleWithFixedDelay(
                { checkForegroundApp() },
                2500L,
                1500L,
                TimeUnit.MILLISECONDS
            )
        }
    }

    private fun checkForegroundApp() {
        val targetPkg = calcPackage ?: return
        val now = System.currentTimeMillis()
        val usageStats = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager

        val events = usageStats.queryEvents(lastEventTime, now)
        val event = UsageEvents.Event()
        var calcWasClosed = false

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.timeStamp > lastEventTime) {
                lastEventTime = event.timeStamp
            }
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    lastForegroundPackage = event.packageName
                    if (event.packageName == targetPkg) {
                        calcWasClosed = false
                    }
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    if (event.packageName == targetPkg) {
                        calcWasClosed = true
                    }
                }
            }
        }

        val currentPkg = lastForegroundPackage
        val isCalcActive = currentPkg == targetPkg && !calcWasClosed
        val isOwnControlApp = currentPkg == packageName

        // Якщо Калькулятор закрили (перейшли на робочий стіл чи інший додаток) — запускаємо знову
        // Власний додаток CalcWatchdog не перебиваємо, щоб користувач міг натиснути «Зупинити»
        if (!isCalcActive && !isOwnControlApp && (now - lastLaunchTime > 2500L)) {
            launchCalculator()
        } else if (isCalcActive) {
            mainHandler.post { lastStatus = "Калькулятор відкритий ✓" }
        }
    }

    private fun launchCalculator() {
        val targetPkg = calcPackage ?: return
        val launchIntent = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: return

        lastLaunchTime = System.currentTimeMillis()
        lastForegroundPackage = targetPkg

        mainHandler.post {
            try {
                startActivity(launchIntent)
                relaunchCount++
                lastStatus = "Калькулятор перезапущено (#$relaunchCount)"
                updateNotification("Перезапусків Калькулятора: $relaunchCount")
            } catch (e: Exception) {
                lastStatus = "Помилка запуску: ${e.localizedMessage}"
            }
        }
    }

    private fun stopWatchdog() {
        scheduler?.shutdownNow()
        scheduler = null
        mainHandler.post {
            isRunning = false
            lastStatus = "Сервіс зупинено"
        }
    }

    override fun onDestroy() {
        stopWatchdog()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Calc Watchdog Service",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, CalcWatchdogService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("CalcWatchdog активний")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "Зупинити", stopPending)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
    }
}