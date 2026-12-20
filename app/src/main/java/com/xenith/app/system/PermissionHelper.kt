package com.xenith.app.system

import android.Manifest
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

enum class HealthConnectStatus {
    AVAILABLE,
    UPDATE_REQUIRED,
    NOT_INSTALLED,
}

data class PermissionSnapshot(
    val usageStatsGranted: Boolean,
    val overlayGranted: Boolean,
    val notificationsGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val healthConnectStatus: HealthConnectStatus,
)

object PermissionHelper {
    private const val OP_GET_USAGE_STATS = "android:get_usage_stats"
    private const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"
    private const val PLATFORM_HEALTH_CONNECT_ACTION = "android.health.connect.action.HEALTH_HOME_SETTINGS"

    fun snapshot(context: Context): PermissionSnapshot {
        return PermissionSnapshot(
            usageStatsGranted = hasUsageStatsPermission(context),
            overlayGranted = hasOverlayPermission(context),
            notificationsGranted = hasNotificationPermission(context),
            batteryOptimizationIgnored = isIgnoringBatteryOptimizations(context),
            healthConnectStatus = getHealthConnectStatus(context),
        )
    }

    /**
     * Checks `PACKAGE_USAGE_STATS` using [AppOpsManager.unsafeCheckOpNoThrow] on API 29+
     * with a safe fallback to `checkOpNoThrow` for API 26–28.
     */
    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                OP_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                OP_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }

        return when (mode) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT -> {
                context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) ==
                    PackageManager.PERMISSION_GRANTED
            }
            else -> false
        }
    }

    fun hasOverlayPermission(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    /**
     * Checks runtime `POST_NOTIFICATIONS` on API 33+ and verifies notifications are enabled.
     */
    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Optional Health Connect availability probe without pulling in the full Health Connect SDK yet.
     */
    fun getHealthConnectStatus(context: Context): HealthConnectStatus {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val intent = Intent(PLATFORM_HEALTH_CONNECT_ACTION)
            if (intent.resolveActivity(pm) != null) {
                return HealthConnectStatus.AVAILABLE
            }
        }
        return try {
            val info = pm.getPackageInfo(HEALTH_CONNECT_PACKAGE, 0)
            if (info.applicationInfo?.enabled == true) {
                HealthConnectStatus.AVAILABLE
            } else {
                HealthConnectStatus.UPDATE_REQUIRED
            }
        } catch (_: PackageManager.NameNotFoundException) {
            HealthConnectStatus.NOT_INSTALLED
        }
    }

    /**
     * Opens the system battery optimization list manually so users can exempt Xenith themselves.
     * Deliberately does NOT use `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` or declare
     * `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` in AndroidManifest.xml.
     */
    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            openAppDetailsSettings(context)
        }
    }

    fun openUsageAccessSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafely(context, intent)
    }

    fun openOverlaySettings(context: Context): Boolean {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafely(context, intent)
    }

    fun openNotificationSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafely(context, intent)
    }

    private fun openAppDetailsSettings(context: Context): Boolean {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startSafely(context, intent)
    }

    private fun startSafely(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
