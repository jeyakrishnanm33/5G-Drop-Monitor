package com.fivegguard.ui

import com.fivegguard.util.AudioFileManager
import android.widget.Toast
import android.Manifest
import android.app.Dialog
import android.content.*
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import com.fivegguard.R
import com.fivegguard.databinding.ActivityMainBinding
import com.fivegguard.service.NetworkMonitorService
import com.fivegguard.util.DataTracker
import com.fivegguard.util.Prefs

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var simSlots: List<Pair<Int, String>> = emptyList()
    private var pendingRingtonePicker: String = ""
    private var isPendingEnable = false  // Track if we need to enable after permissions
    private var onboardingDialog: Dialog? = null // Active onboarding dialog tracker

    private val dataUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshDataCard()
    }

    // Dynamic Pages Enum
    enum class Page {
        HOME, TRACK, HELP, FAQS
    }

    // Permission launchers
    private val requestPhonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onboardingDialog?.let { refreshOnboardingSwitches(it) }
        if (granted) {
            checkNotificationPermission()
        } else {
            showPermissionDeniedDialog("Phone State")
            binding.switchMonitor.isChecked = false
            isPendingEnable = false
        }
    }

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        onboardingDialog?.let { refreshOnboardingSwitches(it) }
        if (granted) {
            checkOverlayPermission()
        } else {
            showPermissionDeniedDialog("Notifications")
            binding.switchMonitor.isChecked = false
            isPendingEnable = false
        }
    }

    private val ringtonePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        @Suppress("DEPRECATION")
        val uri = result.data
            ?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        
        if (uri != null) {
            when (pendingRingtonePicker) {
                "drop" -> {
                    val savedUri = AudioFileManager.saveCustomSound(this, uri, "drop")
                    if (savedUri != null) {
                        Prefs.setSoundDropUri(this, savedUri)
                        Toast.makeText(this, "Custom drop sound saved", Toast.LENGTH_SHORT).show()
                    } else {
                        Prefs.setSoundDropUri(this, null)
                        Toast.makeText(this, "Failed to save custom sound, using default", Toast.LENGTH_LONG).show()
                    }
                    refreshSoundLabels()
                }
                "recovery" -> {
                    val savedUri = AudioFileManager.saveCustomSound(this, uri, "recovery")
                    if (savedUri != null) {
                        Prefs.setSoundRecoveryUri(this, savedUri)
                        Toast.makeText(this, "Custom recovery sound saved", Toast.LENGTH_SHORT).show()
                    } else {
                        Prefs.setSoundRecoveryUri(this, null)
                        Toast.makeText(this, "Failed to save custom sound, using default", Toast.LENGTH_LONG).show()
                    }
                    refreshSoundLabels()
                }
            }
        } else {
            when (pendingRingtonePicker) {
                "drop" -> {
                    Prefs.setSoundDropUri(this, null)
                    refreshSoundLabels()
                }
                "recovery" -> {
                    Prefs.setSoundRecoveryUri(this, null)
                    refreshSoundLabels()
                }
            }
        }
    }

    // Lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        // Show welcome onboarding slides on first time run
        if (Prefs.isFirstTimeRun(this)) {
            showOnboardingDialog()
        } else {
            askBatteryOptimization()
            requestUsageStatsPermission()
        }
        
        loadSimSlots()
        setupUI()
        refreshUI()
        
        // Default to Home page initially
        showPage(Page.HOME)
    }

    override fun onResume() {
        super.onResume()
        refreshUI()
        
        // Auto-refresh the onboarding permission switches when user returns from settings
        onboardingDialog?.let {
            if (it.isShowing) {
                refreshOnboardingSwitches(it)
            }
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(
                dataUpdateReceiver,
                IntentFilter(NetworkMonitorService.BROADCAST_DATA_UPDATE),
                RECEIVER_NOT_EXPORTED
            )
        } else {
            registerReceiver(
                dataUpdateReceiver,
                IntentFilter(NetworkMonitorService.BROADCAST_DATA_UPDATE)
            )
        }
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(dataUpdateReceiver) } catch (_: Exception) {}
    }

    // Dynamic Multi-Tab Page Router with active Bottom Nav Indicator Pills
    private fun showPage(page: Page) {
        // Instantly close side drawer if navigating
        binding.drawerLayout.closeDrawer(GravityCompat.START)

        // Swap view visibility states
        binding.pageHome.visibility = if (page == Page.HOME) View.VISIBLE else View.GONE
        binding.pageDataTrack.visibility = if (page == Page.TRACK) View.VISIBLE else View.GONE
        binding.pageHelp.visibility = if (page == Page.HELP) View.VISIBLE else View.GONE
        binding.pageFaqs.visibility = if (page == Page.FAQS) View.VISIBLE else View.GONE

        // Update header bar title text programmatically (emoji-free)
        binding.tvHeaderTitle.text = when (page) {
            Page.HOME, Page.TRACK -> "5G Guard"
            Page.HELP -> "Usage Guide"
            Page.FAQS -> "Technical FAQs"
        }

        // Active and Inactive design system colors
        val activeColor = ContextCompat.getColor(this, R.color.status_active)
        val inactiveColor = ContextCompat.getColor(this, android.R.color.darker_gray)

        // Render M3 Navigation indicator pills and bold active text states
        if (page == Page.HOME) {
            binding.layoutTabHomePill.setBackgroundResource(R.drawable.bg_nav_pill)
            binding.ivTabHomeIcon.setColorFilter(activeColor)
            binding.tvTabHomeText.setTextColor(activeColor)
            binding.tvTabHomeText.paint.isFakeBoldText = true

            binding.layoutTabTrackPill.background = null
            binding.ivTabTrackIcon.setColorFilter(inactiveColor)
            binding.tvTabTrackText.setTextColor(inactiveColor)
            binding.tvTabTrackText.paint.isFakeBoldText = false
        } else if (page == Page.TRACK) {
            binding.layoutTabHomePill.background = null
            binding.ivTabHomeIcon.setColorFilter(inactiveColor)
            binding.tvTabHomeText.setTextColor(inactiveColor)
            binding.tvTabHomeText.paint.isFakeBoldText = false

            binding.layoutTabTrackPill.setBackgroundResource(R.drawable.bg_nav_pill)
            binding.ivTabTrackIcon.setColorFilter(activeColor)
            binding.tvTabTrackText.setTextColor(activeColor)
            binding.tvTabTrackText.paint.isFakeBoldText = true
        } else {
            // If viewing Help or FAQs pages, clear both active bottom tab highlights
            binding.layoutTabHomePill.background = null
            binding.ivTabHomeIcon.setColorFilter(inactiveColor)
            binding.tvTabHomeText.setTextColor(inactiveColor)
            binding.tvTabHomeText.paint.isFakeBoldText = false

            binding.layoutTabTrackPill.background = null
            binding.ivTabTrackIcon.setColorFilter(inactiveColor)
            binding.tvTabTrackText.setTextColor(inactiveColor)
            binding.tvTabTrackText.paint.isFakeBoldText = false
        }
    }

    // UI setup
    private fun setupUI() {
        // Header hamburger action
        binding.btnHamburger.setOnClickListener {
            binding.drawerLayout.openDrawer(GravityCompat.START)
        }

        // Bottom Navigation click handlers
        binding.btnTabHome.setOnClickListener {
            showPage(Page.HOME)
        }

        binding.btnTabTrack.setOnClickListener {
            showPage(Page.TRACK)
        }

        // Drawer Menu Navigation click handlers
        binding.btnDrawerHome.setOnClickListener {
            showPage(Page.HOME)
        }

        binding.btnDrawerTrack.setOnClickListener {
            showPage(Page.TRACK)
        }

        binding.btnDrawerHelp.setOnClickListener {
            showPage(Page.HELP)
        }

        binding.btnDrawerFaqs.setOnClickListener {
            showPage(Page.FAQS)
        }

        // Drawer menu email feedback trigger
        binding.btnDrawerFeedback.setOnClickListener {
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            try {
                val intent = Intent(Intent.ACTION_SENDTO).apply {
                    data = Uri.parse("mailto:5gguardfeedback@gmail.com?subject=5G%20Guard%20Feedback")
                }
                startActivity(Intent.createChooser(intent, "Send Technical Feedback"))
            } catch (e: Exception) {
                Toast.makeText(this, "No email client installed", Toast.LENGTH_SHORT).show()
            }
        }

        binding.switchMonitor.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                onUserEnableMonitor()
            } else {
                onUserDisableMonitor()
            }
        }

        binding.switchSound.setOnCheckedChangeListener { _, checked ->
            Prefs.setSoundEnabled(this, checked)
            binding.layoutSoundPickers.visibility = if (checked) View.VISIBLE else View.GONE
        }

        binding.switchRecoveryAlert.setOnCheckedChangeListener { _, checked ->
            Prefs.setRecoveryAlertEnabled(this, checked)
        }

        binding.switchOverlay.setOnCheckedChangeListener { _, checked ->
            if (checked && !Settings.canDrawOverlays(this)) {
                binding.switchOverlay.isChecked = false
                promptOverlayPermission()
            } else {
                Prefs.setOverlayEnabled(this, checked)
            }
        }

        binding.btnOverlaySettings.setOnClickListener { openOverlaySettings() }

        binding.btnPickDropSound.setOnClickListener { openRingtonePicker("drop") }
        binding.btnPickRecoverySound.setOnClickListener { openRingtonePicker("recovery") }

        binding.sliderDebounce.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val s = value.toInt()
                Prefs.setDebounceSeconds(this, s)
                binding.tvDebounceValue.text = "${s}s"
            }
        }

        // Master switch toggle
        binding.switchDataTracking.setOnCheckedChangeListener { _, checked ->
            Prefs.setDataTrackingEnabled(this, checked)
            binding.layoutDataTrackingDetails.visibility = if (checked) View.VISIBLE else View.GONE
            
            if (checked) {
                DataTracker.resetSampleBaseline()
                if (Prefs.isServiceEnabled(this)) {
                    DataTracker.startTracking(this, Prefs.getLastNetworkType(this))
                }
            } else {
                DataTracker.stopTracking()
            }
        }

        binding.sliderDataLimit.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val mb = value.toInt()
                Prefs.setData4gLimitMb(this, mb)
                Prefs.setDataLimitNotified(this, false)
                refreshDataCard()
            }
        }

        binding.btnResetData.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset daily statistics?")
                .setMessage("This will clear today's 4G and 5G cellular usage stats to zero.")
                .setPositiveButton("Reset") { _, _ ->
                    Prefs.resetDailyData(this)
                    DataTracker.resetSampleBaseline()
                    refreshDataCard()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }


        setupSimSpinner()
    }

    // Onboarding presenter (5-Switch Verification System)
    private fun showOnboardingDialog() {
        val dialog = Dialog(this, android.R.style.Theme_NoTitleBar_Fullscreen)
        dialog.setContentView(R.layout.dialog_onboarding)
        dialog.setCancelable(false)
        onboardingDialog = dialog

        val layoutIntro = dialog.findViewById<LinearLayout>(R.id.layoutIntro)
        val layoutPermissions = dialog.findViewById<LinearLayout>(R.id.layoutPermissions)
        val btnNext = dialog.findViewById<Button>(R.id.btnOnboardingNext)
        val btnGetStarted = dialog.findViewById<Button>(R.id.btnOnboardingGetStarted)

        // Initialize state of permission toggles
        refreshOnboardingSwitches(dialog)

        // Step 1: Click next to proceed to permissions checkpoint
        btnNext.setOnClickListener {
            layoutIntro.visibility = View.GONE
            layoutPermissions.visibility = View.VISIBLE
        }

        // Step 2: Strict Lockout & Checkpoint Verification
        btnGetStarted.setOnClickListener {
            val usageAccessOk = isUsageAccessGranted()
            val basePermissionsOk = allPermissionsGranted()
            val overlayOk = Settings.canDrawOverlays(this)

            if (basePermissionsOk && usageAccessOk && overlayOk) {
                // All permissions granted! Dismiss and enter app.
                Prefs.setFirstTimeRun(this, false)
                dialog.dismiss()
                onboardingDialog = null
                askBatteryOptimization()
            } else {
                Toast.makeText(
                    this,
                    "Mandatory: Turn on all switches below to unlock the app!",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        
        dialog.show()
    }

    /**
     * Refreshes the green switch states dynamically in the Onboarding screen
     * and links toggling them to launching their respective Android Settings pages.
     */
    private fun refreshOnboardingSwitches(dialog: Dialog) {
        val switchPhone = dialog.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchOnboardingPhone)
        val switchNotif = dialog.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchOnboardingNotif)
        val switchUsage = dialog.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchOnboardingUsage)
        val switchOverlay = dialog.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchOnboardingOverlay)
        val switchRestricted = dialog.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchOnboardingRestricted)
        
        val phoneGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val usageGranted = isUsageAccessGranted()
        val overlayGranted = Settings.canDrawOverlays(this)
        val restrictedGranted = isUsageAccessGranted()

        // Temporarily clear listeners
        switchPhone.setOnCheckedChangeListener(null)
        switchNotif.setOnCheckedChangeListener(null)
        switchUsage.setOnCheckedChangeListener(null)
        switchOverlay.setOnCheckedChangeListener(null)
        switchRestricted.setOnCheckedChangeListener(null)

        switchPhone.isChecked = phoneGranted
        switchNotif.isChecked = notifGranted
        switchUsage.isChecked = usageGranted
        switchOverlay.isChecked = overlayGranted
        switchRestricted.isChecked = restrictedGranted

        // Bind Switch 1: Phone State
        switchPhone.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                requestPhonePermission.launch(Manifest.permission.READ_PHONE_STATE)
            }
        }

        // Bind Switch 2: Notifications
        switchNotif.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        // Bind Switch 3: Usage Access
        switchUsage.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                try {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                } catch (e: Exception) {
                    Toast.makeText(this, "Unable to open Usage settings", Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Bind Switch 4: Visual Overlay
        switchOverlay.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    Toast.makeText(this, "Unable to open Overlay settings", Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Bind Switch 5: Restricted settings bypass launcher
        switchRestricted.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    })
                } catch (e: Exception) {
                    Toast.makeText(this, "Unable to open App Info settings", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun isUsageAccessGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val appOps = getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            @Suppress("DEPRECATION")
            val mode = appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                packageName
            )
            mode == android.app.AppOpsManager.MODE_ALLOWED
        } else true
    }

    private fun requestUsageStatsPermission() {
        if (!isUsageAccessGranted()) {
            AlertDialog.Builder(this)
                .setTitle("Usage Access Permission Required")
                .setMessage("5G Guard needs usage access to track mobile data usage accurately. If the switch says 'Unavailable' or Restricted, please allow Restricted settings in your app configuration first.")
                .setPositiveButton("Open Settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
                .setNegativeButton("Skip", null)
                .show()
        }
    }

    private fun setupSimSpinner() {
        if (simSlots.size <= 1) {
            binding.layoutSimSelector.visibility = View.GONE
            return
        }
        binding.layoutSimSelector.visibility = View.VISIBLE
        val labels = mutableListOf("Any SIM") + simSlots.map { it.second }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerSim.adapter = adapter
        val saved = Prefs.getSelectedSimSlot(this)
        val position = if (saved == -1) 0 else simSlots.indexOfFirst { it.first == saved } + 1
        binding.spinnerSim.setSelection(position.coerceAtLeast(0))
        binding.spinnerSim.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>, v: View?, pos: Int, id: Long) {
                Prefs.setSelectedSimSlot(this@MainActivity, if (pos == 0) -1 else simSlots[pos - 1].first)
            }
            override fun onNothingSelected(p: AdapterView<*>) {}
        }
    }

    // Refresh UI
    private fun refreshUI() {
        val enabled = Prefs.isServiceEnabled(this)
        binding.switchMonitor.setOnCheckedChangeListener(null)
        binding.switchMonitor.isChecked = enabled
                binding.switchMonitor.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                onUserEnableMonitor()
            } else {
                onUserDisableMonitor()
            }
        }
        binding.switchSound.isChecked = Prefs.isSoundEnabled(this)
        binding.switchRecoveryAlert.isChecked = Prefs.isRecoveryAlertEnabled(this)
        binding.switchOverlay.isChecked = Prefs.isOverlayEnabled(this) && Settings.canDrawOverlays(this)
        binding.switchDataTracking.isChecked = Prefs.isDataTrackingEnabled(this)

        binding.layoutSoundPickers.visibility =
            if (Prefs.isSoundEnabled(this)) View.VISIBLE else View.GONE
        binding.layoutDataTrackingDetails.visibility =
            if (Prefs.isDataTrackingEnabled(this)) View.VISIBLE else View.GONE

        val debounce = Prefs.getDebounceSeconds(this)
        binding.sliderDebounce.value = debounce.toFloat()
        binding.tvDebounceValue.text = "${debounce}s"

        val limitMb = Prefs.getData4gLimitMb(this)
        binding.sliderDataLimit.value = limitMb.toFloat().coerceIn(100f, 5120f)

        val overlayGranted = Settings.canDrawOverlays(this)
        binding.bannerOverlayPermission.visibility =
            if (Prefs.isOverlayEnabled(this) && !overlayGranted) View.VISIBLE else View.GONE

        refreshSoundLabels()
        refreshDataCard()
        updateStatusCard(enabled)
    }

    private fun refreshSoundLabels() {
        binding.tvDropSoundName.text = getRingtoneName(Prefs.getSoundDropUri(this), "Default Alarm")
        binding.tvRecoverySoundName.text = getRingtoneName(Prefs.getSoundRecoveryUri(this), "Default Alarm")
    }

    private fun refreshDataCard() {
        // Timezone-aware local midnight check for the UI
        val calendar = java.util.Calendar.getInstance()
        val currentLocalDay = (calendar.get(java.util.Calendar.YEAR) * 366L) + calendar.get(java.util.Calendar.DAY_OF_YEAR)
        val lastResetDay = Prefs.getDataLastReset(this)
        
        if (lastResetDay == 0L) {
            Prefs.setDataLastReset(this, currentLocalDay)
        } else if (currentLocalDay > lastResetDay) {
            Prefs.resetDailyData(this)
            DataTracker.resetSampleBaseline()
        }

        val used4g = Prefs.getData4gUsedMb(this)
        val used5g = Prefs.getData5gUsedMb(this)
        val limitMb = Prefs.getData4gLimitMb(this)

        binding.tvData4gUsed.text = DataTracker.formatMb(used4g)
        binding.tvData5gUsed.text = DataTracker.formatMb(used5g)
        binding.tvDataLimitValue.text = DataTracker.formatMb(limitMb.toFloat())

        // Toggle warning banner display inside the app (emoji-free)
        val limitExceeded = limitMb > 0 && used4g >= limitMb.toFloat()
        binding.bannerData4gLimitExceeded.visibility = if (limitExceeded) View.VISIBLE else View.GONE

        // 4G progress bar scales perfectly off the 4G daily limit set by the user
        val percent4g = DataTracker.progressPercent(used4g, limitMb)
        binding.progressData4g.progress = percent4g
        binding.tvData4gPercent.text = "$percent4g%"

        val colorRes = when {
            percent4g >= 90 -> R.color.data_critical
            percent4g >= 70 -> R.color.data_warning
            else -> R.color.data_ok
        }
        binding.progressData4g.setIndicatorColor(ContextCompat.getColor(this, colorRes))

        // Decoupled: 5G is unlimited, so benchmark its visual progress bar against a static 5 GB baseline
        // to prevent 4G limit adjustments from affecting the 5G visual display.
        val percent5g = ((used5g / 5120f) * 100).toInt().coerceIn(0, 100)
        binding.progressData5g.progress = percent5g
    }

    private fun updateStatusCard(running: Boolean) {
        binding.tvStatus.text = if (running) "Monitoring Active" else "Monitoring Inactive"
        binding.tvStatusSub.text = if (running)
            "Secured: You will be alerted when 5G drops to 4G"
        else
            "Enable toggle to start tracking connection drops"
        val colorRes = if (running) R.color.status_active else R.color.status_inactive
        binding.cardStatus.setCardBackgroundColor(ContextCompat.getColor(this, colorRes))
    }

    // Enable / disable with fixed permission flow
    private fun onUserEnableMonitor() {
        if (!allPermissionsGranted()) {
            isPendingEnable = true
            binding.switchMonitor.isChecked = false // Reset UI for now
            requestRequiredPermissions()
            return
        }
        
        if (Prefs.isOverlayEnabled(this) && !Settings.canDrawOverlays(this)) {
            isPendingEnable = true
            binding.switchMonitor.isChecked = false
            promptOverlayPermission()
            return
        }
        
        isPendingEnable = false
        Prefs.setServiceEnabled(this, true)
        NetworkMonitorService.start(this)
        refreshUI()
    }

    private fun onUserDisableMonitor() {
        isPendingEnable = false
        Prefs.setServiceEnabled(this, false)
        NetworkMonitorService.stop(this)
        refreshUI()
    }

    // Ringtone picker
    private fun openRingtonePicker(type: String) {
        pendingRingtonePicker = type
        val currentUri = when (type) {
            "drop" -> Prefs.getSoundDropUri(this)
            "recovery" -> Prefs.getSoundRecoveryUri(this)
            else -> null
        }
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(
                RingtoneManager.EXTRA_RINGTONE_TYPE,
                RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_RINGTONE
            )
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            putExtra(
                RingtoneManager.EXTRA_RINGTONE_TITLE,
                if (type == "drop") "5G Drop Sound" else "5G Recovery Sound"
            )
            currentUri?.let {
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it))
            }
        }
        ringtonePicker.launch(intent)
    }

    private fun getRingtoneName(uriString: String?, fallback: String): String {
        if (uriString.isNullOrEmpty()) return fallback
        return try {
            RingtoneManager.getRingtone(this, Uri.parse(uriString))
                ?.getTitle(this) ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    // Permissions with fixed flow
    private fun allPermissionsGranted(): Boolean {
        val phone = ContextCompat.checkSelfPermission(
            this, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
        
        return phone && notif
    }

    private fun requestRequiredPermissions() {
        val phoneGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        
        if (!phoneGranted) {
            requestPhonePermission.launch(Manifest.permission.READ_PHONE_STATE)
        } else {
            checkNotificationPermission()
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            
            if (!granted) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        checkOverlayPermission()
    }

    private fun checkOverlayPermission() {
        if (Prefs.isOverlayEnabled(this) && !Settings.canDrawOverlays(this)) {
            promptOverlayPermission()
        } else if (isPendingEnable) {
            isPendingEnable = false
            binding.switchMonitor.isChecked = true
            onUserEnableMonitor()
        }
    }

    private fun promptOverlayPermission() {
        AlertDialog.Builder(this)
            .setTitle("Overlay Permission Required")
            .setMessage("To display visual notifications when your 5G drops, 5G Guard requires drawing permissions over other apps.")
            .setPositiveButton("Open Settings") { _, _ ->
                openOverlaySettings()
            }
            .setNegativeButton("Skip") { _, _ ->
                Prefs.setOverlayEnabled(this, false)
                binding.switchOverlay.isChecked = false
                if (isPendingEnable) {
                    isPendingEnable = false
                    binding.switchMonitor.isChecked = true
                    onUserEnableMonitor()
                }
            }
            .setOnCancelListener {
                isPendingEnable = false
                binding.switchMonitor.isChecked = false
            }
            .show()
    }

    private fun openOverlaySettings() {
        startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
        )
    }

    private fun showPermissionDeniedDialog(name: String) {
        AlertDialog.Builder(this)
            .setTitle("$name Permission Required")
            .setMessage("5G Guard requires $name permission to function properly. Please grant it in application configurations.")
            .setPositiveButton("Settings") { _, _ ->
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                )
            }
            .setNegativeButton("Cancel") { _, _ ->
                isPendingEnable = false
                binding.switchMonitor.isChecked = false
            }
            .show()
    }

    // Battery optimization
    // Battery optimization
    private fun askBatteryOptimization() {
        if (Prefs.isBatteryOptAsked(this)) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        Prefs.setBatteryOptAsked(this)
        AlertDialog.Builder(this)
            .setTitle("Background Reliability")
            .setMessage("Please ignore battery optimization for 5G Guard to guarantee uninterrupted drop alerts on your mobile device.")
            .setPositiveButton("Configure App") { _, _ ->
                try {
                    // Try to launch the direct ignore battery optimization request prompt
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                        }
                    )
                } catch (e: Exception) {
                    try {
                        // Fallback: Open general battery optimization settings if direct prompt is blocked/unsupported
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (ex: Exception) {
                        Toast.makeText(this, "Unable to open battery settings", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Skip", null)
            .show()
    }

    // SIM helpers
    private fun loadSimSlots() {
        simSlots = try {
            val sm = getSystemService(TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.READ_PHONE_STATE
            ) == PackageManager.PERMISSION_GRANTED
            
            if (granted) {
                sm.activeSubscriptionInfoList?.map { info ->
                    Pair(
                        info.simSlotIndex,
                        info.displayName?.toString() ?: "SIM ${info.simSlotIndex + 1}"
                    )
                } ?: emptyList()
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}