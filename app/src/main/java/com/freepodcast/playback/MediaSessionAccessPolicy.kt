package com.freepodcast.playback

import java.net.URI
import java.util.Locale

enum class ControllerAccessLevel {
    INTERNAL_APP,
    TRUSTED_SYSTEM_BROWSER,
    REJECTED,
}

/**
 * Pure JVM access-control policy for Media3 session controllers and show-notes deep links.
 */
object MediaSessionAccessPolicy {

    private const val SYSTEM_UID = 1000

    private val TRUSTED_SYSTEM_PACKAGES = setOf(
        "com.android.systemui",
        "com.google.android.projection.gearhead",
        "com.google.android.googlequicksearchbox",
        "com.android.bluetooth",
        "com.google.android.bluetooth",
        "com.google.android.wearable.app",
        "com.google.android.apps.wear.companion",
        "com.samsung.android.app.watchmanager",
        "com.hihonor.systemui",
        "com.huawei.systemui",
        "com.miui.systemui",
        "com.android.car.media",
        "com.android.car.radio",
    )

    fun classifyController(
        callerPackage: String?,
        ownPackage: String,
        callerUid: Int,
        isMediaNotification: Boolean,
        isAutomotive: Boolean,
        isAutoCompanion: Boolean,
    ): ControllerAccessLevel {
        if (!callerPackage.isNullOrBlank() && callerPackage == ownPackage) {
            return ControllerAccessLevel.INTERNAL_APP
        }
        if (
            isMediaNotification ||
            isAutomotive ||
            isAutoCompanion ||
            callerUid == SYSTEM_UID ||
            (!callerPackage.isNullOrBlank() && callerPackage in TRUSTED_SYSTEM_PACKAGES)
        ) {
            return ControllerAccessLevel.TRUSTED_SYSTEM_BROWSER
        }
        return ControllerAccessLevel.REJECTED
    }

    fun isAllowedShowNotesLink(rawUri: String?): Boolean {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "http" && scheme != "https") return false
        if (uri.host.isNullOrBlank()) return false
        if (uri.userInfo != null) return false
        return true
    }
}
