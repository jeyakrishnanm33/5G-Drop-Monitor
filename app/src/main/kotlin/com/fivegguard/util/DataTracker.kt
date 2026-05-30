package com.fivegguard.util

import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.os.Handler
import android.os.Looper
import com.fivegguard.service.NetworkMonitorService
import java.util.Calendar

object DataTracker {
    
    private var lastTotalBytes = 0L
    private var lastTimestamp = 0L
    private var currentNetworkType = "UNKNOWN"
    private var isTracking = false
    private val trackingHandler = Handler(Looper.getMainLooper())
    private var trackingRunnable: Runnable? = null
    private var temp4gBytes = 0L
    private var temp5gBytes = 0L
    private const val SAMPLE_INTERVAL_MS = 3000L

    /**
     * Checks if the day has changed in the device's local timezone.
     * If yes, automatically clears today's 4G and 5G data usage to 0 MB.
     */
    private fun checkAndResetAtMidnight(ctx: Context) {
        val calendar = Calendar.getInstance()
        val currentLocalDay = (calendar.get(Calendar.YEAR) * 366L) + calendar.get(Calendar.DAY_OF_YEAR)
        val lastResetDay = Prefs.getDataLastReset(ctx)
        
        if (lastResetDay == 0L) {
            // First time run: record today's date so we don't clear existing data
            Prefs.setDataLastReset(ctx, currentLocalDay)
        } else if (currentLocalDay > lastResetDay) {
            Prefs.resetDailyData(ctx)
            resetSampleBaseline()
            // Record that reset is done for the new day
            Prefs.setDataLastReset(ctx, currentLocalDay)
            ctx.sendBroadcast(Intent(NetworkMonitorService.BROADCAST_DATA_UPDATE))
        }
    }
    
    fun startTracking(ctx: Context, networkType: String) {
        checkAndResetAtMidnight(ctx)
        currentNetworkType = networkType
        if (isTracking) return
        
        val currentTotal = getTotalBytes()
        if (currentTotal < 0) return
        
        lastTotalBytes = currentTotal
        lastTimestamp = System.currentTimeMillis()
        isTracking = true
        
        trackingRunnable = object : Runnable {
            override fun run() {
                if (isTracking) {
                    trackDataUsage(ctx)
                    trackingHandler.postDelayed(this, SAMPLE_INTERVAL_MS)
                }
            }
        }
        trackingHandler.post(trackingRunnable!!)
    }
    
    fun stopTracking() {
        isTracking = false
        trackingRunnable?.let { trackingHandler.removeCallbacks(it) }
        commitTempData()
    }
    
    fun updateNetworkType(ctx: Context, newType: String) {
        checkAndResetAtMidnight(ctx)
        if (currentNetworkType == newType) return
        commitTempData(ctx)
        currentNetworkType = newType
        lastTotalBytes = getTotalBytes()
        lastTimestamp = System.currentTimeMillis()
    }
    
    private fun trackDataUsage(ctx: Context) {
        checkAndResetAtMidnight(ctx)
        val currentTotal = getTotalBytes()
        if (currentTotal < 0) return
        
        val currentTime = System.currentTimeMillis()
        
        if (lastTotalBytes == 0L) {
            lastTotalBytes = currentTotal
            lastTimestamp = currentTime
            return
        }
        
        val deltaBytes = currentTotal - lastTotalBytes
        val deltaTime = currentTime - lastTimestamp
        
        // UPGRADE: 
        // 1. Removed the 50MB speed limit so high-speed 5G transfers are not ignored.
        // 2. Expanded time sanity window to 30s to prevent sample drops when CPU is busy.
        // 3. Added a 1GB safety check (1,000,000,000 bytes) to filter any OS reporting glitches.
        if (deltaBytes > 0 && deltaBytes < 1_000_000_000L && deltaTime in 1000..30000) {
            when (currentNetworkType) {
                "NR" -> temp5gBytes += deltaBytes
                "LTE", "LTE_CA" -> temp4gBytes += deltaBytes
            }
            
            if (temp4gBytes >= 1_048_576 || temp5gBytes >= 1_048_576) {
                commitTempData(ctx)
                ctx.sendBroadcast(Intent(NetworkMonitorService.BROADCAST_DATA_UPDATE))
                // Send standard alarm notification when 4G limit is crossed inside background tracking
                NetworkMonitorService.checkAndNotifyDataLimit(ctx)
            }
        }
        
        lastTotalBytes = currentTotal
        lastTimestamp = currentTime
    }
    
    private fun commitTempData(ctx: Context? = null) {
        if (temp4gBytes > 0 && ctx != null) {
            val current4g = Prefs.getData4gUsedMb(ctx)
            Prefs.setData4gUsedMb(ctx, current4g + (temp4gBytes / 1_048_576f))
            temp4gBytes = 0
        }
        
        if (temp5gBytes > 0 && ctx != null) {
            val current5g = Prefs.getData5gUsedMb(ctx)
            Prefs.setData5gUsedMb(ctx, current5g + (temp5gBytes / 1_048_576f))
            temp5gBytes = 0
        }
    }
    
    private fun commitTempData() {
        temp4gBytes = 0
        temp5gBytes = 0
    }
    
    /**
     * UPGRADE: Swapped from global network bytes to mobile-only (cellular) network bytes.
     * This guarantees that data consumed over Wi-Fi is never counted.
     */
    private fun getTotalBytes(): Long {
        val rx = TrafficStats.getMobileRxBytes() // ONLY cellular download bytes
        val tx = TrafficStats.getMobileTxBytes() // ONLY cellular upload bytes
        
        return if (rx > 0 && tx > 0 && rx != TrafficStats.UNSUPPORTED.toLong()) {
            rx + tx
        } else {
            -1L
        }
    }
    
    fun resetSampleBaseline() {
        lastTotalBytes = getTotalBytes()
        lastTimestamp = System.currentTimeMillis()
    }
    
    fun formatMb(mb: Float): String = when {
        mb >= 1024f -> "%.2f GB".format(mb / 1024f)
        mb >= 1f -> "%.1f MB".format(mb)
        mb > 0f -> "< 1 MB"
        else -> "0 MB"
    }
    
    fun progressPercent(usedMb: Float, limitMb: Int): Int {
        if (limitMb <= 0) return 0
        return ((usedMb / limitMb.toFloat()) * 100).toInt().coerceIn(0, 100)
    }
}