package com.rfmarcos.sofadrop.companion

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

enum class DeviceMode {
    FIRE_OS_8,
    FIRE_OS_7,
    GOOGLE_TV,
    ANDROID_TV;

    val isFireTv: Boolean
        get() = this == FIRE_OS_8 || this == FIRE_OS_7

    val usesDreamService: Boolean
        get() = this != FIRE_OS_8

    fun usesDirectSelfAdb(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        isFireTv || sdkInt < 30

    fun supportsWirelessPairing(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        !isFireTv && sdkInt >= 30

    companion object {
        private const val FEATURE_FIRE_TV = "amazon.hardware.fire_tv"
        private const val FEATURE_GOOGLE_TV = "com.google.android.feature.AMATI_EXPERIENCE"

        fun detect(context: Context): DeviceMode {
            val pm = context.packageManager
            val isFireTv = pm.hasSystemFeature(FEATURE_FIRE_TV)
            val isGoogleTv = pm.hasSystemFeature(FEATURE_GOOGLE_TV)
            val hasDreamPicker = Intent(Settings.ACTION_DREAM_SETTINGS).resolveActivity(pm) != null
            return detect(isFireTv, isGoogleTv, Build.VERSION.SDK_INT, hasDreamPicker)
        }

        internal fun detect(
            isFireTv: Boolean,
            isGoogleTv: Boolean,
            sdkInt: Int,
            hasDreamPicker: Boolean,
        ): DeviceMode = when {
            isFireTv -> if (sdkInt >= 30) FIRE_OS_8 else FIRE_OS_7
            isGoogleTv -> GOOGLE_TV
            hasDreamPicker || sdkInt < 30 -> ANDROID_TV
            else -> GOOGLE_TV
        }
    }
}
