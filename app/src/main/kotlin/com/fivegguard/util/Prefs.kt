package com.fivegguard.util

import android.content.Context
import androidx.core.content.edit

/**
 * Single source of truth for all user-facing settings.
 * Backed by SharedPreferences so values survive process death.
 */
object Prefs {

    private const val FILE = "fivegguard_prefs"

    // Keys — general
    const val KEY_SERVICE_ENABLED        = "service_enabled"
    const val KEY_SOUND_ENABLED          = "sound_enabled"
    const val KEY_OVERLAY_ENABLED        = "overlay_enabled"
    const val KEY_DEBOUNCE_SECONDS       = "debounce_seconds"
    const val KEY_SELECTED_SIM_SLOT      = "selected_sim_slot"
    const val KEY_BATTERY_OPT_ASKED      = "battery_opt_asked"
    const val KEY_FIRST_TIME_RUN         = "first_time_run"

    // Keys — sounds
    const val KEY_SOUND_DROP_URI         = "sound_drop_uri"      // 5G → 4G
    const val KEY_SOUND_RECOVERY_URI     = "sound_recovery_uri"  // 4G → 5G
    const val KEY_RECOVERY_ALERT_ENABLED = "recovery_alert_enabled"
    const val KEY_LAST_NETWORK_TYPE      = "last_network_type"

    // Keys — data tracker
    const val KEY_DATA_TRACKING_ENABLED  = "data_tracking_enabled"
    const val KEY_DATA_4G_LIMIT_MB       = "data_4g_limit_mb"      // 0 = no limit
    const val KEY_DATA_4G_USED_MB        = "data_4g_used_mb"
    const val KEY_DATA_5G_USED_MB        = "data_5g_used_mb"
    const val KEY_DATA_LAST_RESET        = "data_last_reset"       // local epoch day
    const val KEY_DATA_LIMIT_NOTIFIED    = "data_limit_notified"   // avoid repeat alerts

    // Defaults
    private const val DEFAULT_DEBOUNCE_SECONDS = 5
    private const val DEFAULT_SIM_SLOT         = -1
    private const val DEFAULT_4G_LIMIT_MB      = 1024              // 1 GB

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ── General ──────────────────────────────────────────────────────────────

    fun isServiceEnabled(ctx: Context)   = prefs(ctx).getBoolean(KEY_SERVICE_ENABLED, false)
    fun isSoundEnabled(ctx: Context)     = prefs(ctx).getBoolean(KEY_SOUND_ENABLED, true)
    fun isOverlayEnabled(ctx: Context)   = prefs(ctx).getBoolean(KEY_OVERLAY_ENABLED, true)
    fun getDebounceSeconds(ctx: Context) = prefs(ctx).getInt(KEY_DEBOUNCE_SECONDS, DEFAULT_DEBOUNCE_SECONDS)
    fun getSelectedSimSlot(ctx: Context) = prefs(ctx).getInt(KEY_SELECTED_SIM_SLOT, DEFAULT_SIM_SLOT)
    fun isFirstTimeRun(ctx: Context)     = prefs(ctx).getBoolean(KEY_FIRST_TIME_RUN, true)

    fun setServiceEnabled(ctx: Context, v: Boolean)  = prefs(ctx).edit { putBoolean(KEY_SERVICE_ENABLED, v) }
    fun setSoundEnabled(ctx: Context, v: Boolean)    = prefs(ctx).edit { putBoolean(KEY_SOUND_ENABLED, v) }
    fun setOverlayEnabled(ctx: Context, v: Boolean)  = prefs(ctx).edit { putBoolean(KEY_OVERLAY_ENABLED, v) }
    fun setDebounceSeconds(ctx: Context, v: Int)     = prefs(ctx).edit { putInt(KEY_DEBOUNCE_SECONDS, v) }
    fun setSelectedSimSlot(ctx: Context, v: Int)     = prefs(ctx).edit { putInt(KEY_SELECTED_SIM_SLOT, v) }
    fun setFirstTimeRun(ctx: Context, v: Boolean)    = prefs(ctx).edit { putBoolean(KEY_FIRST_TIME_RUN, v) }

