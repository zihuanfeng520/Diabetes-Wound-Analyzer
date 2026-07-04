package com.example.topics_diabetes

import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SettingsActivity : BaseActivity() {

    private lateinit var stickerSizeInput: EditText
    private lateinit var colorToleranceSlider: SeekBar
    private lateinit var searchAreaSpinner: Spinner
    private lateinit var displayModeSpinner: Spinner
    private lateinit var reportLanguageSpinner: Spinner
    private lateinit var autoSaveSwitch: Switch
    private lateinit var lowEndModeSwitch: Switch
    private lateinit var saveButton: Button
    private lateinit var backButton: Button
    private lateinit var exportButton: Button 
    private lateinit var exportCsvButton: Button 
    private lateinit var versionText: TextView
    private lateinit var currentLanguageText: TextView
    private lateinit var changeLanguageButton: Button
    private lateinit var checkUpdateButton: Button

    private lateinit var displayModeOptions: Array<String>

    private var initialStickerSize = 12.0f
    private var initialTolerance = 3
    private var initialSearchArea = 1
    private var initialDisplayMode = 0
    private var initialAutoSave = false
    private var initialLowEndMode = false
    private var initialReportLang = 0

    private val GITHUB_OWNER = "zihuanfeng520"
    private val GITHUB_REPO = "iHealing-Future"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        initializeViews()
        setupButtonListeners()
        setupOnBackPressed() 
    }

    override fun onResume() {
        super.onResume()
        loadSettings()
        // ★ 核心重構：把查核任務交給 UpdateManager，拿到結果只負責秀彈窗
        UpdateManager.checkAndGetReadyApk(this) { apkUri ->
            showInstallPromptDialog(apkUri)
        }
    }

    private fun showInstallPromptDialog(apkUri: android.net.Uri) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.update_found_title))
            .setMessage(getString(R.string.update_ready_message))
            .setPositiveButton(getString(R.string.update_install_now)) { _, _ ->
                try {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(apkUri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) 
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    Toast.makeText(this, getString(R.string.update_auto_install_failed), Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(getString(R.string.update_install_later), null) 
            .show()
    }

    private fun initializeViews() {
        stickerSizeInput = findViewById(R.id.sticker_size_input)
        colorToleranceSlider = findViewById(R.id.color_tolerance_slider)
        searchAreaSpinner = findViewById(R.id.search_area_spinner)
        displayModeSpinner = findViewById(R.id.display_mode_spinner)
        reportLanguageSpinner = findViewById(R.id.report_language_spinner)
        autoSaveSwitch = findViewById(R.id.auto_save_switch)
        lowEndModeSwitch = findViewById(R.id.low_end_mode_switch)
        saveButton = findViewById(R.id.save_settings_button)
        backButton = findViewById(R.id.back_button)
        exportButton = findViewById(R.id.export_data_button)
        exportCsvButton = findViewById(R.id.export_csv_button) 
        versionText = findViewById(R.id.version_text)
        currentLanguageText = findViewById(R.id.current_language_text)
        changeLanguageButton = findViewById(R.id.change_language_button)
        checkUpdateButton = findViewById(R.id.check_update_button)

        displayModeOptions = resources.getStringArray(R.array.settings_display_modes)
        displayModeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, displayModeOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        searchAreaSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, resources.getStringArray(R.array.settings_search_area_options)).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        val langOptions = arrayOf(getString(R.string.lang_sys_default), getString(R.string.lang_zh), getString(R.string.lang_en))
        reportLanguageSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, langOptions).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        try {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            val vName = pInfo.versionName ?: "1.0.0"
            versionText.text = getString(R.string.version, vName)
        } catch (e: Exception) { 
            versionText.text = getString(R.string.version_default) 
        }
    }

    private fun setupButtonListeners() {
        backButton.setOnClickListener { checkUnsavedChangesAndExit() }
        
        saveButton.setOnClickListener { saveSettings() }
        exportButton.setOnClickListener { confirmAndExportData() }
        exportCsvButton.setOnClickListener { confirmAndExportCsv() }
        changeLanguageButton.setOnClickListener { showLanguageDialog() }
        checkUpdateButton.setOnClickListener { checkAppUpdate() }

        val currentLang = LanguageHelper.getSavedLanguage(this)
        currentLanguageText.text = if (currentLang == LanguageHelper.LANGUAGE_ENGLISH) "English" else "中文"
    }

    private fun loadSettings() {
        val sharedPref = getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
        initialStickerSize = sharedPref.getFloat("STICKER_DIAMETER_MM", 12.0f)
        initialTolerance = sharedPref.getInt("COLOR_TOLERANCE", 3)
        initialSearchArea = sharedPref.getInt("SEARCH_AREA_SIZE", 1)
        initialDisplayMode = sharedPref.getInt("DEFAULT_DISPLAY_MODE", 0)
        initialAutoSave = sharedPref.getBoolean("AUTO_SAVE_TO_GALLERY", false)
        initialLowEndMode = sharedPref.getBoolean("LOW_END_MODE", false)
        initialReportLang = sharedPref.getInt("REPORT_LANGUAGE", 0)

        stickerSizeInput.setText(initialStickerSize.toString())
        colorToleranceSlider.progress = initialTolerance - 1
        searchAreaSpinner.setSelection(initialSearchArea)
        displayModeSpinner.setSelection(if (initialDisplayMode in displayModeOptions.indices) initialDisplayMode else 0)
        autoSaveSwitch.isChecked = initialAutoSave
        lowEndModeSwitch.isChecked = initialLowEndMode
        reportLanguageSpinner.setSelection(initialReportLang)
    }

    private fun isChanged(): Boolean {
        val currentSize = stickerSizeInput.text.toString().toFloatOrNull() ?: initialStickerSize
        return currentSize != initialStickerSize ||
                (colorToleranceSlider.progress + 1) != initialTolerance ||
                searchAreaSpinner.selectedItemPosition != initialSearchArea ||
                displayModeSpinner.selectedItemPosition != initialDisplayMode ||
                autoSaveSwitch.isChecked != initialAutoSave ||
                lowEndModeSwitch.isChecked != initialLowEndMode ||
                reportLanguageSpinner.selectedItemPosition != initialReportLang
    }

    private fun checkUnsavedChangesAndExit() {
        if (isChanged()) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.confirm))
                .setMessage(getString(R.string.settings_unsaved_changes))
                .setPositiveButton(getString(R.string.settings_save_and_exit)) { _, _ -> saveSettings() }
                .setNegativeButton(getString(R.string.settings_exit_directly)) { _, _ -> finish() }
                .setNeutralButton(getString(R.string.cancel), null)
                .show()
        } else {
            finish()
        }
    }

    private fun setupOnBackPressed() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                checkUnsavedChangesAndExit()
            }
        })
    }

    private fun saveSettings() {
        val sizeStr = stickerSizeInput.text.toString()
        if (sizeStr.isEmpty()) { Toast.makeText(this, getString(R.string.settings_enter_size), Toast.LENGTH_SHORT).show(); return }
        try {
            val sizeMm = sizeStr.toFloat()
            if (sizeMm <= 0 || sizeMm > 100) { Toast.makeText(this, getString(R.string.settings_invalid_size), Toast.LENGTH_SHORT).show(); return }
            getSharedPreferences("AppPrefs", Context.MODE_PRIVATE).edit().apply {
                putFloat("STICKER_DIAMETER_MM", sizeMm)
                putInt("COLOR_TOLERANCE", colorToleranceSlider.progress + 1)
                putInt("SEARCH_AREA_SIZE", searchAreaSpinner.selectedItemPosition)
                putInt("DEFAULT_DISPLAY_MODE", displayModeSpinner.selectedItemPosition)
                putBoolean("AUTO_SAVE_TO_GALLERY", autoSaveSwitch.isChecked)
                putBoolean("LOW_END_MODE", lowEndModeSwitch.isChecked)
                putInt("REPORT_LANGUAGE", reportLanguageSpinner.selectedItemPosition)
                apply()
            }
            Toast.makeText(this, getString(R.string.settings_saved), Toast.LENGTH_SHORT).show()
            finish() 
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_invalid_size), Toast.LENGTH_SHORT).show()
        }
    }

    private fun checkAppUpdate() {
        Toast.makeText(this, getString(R.string.update_checking), Toast.LENGTH_SHORT).show()
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val pInfo = packageManager.getPackageInfo(packageName, 0)
                val currentVersion = pInfo.versionName ?: "1.0.0"
                val updateInfo = UpdateManager.checkForUpdate(GITHUB_OWNER, GITHUB_REPO, currentVersion)
                withContext(Dispatchers.Main) {
                    if (updateInfo != null) {
                        showUpdatePromptDialog(updateInfo.latestVersion, "v$currentVersion", updateInfo.downloadUrl, updateInfo.releaseNotes, updateInfo.apkSizeMb)
                    } else {
                        Toast.makeText(this@SettingsActivity, getString(R.string.update_already_latest, "v$currentVersion"), Toast.LENGTH_SHORT).show()
                        UpdateManager.clearOldApks(this@SettingsActivity)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { Toast.makeText(this@SettingsActivity, getString(R.string.update_check_failed, e.message), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun showUpdatePromptDialog(latestVersion: String, currentVersion: String, downloadUrl: String, releaseNotes: String, apkSizeMb: Double) {
        val sizeStr = if (apkSizeMb > 0) String.format(Locale.US, "%.2f MB", apkSizeMb) else getString(R.string.update_unknown_size)
        val messageText = getString(R.string.update_found_msg, latestVersion, currentVersion, sizeStr, releaseNotes)
        val scrollView = ScrollView(this).apply { addView(TextView(this@SettingsActivity).apply { text = messageText; setPadding(60, 40, 60, 40); textSize = 15f }) }
        
        AlertDialog.Builder(this).setTitle(getString(R.string.update_found_title)).setView(scrollView)
            .setPositiveButton(getString(R.string.confirm)) { _, _ -> startApkDownload(downloadUrl, latestVersion) }
            .setNegativeButton(getString(R.string.cancel), null).show()
    }

    private fun startApkDownload(downloadUrl: String, latestVersion: String) {
        val padding = 50
        val linearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        val statusTextView = TextView(this).apply {
            text = getString(R.string.update_downloading)
            setPadding(0, 0, 0, 20)
        }
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
        }
        linearLayout.addView(statusTextView)
        linearLayout.addView(progressBar)

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.update_notification_title, getString(R.string.app_name)))
            .setView(linearLayout)
            .setCancelable(false) 
            .setPositiveButton(getString(R.string.update_hide_to_bg)) { d, _ -> 
                Toast.makeText(this@SettingsActivity, getString(R.string.update_download_started), Toast.LENGTH_LONG).show()
                d.dismiss() 
            }
            .show()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                UpdateManager.downloadAndInstallApk(this@SettingsActivity, downloadUrl, latestVersion) { progress, downloadedMb, totalMb ->
                    lifecycleScope.launch(Dispatchers.Main) {
                        if (dialog.isShowing) {
                            progressBar.progress = progress
                            val dlStr = String.format(Locale.US, "%.1f", downloadedMb)
                            val totStr = String.format(Locale.US, "%.1f", totalMb)
                            statusTextView.text = "${getString(R.string.update_downloading)} $progress%\n($dlStr MB / $totStr MB)"
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (dialog.isShowing) dialog.dismiss()
                }
            }
        }
    }

    private fun showLanguageDialog() {
        val languages = arrayOf(getString(R.string.language_chinese), getString(R.string.language_english))
        val currentLang = LanguageHelper.getSavedLanguage(this)
        val checkedItem = if (currentLang == LanguageHelper.LANGUAGE_ENGLISH) 1 else 0
        AlertDialog.Builder(this).setTitle(getString(R.string.select_language)).setSingleChoiceItems(languages, checkedItem) { dialog, which ->
            val selectedLang = if (which == 1) LanguageHelper.LANGUAGE_ENGLISH else LanguageHelper.LANGUAGE_CHINESE
            if (selectedLang != currentLang) {
                LanguageHelper.saveLanguage(this, selectedLang)
                startActivity(Intent(this, Home::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK }); finish()
            }
            dialog.dismiss()
        }.setNegativeButton(getString(R.string.cancel), null).show()
    }

    private fun getLocalizedAndLegacyNames(key: String): List<String> {
        return when (key) {
            "granulation" -> listOf(getString(R.string.tissue_granulation), "肉芽組織")
            "slough" -> listOf(getString(R.string.tissue_slough), "腐肉組織")
            "necrosis" -> listOf(getString(R.string.tissue_necrosis), "壞死組織")
            "epithelialization" -> listOf(getString(R.string.tissue_epithelial), "上皮化組織")
            "tendon" -> listOf(getString(R.string.tissue_tendon), "肌腱組織")
            "adhesive" -> listOf(getString(R.string.tissue_adhesive), "黏合組織")
            "wound_area" -> listOf(getString(R.string.tissue_wound_area), "傷口範圍")
            else -> listOf(key)
        }
    }

    private val EXPORT_TISSUES_KEYS = arrayOf("granulation", "slough", "necrosis", "epithelialization", "tendon", "adhesive")

    private fun confirmAndExportCsv() {
        AlertDialog.Builder(this).setTitle(getString(R.string.settings_export_csv_title)).setMessage(getString(R.string.settings_export_csv_message))
            .setPositiveButton(getString(R.string.confirm)) { _, _ -> 
                val loadingDialog = showLoadingDialog(getString(R.string.export_csv_loading)) 
                lifecycleScope.launch { 
                    try {
                        ExportManager.exportToCsv(this@SettingsActivity) 
                    } finally {
                        loadingDialog.dismiss() 
                    }
                }
            }.setNegativeButton(getString(R.string.cancel), null).show()
    }

    private fun confirmAndExportData() {
        AlertDialog.Builder(this).setTitle(getString(R.string.settings_export_zip_title)).setMessage(getString(R.string.settings_export_zip_message))
            .setPositiveButton(getString(R.string.confirm)) { _, _ -> 
                val loadingDialog = showLoadingDialog(getString(R.string.export_zip_loading)) 
                lifecycleScope.launch { 
                    try {
                        ExportManager.exportToZip(this@SettingsActivity) 
                    } finally {
                        loadingDialog.dismiss() 
                    }
                }
            }.setNegativeButton(getString(R.string.cancel), null).show()
    }

    private fun showLoadingDialog(message: String): AlertDialog {
        val linearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(50, 50, 50, 50)
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val progressBar = ProgressBar(this).apply {
            isIndeterminate = true
        }
        val textView = TextView(this).apply {
            text = message
            textSize = 16f
            setPadding(50, 0, 0, 0)
            setTextColor(android.graphics.Color.BLACK)
        }
        linearLayout.addView(progressBar)
        linearLayout.addView(textView)

        return AlertDialog.Builder(this)
            .setCancelable(false) 
            .setView(linearLayout)
            .show()
    }
}