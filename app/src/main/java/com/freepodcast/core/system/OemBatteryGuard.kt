package com.freepodcast.core.system

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

enum class OemVendor {
    HONOR_HUAWEI,
    XIAOMI,
    SAMSUNG,
    OPPO_REALME_ONEPLUS,
    VIVO,
    OTHER,
}

data class BatteryRestrictionStatus(
    val vendor: OemVendor,
    val isBackgroundRestricted: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val shouldWarnUser: Boolean,
)

/**
 * Inspects Android background restriction and OEM battery optimization status using standard
 * platform APIs and opens system settings without requiring special manifest permissions.
 */
object OemBatteryGuard {

    fun detectVendor(manufacturer: String, brand: String): OemVendor {
        val normalized = "${manufacturer.trim().lowercase(Locale.US)} ${brand.trim().lowercase(Locale.US)}"
        return when {
            "honor" in normalized || "huawei" in normalized -> OemVendor.HONOR_HUAWEI
            "xiaomi" in normalized || "redmi" in normalized || "poco" in normalized -> OemVendor.XIAOMI
            "samsung" in normalized -> OemVendor.SAMSUNG
            "oppo" in normalized || "realme" in normalized || "oneplus" in normalized -> OemVendor.OPPO_REALME_ONEPLUS
            "vivo" in normalized || "iqoo" in normalized -> OemVendor.VIVO
            else -> OemVendor.OTHER
        }
    }

    fun shouldWarn(
        vendor: OemVendor,
        isBackgroundRestricted: Boolean,
        isIgnoringBatteryOptimizations: Boolean,
    ): Boolean {
        return isBackgroundRestricted || (!isIgnoringBatteryOptimizations && vendor != OemVendor.OTHER)
    }

    fun checkStatus(context: Context): BatteryRestrictionStatus {
        val appContext = context.applicationContext
        val vendor = detectVendor(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())

        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isIgnoringBatteryOptimizations = runCatching {
            powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
        }.getOrDefault(false)

        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isBackgroundRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                activityManager?.isBackgroundRestricted ?: false
            }.getOrDefault(false)
        } else {
            false
        }

        return BatteryRestrictionStatus(
            vendor = vendor,
            isBackgroundRestricted = isBackgroundRestricted,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            shouldWarnUser = shouldWarn(
                vendor = vendor,
                isBackgroundRestricted = isBackgroundRestricted,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            ),
        )
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val batterySettingsIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(batterySettingsIntent)
            true
        } catch (_: ActivityNotFoundException) {
            openAppDetailsSettings(context)
        } catch (_: SecurityException) {
            openAppDetailsSettings(context)
        } catch (_: Exception) {
            false
        }
    }

    private fun openAppDetailsSettings(context: Context): Boolean {
        val appDetailsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(appDetailsIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
