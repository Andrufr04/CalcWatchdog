package com.example.calcwatchdog

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                CalcWatchdogScreen()
            }
        }
    }
}

private fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    } else {
        @Suppress("DEPRECATION")
        appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    }
    return mode == AppOpsManager.MODE_ALLOWED
}

@Composable
fun CalcWatchdogScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var usageGranted by remember { mutableStateOf(hasUsageStatsPermission(context)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val calcPkg = remember { CalcWatchdogService.findCalculatorPackage(context) }

    // Автоматично оновлюємо статуси дозволів при поверненні з Налаштувань
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageGranted = hasUsageStatsPermission(context)
                overlayGranted = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isRunning = CalcWatchdogService.isRunning
    val relaunchCount = CalcWatchdogService.relaunchCount
    val lastStatus = CalcWatchdogService.lastStatus

    fun startWatchdogService() {
        val intent = Intent(context, CalcWatchdogService::class.java).apply {
            action = CalcWatchdogService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopWatchdogService() {
        val intent = Intent(context, CalcWatchdogService::class.java).apply {
            action = CalcWatchdogService.ACTION_STOP
        }
        context.startService(intent)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        startWatchdogService()
    }

    fun handleStartClick() {
        if (!usageGranted || !overlayGranted) {
            Toast.makeText(context, "Спочатку надай обидва дозволи вище", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startWatchdogService()
        }
    }

    val bg = Color(0xFFF3F5F9)
    val cardBg = Color(0xFFFFFFFF)
    val border = Color(0xFFDDE3EC)
    val blue = Color(0xFF2563EB)
    val green = Color(0xFF15803D)
    val red = Color(0xFFDC2626)
    val ink = Color(0xFF0F172A)
    val muted = Color(0xFF64748B)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Заголовок
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "CALCULATOR WATCHDOG SERVICE",
                fontFamily = FontFamily.Monospace,
                color = blue,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Сторож Калькулятора",
                color = ink,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black
            )
            Text(
                text = "Якщо закрити Калькулятор (Назад / Додому), сервіс автоматично відкриє його знову.",
                color = muted,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        }

        // Статус сервісу
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = cardBg,
            border = BorderStroke(1.dp, if (isRunning) green.copy(alpha = 0.5f) else border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(if (isRunning) green else muted)
                    )
                    Column {
                        Text(
                            text = lastStatus,
                            color = ink,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Пакет: ${calcPkg ?: "не знайдено"}",
                            fontFamily = FontFamily.Monospace,
                            color = muted,
                            fontSize = 11.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = bg,
                    border = BorderStroke(1.dp, border)
                ) {
                    Text(
                        text = "Запусків: $relaunchCount",
                        fontFamily = FontFamily.Monospace,
                        color = blue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Блок необхідних дозволів
        Text(
            text = "НЕОБХІДНІ ДОЗВОЛИ",
            fontFamily = FontFamily.Monospace,
            color = muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        PermissionCard(
            title = "1. Доступ до використання",
            subtitle = "Щоб сервіс бачив, коли Калькулятор закрили",
            granted = usageGranted,
            onOpenSettings = {
                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        )

        PermissionCard(
            title = "2. Поверх інших вікон",
            subtitle = "Щоб дозволити запуск Калькулятора з фону",
            granted = overlayGranted,
            onOpenSettings = {
                val uri = Uri.parse("package:${context.packageName}")
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri))
            }
        )

        Spacer(modifier = Modifier.weight(1f))

        // Кнопка запуску / зупинки
        val ready = usageGranted && overlayGranted && calcPkg != null
        Button(
            onClick = { if (isRunning) stopWatchdogService() else handleStartClick() },
            enabled = isRunning || ready,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isRunning) red else blue,
                contentColor = Color.White,
                disabledContainerColor = border,
                disabledContentColor = muted
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Text(
                text = if (isRunning) "Зупинити сервіс" else "Запустити сервіс та Калькулятор",
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Text(
            text = "Порада: зупинити сервіс можна в будь-який момент кнопкою «Зупинити» у шторці сповіщень.",
            color = muted,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )
    }
}

@Composable
private fun PermissionCard(
    title: String,
    subtitle: String,
    granted: Boolean,
    onOpenSettings: () -> Unit
) {
    val green = Color(0xFF15803D)
    val blue = Color(0xFF2563EB)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, if (granted) green.copy(alpha = 0.45f) else Color(0xFFDDE3EC)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color(0xFF0F172A),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    color = Color(0xFF64748B),
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            if (granted) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFDCFCE7)
                ) {
                    Text(
                        text = "Надано ✓",
                        color = green,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            } else {
                Button(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = blue),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text("Увімкнути", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}