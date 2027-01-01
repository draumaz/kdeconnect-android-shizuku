/*
 * SPDX-FileCopyrightText: 2023 Albert Vaca Cintora <albertvaka@gmail.com>
 *
 * SPDX-License-Identifier: GPL-2.0-only OR GPL-3.0-only OR LicenseRef-KDE-Accepted-GPL
 */
package org.kde.kdeconnect.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.provider.Settings
import android.text.InputFilter
import android.text.InputFilter.LengthFilter
import android.text.Spanned
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreference
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kde.kdeconnect.BackgroundService
import org.kde.kdeconnect.extensions.setupBottomPadding
import org.kde.kdeconnect.helpers.CreateFileParams
import org.kde.kdeconnect.helpers.CreateFileResultContract
import org.kde.kdeconnect.helpers.DeviceHelper
import org.kde.kdeconnect.helpers.DeviceHelper.getDeviceName
import org.kde.kdeconnect.helpers.NotificationHelper
import org.kde.kdeconnect.plugins.clipboard.ClipboardListener
import org.kde.kdeconnect.plugins.clipboard.ClipboardListener.ShizukuPermissionResult
import org.kde.kdeconnect.plugins.clipboard.IClipboardMonitorService
import org.kde.kdeconnect.ui.ThemeUtil.applyTheme
import org.kde.kdeconnect_tp.BuildConfig
import org.kde.kdeconnect_tp.R