    fun isBatteryOptAsked(ctx: Context)  = prefs(ctx).getBoolean(KEY_BATTERY_OPT_ASKED, false)
    fun setBatteryOptAsked(ctx: Context) = prefs(ctx).edit { putBoolean(KEY_BATTERY_OPT_ASKED, true) }

    // ── Sounds ───────────────────────────────────────────────────────────────

    fun getSoundDropUri(ctx: Context): String?      = prefs(ctx).getString(KEY_SOUND_DROP_URI, null)
    fun getSoundRecoveryUri(ctx: Context): String?  = prefs(ctx).getString(KEY_SOUND_RECOVERY_URI, null)
    fun isRecoveryAlertEnabled(ctx: Context)        = prefs(ctx).getBoolean(KEY_RECOVERY_ALERT_ENABLED, false)

    fun setSoundDropUri(ctx: Context, uri: String?)     = prefs(ctx).edit { putString(KEY_SOUND_DROP_URI, uri) }
    fun setSoundRecoveryUri(ctx: Context, uri: String?) = prefs(ctx).edit { putString(KEY_SOUND_RECOVERY_URI, uri) }
    fun setRecoveryAlertEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit { putBoolean(KEY_RECOVERY_ALERT_ENABLED, v) }

    // ── Data tracker ─────────────────────────────────────────────────────────

    fun isDataTrackingEnabled(ctx: Context)  = prefs(ctx).getBoolean(KEY_DATA_TRACKING_ENABLED, false)
    fun getData4gLimitMb(ctx: Context)       = prefs(ctx).getInt(KEY_DATA_4G_LIMIT_MB, DEFAULT_4G_LIMIT_MB)
    fun getData4gUsedMb(ctx: Context)        = prefs(ctx).getFloat(KEY_DATA_4G_USED_MB, 0f)
    fun getData5gUsedMb(ctx: Context)        = prefs(ctx).getFloat(KEY_DATA_5G_USED_MB, 0f)
    fun getDataLastReset(ctx: Context)       = prefs(ctx).getLong(KEY_DATA_LAST_RESET, 0L)
    fun isDataLimitNotified(ctx: Context)    = prefs(ctx).getBoolean(KEY_DATA_LIMIT_NOTIFIED, false)

    fun setDataTrackingEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit { putBoolean(KEY_DATA_TRACKING_ENABLED, v) }
    fun setData4gLimitMb(ctx: Context, v: Int)           = prefs(ctx).edit { putInt(KEY_DATA_4G_LIMIT_MB, v) }
    fun setData4gUsedMb(ctx: Context, v: Float)          = prefs(ctx).edit { putFloat(KEY_DATA_4G_USED_MB, v) }
    fun setData5gUsedMb(ctx: Context, v: Float)          = prefs(ctx).edit { putFloat(KEY_DATA_5G_USED_MB, v) }
    fun setDataLastReset(ctx: Context, v: Long)          = prefs(ctx).edit { putLong(KEY_DATA_LAST_RESET, v) }
    fun setDataLimitNotified(ctx: Context, v: Boolean)   = prefs(ctx).edit { putBoolean(KEY_DATA_LIMIT_NOTIFIED, v) }
    
    fun getLastNetworkType(ctx: Context): String =
        prefs(ctx).getString(KEY_LAST_NETWORK_TYPE, "UNKNOWN") ?: "UNKNOWN"

    fun setLastNetworkType(ctx: Context, v: String) =
        prefs(ctx).edit { putString(KEY_LAST_NETWORK_TYPE, v) }

    fun resetDailyData(ctx: Context) {
        prefs(ctx).edit {
            putFloat(KEY_DATA_4G_USED_MB, 0f)
            putFloat(KEY_DATA_5G_USED_MB, 0f)
            putBoolean(KEY_DATA_LIMIT_NOTIFIED, false)
            putLong(KEY_DATA_LAST_RESET, System.currentTimeMillis() / 86_400_000L)
        }
    }
}