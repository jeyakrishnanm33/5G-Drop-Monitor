@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
package com.fivegguard.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import android.telephony.*
import android.view.*
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.fivegguard.R
import com.fivegguard.ui.MainActivity
import com.fivegguard.util.DataTracker
import com.fivegguard.util.Prefs
import java.util.concurrent.atomic.AtomicBoolean

class NetworkMonitorService : LifecycleService() {

    companion object {
        const val CHANNEL_ID_PERSISTENT = "fivegguard_persistent"
        const val CHANNEL_ID_ALERT      = "fivegguard_alert"
        const val NOTIF_ID_PERSISTENT   = 1
        const val NOTIF_ID_ALERT        = 2
        const val NOTIF_ID_DATA_LIMIT   = 3

        const val ACTION_START = "com.fivegguard.START"
        const val ACTION_STOP  = "com.fivegguard.STOP"

        const val BROADCAST_DATA_UPDATE = "com.fivegguard.DATA_UPDATE"

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, NetworkMonitorService::class.java).apply {
                action = ACTION_START
            })
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, NetworkMonitorService::class.java).apply {
                action = ACTION_STOP
            })
        }

        fun checkAndNotifyDataLimit(ctx: Context) {
            val limitMb = Prefs.getData4gLimitMb(ctx)
            if (limitMb <= 0) return
            if (Prefs.isDataLimitNotified(ctx)) return
            
            val usedMb = Prefs.getData4gUsedMb(ctx)
            if (usedMb >= limitMb.toFloat()) {
                Prefs.setDataLimitNotified(ctx, true)
                sendDataLimitNotification(ctx, usedMb, limitMb)
            }
        }

        private fun sendDataLimitNotification(ctx: Context, usedMb: Float, limitMb: Int) {
            val notificationManager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            
            // Ensure notification channel exists
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val alertChannel = NotificationChannel(
                    CHANNEL_ID_ALERT, "5G Drop Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when your 5G connection changes"
                    enableVibration(true)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                notificationManager.createNotificationChannel(alertChannel)
            }

            val tapIntent = PendingIntent.getActivity(
                ctx, 0,
                Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val usedStr = DataTracker.formatMb(usedMb)
            val limitStr = DataTracker.formatMb(limitMb.toFloat())

            // Completely Emoji-Free alert notification
            val notification = NotificationCompat.Builder(ctx, CHANNEL_ID_ALERT)
                .setSmallIcon(R.drawable.ic_signal_alert)
                .setContentTitle("Warning: 4G Data Limit Reached")
                .setContentText("Used $usedStr of your $limitStr daily 4G limit.")
                .setStyle(NotificationCompat.BigTextStyle()
                    .bigText("You have consumed $usedStr of 4G data today, reaching your $limitStr daily quota limit. Consider switching to Wi-Fi to prevent carrier charges."))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(tapIntent)
                .build()

            notificationManager.notify(NOTIF_ID_DATA_LIMIT, notification)
        }
    }

    // State
    private lateinit var telephonyManager: TelephonyManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var windowManager: WindowManager

    private val debounceHandler = Handler(Looper.getMainLooper())
    private val mediaHandler    = Handler(Looper.getMainLooper())
    private val overlayHandler  = Handler(Looper.getMainLooper())
    private val retryHandler    = Handler(Looper.getMainLooper())

    private var mediaPlayer : MediaPlayer? = null
    private var overlayView : View? = null
    private val dropPending = AtomicBoolean(false)
    private var isMonitoring = false
    private var retryCount = 0

    private var lastNetworkType: String
        get() = Prefs.getLastNetworkType(this)
        set(value) = Prefs.setLastNetworkType(this, value)

    private var telephonyCallback  : TelephonyCallback? = null
    @Suppress("DEPRECATION")
    private var phoneStateListener : android.telephony.PhoneStateListener? = null

    override fun onCreate() {
        super.onCreate()
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopMonitoring()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIF_ID_PERSISTENT, buildPersistentNotification("Monitoring 5G…"))
        DataTracker.resetSampleBaseline()
        startMonitoring()
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        stopMonitoring()
        releaseMediaPlayer()
        removeOverlay()
        debounceHandler.removeCallbacksAndMessages(null)
        mediaHandler.removeCallbacksAndMessages(null)
        overlayHandler.removeCallbacksAndMessages(null)
        retryHandler.removeCallbacksAndMessages(null)
    }

    private fun startMonitoring() {
        if (isMonitoring) return
        isMonitoring = true
        retryCount = 0
        
        // Start data tracking
        if (Prefs.isDataTrackingEnabled(this)) {
            DataTracker.startTracking(this, lastNetworkType)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startMonitoringApi31()
        } else {
            startMonitoringLegacy()
        }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    private fun startMonitoringApi31() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        
        try {
            val cb = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                    
                override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) = handleDisplayInfo(info)
            }
            telephonyCallback = cb
            telephonyManager.registerTelephonyCallback(mainExecutor, cb)
        } catch (e: SecurityException) {
            scheduleRetry()
        } catch (e: Exception) {
            e.printStackTrace()
            scheduleRetry()
        }
    }

    @Suppress("DEPRECATION")
    private fun startMonitoringLegacy() {
        try {
            val listener = object : android.telephony.PhoneStateListener() {
                override fun onDataConnectionStateChanged(state: Int, networkType: Int) {
                    handleNetworkTypeChange(networkTypeToString(networkType))
                }
            }
            phoneStateListener = listener
            telephonyManager.listen(listener,
                android.telephony.PhoneStateListener.LISTEN_DATA_CONNECTION_STATE)
        } catch (e: SecurityException) {
            scheduleRetry()
        } catch (e: Exception) {
            e.printStackTrace()
            scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        if (retryCount >= 5) return
        
        retryHandler.postDelayed({
            if (isMonitoring) {
                retryCount++
                startMonitoring()
            }
        }, 5000L * (retryCount + 1))
    }

    private fun stopMonitoring() {
        isMonitoring = false
        DataTracker.stopTracking()
        debounceHandler.removeCallbacksAndMessages(null)
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                telephonyCallback?.let { telephonyManager.unregisterTelephonyCallback(it) }
            } catch (e: Exception) { }
        } else {
            @Suppress("DEPRECATION")
            try {
                phoneStateListener?.let {
                    telephonyManager.listen(it, android.telephony.PhoneStateListener.LISTEN_NONE)
                }
            } catch (e: Exception) { }
        }
        telephonyCallback = null
        phoneStateListener = null
    }

    @Suppress("DEPRECATION")
    private fun handleDisplayInfo(info: TelephonyDisplayInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        
        val selectedSlot = Prefs.getSelectedSimSlot(this)
        if (selectedSlot != -1) {
            val slotIndex = getSlotIndexForSubId(telephonyManager.subscriptionId)
            if (slotIndex != selectedSlot) return
        }
        
        val typeName = when (info.overrideNetworkType) {
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA,
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE,
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> "NR"
            else -> networkTypeToString(info.networkType)
        }
        handleNetworkTypeChange(typeName)
    }

    private fun handleNetworkTypeChange(newType: String) {
        val previous = lastNetworkType
        if (newType == previous) return

        // Update data tracker
        if (Prefs.isDataTrackingEnabled(this) && previous != "UNKNOWN") {
            DataTracker.updateNetworkType(this, newType)
            sendBroadcast(Intent(BROADCAST_DATA_UPDATE))
            checkAndNotifyDataLimit(this)
        }

        lastNetworkType = newType
        updatePersistentNotification(newType)

        val is4gType = newType == "LTE" || newType == "LTE_CA"
        val was4gType = previous == "LTE" || previous == "LTE_CA"
        
        val droppedTo4g = previous == "NR" && is4gType
        val recoveredTo5g = was4gType && newType == "NR"

        when {
            droppedTo4g -> {
                debounceHandler.removeCallbacksAndMessages(null)
                dropPending.set(true)
                scheduleDebouncedAlert(false)
            }
            recoveredTo5g -> {
                debounceHandler.removeCallbacksAndMessages(null)
                dropPending.set(false)
                notificationManager.cancel(NOTIF_ID_ALERT)
                if (Prefs.isRecoveryAlertEnabled(this)) {
                    fireAlert(true)
                }
            }
            else -> {
                if (dropPending.get()) {
                    debounceHandler.removeCallbacksAndMessages(null)
                    dropPending.set(false)
                }
            }
        }
    }

    private fun scheduleDebouncedAlert(isRecovery: Boolean) {
        val debounceMs = Prefs.getDebounceSeconds(this) * 1000L
        debounceHandler.postDelayed({
            if (dropPending.getAndSet(false)) {
                fireAlert(isRecovery)
            }
        }, debounceMs)
    }

    private fun fireAlert(isRecovery: Boolean) {
        sendAlertNotification(isRecovery)
        if (Prefs.isSoundEnabled(this)) playAlarmSound(isRecovery)
        if (Prefs.isOverlayEnabled(this)) showOverlay(isRecovery)
    }

    private fun sendAlertNotification(isRecovery: Boolean) {
        val tapIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Completely Emoji-Free alert notification
        val (title, body) = if (isRecovery)
            "Connection Restored: 5G" to "Back on 5G -- unlimited data is active again."
        else
            "Warning: 5G Disconnected" to "Now using 4G LTE -- your daily cellular data limit is active."

        val notification = NotificationCompat.Builder(this, CHANNEL_ID_ALERT)
            .setSmallIcon(R.drawable.ic_signal_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(tapIntent)
            .build()

        notificationManager.notify(NOTIF_ID_ALERT, notification)
    }

    private fun playAlarmSound(isRecovery: Boolean) {
        releaseMediaPlayer()
        
        try {
            val savedUri = if (isRecovery)
                Prefs.getSoundRecoveryUri(this)
            else
                Prefs.getSoundDropUri(this)
            
            val uri: Uri = if (!savedUri.isNullOrEmpty()) {
                try {
                    val parsedUri = Uri.parse(savedUri)
                    if (parsedUri.scheme == "file") {
                        val file = java.io.File(parsedUri.path ?: "")
                        if (file.exists() && file.canRead()) {
                            parsedUri
                        } else {
                            getDefaultAlarmUri()
                        }
                    } else {
                        try {
                            contentResolver.openInputStream(parsedUri)?.close()
                            parsedUri
                        } catch (e: Exception) {
                            getDefaultAlarmUri()
                        }
                    }
                } catch (e: Exception) {
                    getDefaultAlarmUri()
                }
            } else {
                getDefaultAlarmUri()
            }
            
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@NetworkMonitorService, uri)
                prepare()
                start()
                
                mediaHandler.postDelayed({ releaseMediaPlayer() }, 4000)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            releaseMediaPlayer()
            tryPlayDefaultSound()
        }
    }

    private fun getDefaultAlarmUri(): Uri {
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getValidRingtoneUri(this)
    }

    private fun tryPlayDefaultSound() {
        try {
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@NetworkMonitorService, getDefaultAlarmUri())
                prepare()
                start()
                
                mediaHandler.postDelayed({ releaseMediaPlayer() }, 4000)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseMediaPlayer() {
        mediaHandler.removeCallbacksAndMessages(null)
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) { }
        mediaPlayer = null
    }

    private fun showOverlay(isRecovery: Boolean) {
        removeOverlay()
        
        try {
            val view = LayoutInflater.from(this).inflate(R.layout.overlay_alert, null)

            // Completely Emoji-Free HUD overlay
            val message = if (isRecovery)
                "Connection Restored: 5G -- unlimited data is active."
            else
                "Warning: 5G Disconnected -- now on 4G LTE. Cellular quota active."

            val tvMessage = view.findViewById<TextView>(R.id.tv_overlay_message)
            val tvDismiss = view.findViewById<TextView>(R.id.tv_dismiss)
            
            tvMessage.text = message
            tvDismiss.setOnClickListener { removeOverlay() }

            val bgRes = if (isRecovery) R.drawable.bg_overlay_recovery else R.drawable.bg_overlay_alert
            view.background = getDrawable(bgRes)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 80
            }

            windowManager.addView(view, params)
            overlayView = view
            overlayHandler.postDelayed({ removeOverlay() }, 8000)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun removeOverlay() {
        overlayHandler.removeCallbacksAndMessages(null)
        overlayView?.let {
            try { 
                windowManager.removeView(it) 
            } catch (_: Exception) { }
            overlayView = null
        }
    }

    private fun updatePersistentNotification(networkType: String) {
        val label = when (networkType) {
            "NR" -> "5G (NR) Connected -- Unlimited"
            "LTE", "LTE_CA" -> "4G LTE Active -- Cellular Quota Active"
            else -> "$networkType Connected"
        }
        notificationManager.notify(NOTIF_ID_PERSISTENT, buildPersistentNotification(label))
    }

    private fun buildPersistentNotification(text: String): Notification {
        val tapIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID_PERSISTENT)
            .setSmallIcon(R.drawable.ic_signal_alert)
            .setContentTitle("5G Guard")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(tapIntent)
            .build()
    }

    private fun createNotificationChannels() {
        val persistentChannel = NotificationChannel(
            CHANNEL_ID_PERSISTENT, "5G Guard Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows current network type in the status bar"
            setShowBadge(false)
        }
        val alertChannel = NotificationChannel(
            CHANNEL_ID_ALERT, "5G Drop Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when your 5G connection changes"
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(persistentChannel)
        notificationManager.createNotificationChannel(alertChannel)
    }

    @Suppress("DEPRECATION")
    private fun networkTypeToString(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "NR"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA -> "H+"
        TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE -> "2G"
        TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
        TelephonyManager.NETWORK_TYPE_UNKNOWN -> "UNKNOWN"
        19 -> "LTE_CA"
        else -> "UNKNOWN"
    }

    private fun getSlotIndexForSubId(subId: Int): Int = try {
        val sm = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE)
                as? android.telephony.SubscriptionManager
        sm?.getActiveSubscriptionInfo(subId)?.simSlotIndex ?: -1
    } catch (_: Exception) { -1 }
}