class SettingsFragment : PreferenceFragmentCompat() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        if (activity != null) {
            (activity as? MainActivity)?.supportActionBar?.setTitle(R.string.settings)
            (activity as? MainActivity)?.supportActionBar?.subtitle = null
        }
        return super.onCreateView(inflater, container, savedInstanceState)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val context = preferenceManager.context
        val screen = preferenceManager.createPreferenceScreen(context)

        listOfNotNull(
            deviceNamePref(context),
            themePref(context),
            persistentNotificationPref(context),
            shizukuPermissionPref(context),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) clipboardToastPref(context) else null,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) clipboardPrivacyPref(context) else null,
            trustedNetworkPref(context),
            devicesByIpPref(context),
            bluetoothSupportPref(context),
            exportLogsPref(context),
            moreSettingsPref(context),
        ).forEach(screen::addPreference)

        preferenceScreen = screen
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        listView.setupBottomPadding()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val users = requireContext().getSystemService(UserManager::class.java)
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    // The shell command targets the foreground user. Keep profiles in Android's own UI.
                    if (users.isUserForeground && !users.isManagedProfile) {
                        ClipboardListener.instance(requireContext()).shizukuService.collectLatest {
                            updateClipboardToasts(it)
                        }
                    } else {
                        updateClipboardToasts(null)
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        bluetoothPermissionsDialog?.dismiss()
        bluetoothPermissionsDialog = null
        clipboardToastDialog?.dismiss()
        clipboardToastDialog = null
        super.onDestroyView()
    }

    private fun deviceNamePref(context: Context) = EditTextPreference(context).apply {
        key = DeviceHelper.KEY_DEVICE_NAME_PREFERENCE
        isSelectable = true
        setOnBindEditTextListener { editText: EditText ->
            editText.setSingleLine()
            editText.filters = arrayOf(
                InputFilter { source: CharSequence, start: Int, end: Int, _: Spanned?, _: Int, _: Int ->
                    DeviceHelper.filterDeviceNameInput(source, start, end)
                },
                LengthFilter(DeviceHelper.MAX_DEVICE_NAME_LENGTH),
            )
        }
        val deviceName = getDeviceName(context)
        setTitle(R.string.settings_rename)
        summary = deviceName
        setDialogTitle(R.string.device_rename_title)
        text = deviceName
        setPositiveButtonText(R.string.device_rename_confirm)
        setNegativeButtonText(R.string.cancel)
        onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _: Preference?, new: Any? ->
            val name = new as String?
            if (name.isNullOrBlank()) {
                if (view != null) {
                    val snackbar = Snackbar.make(requireView(), R.string.invalid_device_name, Snackbar.LENGTH_LONG)
                    val currentTheme = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    if (currentTheme != Configuration.UI_MODE_NIGHT_YES) {
                        // white color is set to the background of snackbar if dark mode is off
                        snackbar.view.setBackgroundColor(Color.WHITE)
                    }
                    snackbar.show()
                }
                false
            }
            else {
                summary = new
                true
            }
        }
    }

    private fun themePref(context: Context) = ListPreference(context).apply {
        key = KEY_APP_THEME
        setTitle(R.string.theme_dialog_title)
        setDialogTitle(R.string.theme_dialog_title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setEntries(R.array.theme_list_v28) else setEntries(R.array.theme_list)
        setEntryValues(R.array.theme_list_values)
        setDefaultValue(ThemeUtil.DEFAULT_MODE)
        summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
        onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _: Preference?, new: Any? ->
            if (new is String) {
                val wasBlack = ThemeUtil.isBlack
                applyTheme(new)
                // Night mode alone doesn't change between Dark and Black, so redraw with the new colors
                if (wasBlack != ThemeUtil.isBlack) activity?.recreate()
            }
            true
        }
    }

    private fun shizukuPermissionPref(context: Context) = Preference(context).apply {
        isPersistent = false
        setTitle(R.string.shizuku_permission)
        setSummary(R.string.shizuku_permission_summary)
        setOnPreferenceClickListener {
            val result = ClipboardListener.instance(context).requestShizukuPermissionFromSettings()
            val message = when (result) {
                ShizukuPermissionResult.Requested -> return@setOnPreferenceClickListener true
                ShizukuPermissionResult.AlreadyGranted -> R.string.shizuku_permission_granted
                ShizukuPermissionResult.Unavailable -> R.string.shizuku_unavailable
                ShizukuPermissionResult.Blocked -> R.string.shizuku_permission_blocked
            }
            Snackbar.make(requireView(), message, Snackbar.LENGTH_LONG).show()
            true
        }
    }

    private lateinit var hideClipboardToasts: SwitchPreference
    private lateinit var clipboardPrivacy: Preference
    private var clipboardToastDialog: AlertDialog? = null

    private fun clipboardToastPref(context: Context) = SwitchPreference(context).apply {
        hideClipboardToasts = this
        isPersistent = false
        isVisible = false
        setTitle(R.string.hide_clipboard_toasts)
        setSummary(R.string.hide_clipboard_toasts_summary)
        setOnPreferenceChangeListener { _, hide ->
            if (hide == true) {
                clipboardToastDialog = MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.hide_clipboard_toasts_confirm_title)
                    .setMessage(R.string.hide_clipboard_toasts_confirm_message)
                    .setPositiveButton(R.string.hide_clipboard_toasts_confirm) { _, _ -> setClipboardToasts(enabled = false) }
                    .setNegativeButton(R.string.cancel, null)
                    .setOnDismissListener { clipboardToastDialog = null }
                    .show()
            } else {
                setClipboardToasts(enabled = true)
            }
            // Reflect Android's verified state, including changes made outside this app.
            false
        }
    }

    private fun clipboardPrivacyPref(context: Context) = Preference(context).apply {
        clipboardPrivacy = this
        isPersistent = false
        setTitle(R.string.hide_clipboard_toasts)
        setSummary(R.string.clipboard_toasts_open_privacy)
        setOnPreferenceClickListener {
            // The direct Privacy controls screen isn't available on all Android builds.
            for (action in listOf("android.settings.PRIVACY_CONTROLS", Settings.ACTION_PRIVACY_SETTINGS, Settings.ACTION_SETTINGS)) {
                try {
                    startActivity(Intent(action))
                    return@setOnPreferenceClickListener true
                } catch (_: ActivityNotFoundException) {
                    // Try the broader settings screen.
                } catch (_: SecurityException) {
                    // Some manufacturers restrict direct access to a settings page.
                }
            }
            Snackbar.make(requireView(), R.string.clipboard_toasts_failed, Snackbar.LENGTH_LONG).show()
            true
        }
    }

    private fun setClipboardToasts(enabled: Boolean) {
        val service = ClipboardListener.instance(requireContext()).shizukuService.value
        viewLifecycleOwner.lifecycleScope.launch { updateClipboardToasts(service, enabled) }
    }

    private suspend fun updateClipboardToasts(service: IClipboardMonitorService?, enabled: Boolean? = null) {
        hideClipboardToasts.isEnabled = false
        val actual = withContext(Dispatchers.IO) {
            try {
                when {
                    service == null -> null
                    enabled == null -> service.areClipboardAccessNotificationsEnabled()
                    else -> {
                        // The service reads back the setting and throws if it didn't take effect.
                        service.setClipboardAccessNotificationsEnabled(enabled)
                        enabled
                    }
                }
            } catch (e: Exception) {
                Log.w("SettingsFragment", "Cannot access Android clipboard settings", e)
                null
            }
        }
        if (actual != null) hideClipboardToasts.isChecked = !actual else clipboardToastDialog?.dismiss()
        hideClipboardToasts.isEnabled = actual != null
        hideClipboardToasts.isVisible = actual != null
        clipboardPrivacy.isVisible = actual == null
        if (enabled != null && actual != enabled) {
            Snackbar.make(requireView(), R.string.clipboard_toasts_failed, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun persistentNotificationPref(context: Context): Preference =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Preference(context).apply {
            setTitle(R.string.setting_persistent_notification_oreo)
            setSummary(R.string.setting_persistent_notification_description)
            onPreferenceClickListener = Preference.OnPreferenceClickListener {
                val intent = Intent().apply {
                    action = "android.settings.APP_NOTIFICATION_SETTINGS"
                    putExtra("android.provider.extra.APP_PACKAGE", context.packageName)
                }
                context.startActivity(intent)
                true
            }
        }
        // Persistent notification toggle for Android Versions below Oreo
        else SwitchPreference(context).apply {
            isPersistent = false
            isChecked = NotificationHelper.isPersistentNotificationEnabled(context)
            setTitle(R.string.setting_persistent_notification)
            onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _: Preference?, new: Any ->
                val isChecked = new as Boolean
                NotificationHelper.setPersistentNotificationEnabled(context, isChecked)
                BackgroundService.instance?.changePersistentNotificationVisibility(isChecked)
                NotificationHelper.setPersistentNotificationEnabled(context, isChecked)
                true
            }
        }

    val activityLauncherWithDevicesByIpRefresh = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updateDevicesByIpSummary()
    }

    private fun trustedNetworkPref(context: Context) = Preference(context).apply {
        isPersistent = false
        setTitle(R.string.trusted_networks)
        setSummary(R.string.trusted_networks_desc)
        onPreferenceClickListener = Preference.OnPreferenceClickListener {
            activityLauncherWithNetworkRefresh.launch(Intent(context, TrustedNetworksActivity::class.java))
            true
        }
    }

    private lateinit var devicesByIpPref : Preference

    val activityLauncherWithNetworkRefresh = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        context?.let { BackgroundService.ForceRefreshConnections(it) }
    }

    /** Opens activity to configure device by IP when clicked */
    private fun devicesByIpPref(context: Context) = Preference(context).apply {
        devicesByIpPref = this
        isPersistent = false
        setTitle(R.string.custom_device_list)
        updateDevicesByIpSummary()
        onPreferenceClickListener = Preference.OnPreferenceClickListener {
            activityLauncherWithDevicesByIpRefresh.launch(Intent(context, CustomDevicesActivity::class.java))
            true
        }
    }

    private fun updateDevicesByIpSummary() {
        devicesByIpPref.setSummary(getString(
            R.string.custom_devices_settings_summary,
            CustomDevicesActivity.getCustomDeviceList(requireContext()).size
        ))
    }

    private var bluetoothPermissionsDialog: AlertDialog? = null

    private val bluetoothPermissionsLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            results[Manifest.permission.BLUETOOTH_CONNECT] == true &&
            results[Manifest.permission.BLUETOOTH_SCAN] == true) {
            findPreference<SwitchPreference>(KEY_BLUETOOTH_ENABLED)?.isChecked = true // Save the preference before BluetoothLinkProvider reads it
            BackgroundService.ForceRefreshConnections(requireContext()) // Restarts the BluetoothLinkProvider
        }
    }

    private fun bluetoothSupportPref(context: Context) = SwitchPreference(context).apply {
        setDefaultValue(false)
        key = KEY_BLUETOOTH_ENABLED
        setTitle(R.string.enable_bluetooth)
        onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _: Preference?, newValue: Any ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && newValue as Boolean) {
                val permissions = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                val permissionsGranted = permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
                if (!permissionsGranted) {
                    bluetoothPermissionsDialog = MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.location_permission_needed_title)
                        .setMessage(R.string.bluetooth_permission_needed_desc)
                        .setPositiveButton(R.string.ok) { _, _ -> bluetoothPermissionsLauncher.launch(permissions) }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                    return@OnPreferenceChangeListener false
                }
            }
            isChecked = newValue as Boolean // Save the preference before BluetoothLinkProvider reads it
            BackgroundService.ForceRefreshConnections(context) // Restarts the BluetoothLinkProvider
            true
        }
    }

    private fun exportLogsPref(context: Context) = Preference(context).apply {
        isPersistent = false
        setTitle(R.string.settings_export_logs)
        setSummary(R.string.settings_export_logs_text)
        onPreferenceClickListener = Preference.OnPreferenceClickListener {
            try {
                exportLogs.launch(CreateFileParams("text/plain", "kdeconnect-log.txt"))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, R.string.no_file_browser, Toast.LENGTH_SHORT).show()
            }
            true
        }
    }

    private val exportLogs: ActivityResultLauncher<CreateFileParams> = registerForActivityResult(
        CreateFileResultContract()
    ) { uri: Uri? ->
            val output = uri?.let { context?.contentResolver?.openOutputStream(it) }
                ?: return@registerForActivityResult

            CoroutineScope(Dispatchers.IO).launch {
                val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d"))
                process.inputStream.reader(Charsets.UTF_8).use { reader ->
                    output.writer(Charsets.UTF_8).use { writer ->
                        writer.write("KDE Connect ${BuildConfig.VERSION_NAME}\n")
                        writer.write("Android ${Build.VERSION.RELEASE} (${Build.MANUFACTURER} ${Build.MODEL})\n")
                        reader.copyTo(writer)
                    }
                }
            }
        }

    private fun moreSettingsPref(context: Context) = Preference(context).apply {
        isPersistent = false
        isSelectable = false
        setTitle(R.string.settings_more_settings_title)
        setSummary(R.string.settings_more_settings_text)
    }

    companion object {
        const val KEY_BLUETOOTH_ENABLED: String = "bluetooth_enabled"
        const val KEY_APP_THEME: String = "theme_pref"
    }
}
