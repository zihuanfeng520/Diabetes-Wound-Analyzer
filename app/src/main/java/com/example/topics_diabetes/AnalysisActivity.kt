package com.example.topics_diabetes

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.cardview.widget.CardView
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import org.opencv.android.OpenCVLoader
import android.graphics.Color
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AnalysisActivity : BaseActivity() {
    private lateinit var imageView: ImageView
    private lateinit var resultTextView: TextView
    private lateinit var backButton: Button
    private lateinit var saveToGroupButton: Button
    private lateinit var manualMarkButton: Button

    private lateinit var progressContainer: CardView
    private lateinit var progressBar: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var progressPercentage: TextView

    private lateinit var modelSelectorContainer: LinearLayout
    private lateinit var tissueSelectorSpinner: TextView
    private lateinit var displayModeContainer: LinearLayout
    private lateinit var displayModeSpinner: Spinner

    private lateinit var confirmLayout: LinearLayout
    private lateinit var btnConfirmAnalysis: Button
    private lateinit var btnReMark: Button

    private lateinit var viewModel: AnalysisViewModel
    private var currentBitmap: Bitmap? = null
    
    // ★ 記錄原始照片的 URI，低配模式存檔時要用它直接「拷貝大圖」
    private var originalImageUri: Uri? = null

    private enum class DisplayMode { OVERLAY, ORIGINAL, GRAYSCALE, LENGTH }
    private var currentDisplayMode = DisplayMode.OVERLAY
    private var currentBarcode: String? = null
    
    private val selectedModelIds = mutableSetOf<String>("all")

    private var currentStickerDiameter: Float = 12.0f 
    private var colorToleranceLevel: Int = 3
    private var searchAreaSizeIndex: Int = 1
    private var defaultDisplayModeIndex: Int = 0
    private var isLowEndMode: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_analysis)
        
        if (!OpenCVLoader.initDebug()) {
            Toast.makeText(this, getString(R.string.analysis_init_failed), Toast.LENGTH_LONG).show()
        }

        currentBarcode = intent.getStringExtra("EXTRA_BARCODE")
        viewModel = ViewModelProvider(this)[AnalysisViewModel::class.java]

        initializeViews()
        loadSettings()
        setupObservers()
        setupButtonListeners()

        val imageUriString = intent.getStringExtra(CameraActivity.EXTRA_IMAGE_URI)
        if (imageUriString != null) {
            loadImageBitmap(Uri.parse(imageUriString))
        }
    }

    override fun onResume() {
        super.onResume()
        loadSettings()
    }

    private fun loadSettings() {
        // ★ 修復點：將 MODEPRIVATE 改回正確的 MODE_PRIVATE
        val sharedPref = getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
        currentStickerDiameter = sharedPref.getFloat("STICKER_DIAMETER_MM", 12.0f)
        colorToleranceLevel = sharedPref.getInt("COLOR_TOLERANCE", 3)
        searchAreaSizeIndex = sharedPref.getInt("SEARCH_AREA_SIZE", 1)
        defaultDisplayModeIndex = sharedPref.getInt("DEFAULT_DISPLAY_MODE", 0)
        isLowEndMode = sharedPref.getBoolean("LOW_END_MODE", false)
        
        currentDisplayMode = when (defaultDisplayModeIndex) {
            0 -> DisplayMode.OVERLAY
            1 -> DisplayMode.ORIGINAL
            2 -> DisplayMode.GRAYSCALE
            3 -> DisplayMode.LENGTH
            else -> DisplayMode.OVERLAY
        }
    }

    private fun initializeViews() {
        imageView = findViewById(R.id.analysis_image_view)
        resultTextView = findViewById(R.id.result_text_view)
        backButton = findViewById(R.id.back_button)
        saveToGroupButton = findViewById(R.id.save_to_group_button)
        manualMarkButton = findViewById(R.id.manual_mark_button) 

        progressContainer = findViewById(R.id.progress_container)
        progressBar = findViewById(R.id.progress_bar)
        progressText = findViewById(R.id.progress_text)
        progressPercentage = findViewById(R.id.progress_percentage)

        modelSelectorContainer = findViewById(R.id.model_selector_container)
        tissueSelectorSpinner = findViewById(R.id.tissue_selector_spinner_fake)
        displayModeContainer = findViewById(R.id.display_mode_container)
        displayModeSpinner = findViewById(R.id.display_mode_spinner)

        val resParams = resultTextView.layoutParams as? LinearLayout.LayoutParams
        if (resParams != null) {
            resParams.height = 0
            resParams.weight = 1.0f 
            resultTextView.layoutParams = resParams
        }
        resultTextView.setPadding(40, 20, 40, 20)

        saveToGroupButton.visibility = View.GONE
        saveToGroupButton.isEnabled = false

        confirmLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(20, 10, 20, 30)
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }

        btnConfirmAnalysis = Button(this).apply {
            text = getString(R.string.confirm) + " & " + getString(R.string.analyze_button)
            val params = LinearLayout.LayoutParams(0, -2, 1.0f)
            params.setMargins(15, 0, 15, 0)
            layoutParams = params
            setBackgroundResource(R.drawable.button_normal)
            setTextColor(Color.WHITE)
            maxLines = 1
            setOnClickListener { 
                currentBitmap?.let { bmp ->
                    viewModel.startInference(bmp, currentStickerDiameter, isLowEndMode, defaultDisplayModeIndex) 
                }
            }
        }

        btnReMark = Button(this).apply {
            text = getString(R.string.analysis_manual_remark)
            val params = LinearLayout.LayoutParams(0, -2, 1.0f)
            params.setMargins(15, 0, 15, 0)
            layoutParams = params
            setBackgroundResource(R.drawable.button_normal)
            setTextColor(Color.WHITE)
            maxLines = 1
            setOnClickListener { setupManualMarkingMode() }
        }

        confirmLayout.addView(btnReMark)
        confirmLayout.addView(btnConfirmAnalysis)

        val parentView = saveToGroupButton.parent as ViewGroup
        val btnIdx = parentView.indexOfChild(saveToGroupButton)
        parentView.addView(confirmLayout, btnIdx + 1)
    }

    private fun setupButtonListeners() {
        backButton.setOnClickListener { finish() }
        saveToGroupButton.setOnClickListener { showGroupSelectionDialog() }
    }

    private fun setupObservers() {
        viewModel.analysisState.observe(this) { state ->
            when (state) {
                is AnalysisViewModel.AnalysisState.DetectingMarker -> {
                    showProgress()
                    resultTextView.text = getString(R.string.analysis_initializing_short)
                }
                is AnalysisViewModel.AnalysisState.MarkerConfirmReady -> {
                    hideProgress()
                    currentBitmap?.let { bmp ->
                        imageView.setImageBitmap(DrawingUtil.drawCircleMarkers(bmp, viewModel.detectedCircles, getLabel()))
                    }
                    confirmLayout.visibility = View.VISIBLE
                    resultTextView.text = getString(R.string.analysis_marker_detected, currentStickerDiameter)
                }
                is AnalysisViewModel.AnalysisState.RequireManualMark -> {
                    hideProgress()
                    setupManualMarkingMode()
                }
                is AnalysisViewModel.AnalysisState.Loading -> {
                    confirmLayout.visibility = View.GONE
                    showProgress()
                }
                is AnalysisViewModel.AnalysisState.Success -> {
                    hideProgress()
                    setupModelSelector(state.result)
                    setupDisplayModeSpinner()
                    saveToGroupButton.visibility = View.VISIBLE
                    saveToGroupButton.isEnabled = true
                    updateDisplayMode()
                    Toast.makeText(this, getString(R.string.analysis_complete_toast), Toast.LENGTH_LONG).show()
                }
                is AnalysisViewModel.AnalysisState.Error -> {
                    hideProgress()
                    Toast.makeText(this, state.message, Toast.LENGTH_SHORT).show()
                }
            }
        }

        viewModel.displayImageLiveData.observe(this) { bmp ->
            hideProgress()
            val label = getLabel()
            if (currentDisplayMode == DisplayMode.GRAYSCALE && selectedModelIds.contains("all")) {
                imageView.setImageBitmap(bmp)
            } else {
                imageView.setImageBitmap(DrawingUtil.drawCircleMarkers(bmp, viewModel.detectedCircles, label))
            }
        }

        viewModel.progressState.observe(this) { data ->
            progressContainer.visibility = View.VISIBLE
            progressBar.progress = (data.current * 100) / data.total
            progressText.text = data.text
            progressPercentage.text = "${progressBar.progress}%"
        }

        viewModel.reportText.observe(this) { text ->
            resultTextView.text = text
        }

        viewModel.saveState.observe(this) { state ->
            when (state) {
                is AnalysisViewModel.SaveState.Saving -> {
                    showProgress()
                    progressText.text = getString(R.string.analysis_saving_report)
                    saveToGroupButton.isEnabled = false
                }
                is AnalysisViewModel.SaveState.Success -> {
                    hideProgress()
                    showSaveSuccessDialog(state.group)
                }
                is AnalysisViewModel.SaveState.Error -> {
                    hideProgress()
                    saveToGroupButton.isEnabled = true
                    Toast.makeText(this, state.message, Toast.LENGTH_SHORT).show()
                }
                else -> {}
            }
        }
    }

    private fun startMarkerDetection() {
        val cur = currentBitmap ?: return
        val pX = intent.getFloatExtra("EXTRA_CIRCLE_CENTER_X", -1f)
        val cameraMarker = if (pX > 0) {
            AnalysisViewModel.CameraMarkerData(
                pX, intent.getFloatExtra("EXTRA_CIRCLE_CENTER_Y", -1f),
                intent.getFloatExtra("EXTRA_CIRCLE_RADIUS", -1f),
                intent.getIntExtra("EXTRA_CIRCLE_PIXEL_COUNT", -1),
                intent.getIntExtra("EXTRA_PREVIEW_WIDTH", 0),
                intent.getIntExtra("EXTRA_PREVIEW_HEIGHT", 0)
            )
        } else null
        
        viewModel.detectMarkerOnly(cur, cameraMarker, currentStickerDiameter, colorToleranceLevel, searchAreaSizeIndex)
    }

    private fun loadImageBitmap(imageUri: Uri) {
        originalImageUri = imageUri
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val options = BitmapFactory.Options()
                var rawBitmap: Bitmap? = null

                if (isLowEndMode) {
                    options.inJustDecodeBounds = true
                    contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it, null, options) }

                    val maxDim = maxOf(options.outWidth, options.outHeight)
                    var inSampleSize = 1
                    if (maxDim > 1080) {
                        val halfHeight: Int = options.outHeight / 2
                        val halfWidth: Int = options.outWidth / 2
                        while (halfHeight / inSampleSize >= 1080 || halfWidth / inSampleSize >= 1080) {
                            inSampleSize *= 2
                        }
                    }

                    options.inJustDecodeBounds = false
                    options.inSampleSize = inSampleSize
                    contentResolver.openInputStream(imageUri)?.use { rawBitmap = BitmapFactory.decodeStream(it, null, options) }

                    if (rawBitmap != null) {
                        val currentMax = maxOf(rawBitmap!!.width, rawBitmap!!.height)
                        if (currentMax > 1080f) {
                            val ratio = 1080f / currentMax
                            val exactScaled = Bitmap.createScaledBitmap(rawBitmap!!, (rawBitmap!!.width * ratio).toInt(), (rawBitmap!!.height * ratio).toInt(), true)
                            if (exactScaled != rawBitmap) rawBitmap!!.recycle()
                            rawBitmap = exactScaled
                        }
                    }
                } else {
                    contentResolver.openInputStream(imageUri)?.use { rawBitmap = BitmapFactory.decodeStream(it) }
                }

                if (rawBitmap != null) {
                    val rotatedBitmap = ImageUtil.handleImageRotation(this@AnalysisActivity, imageUri, rawBitmap!!)
                    if (rotatedBitmap != rawBitmap && !rawBitmap!!.isRecycled) rawBitmap!!.recycle()

                    withContext(Dispatchers.Main) {
                        currentBitmap = rotatedBitmap
                        imageView.setImageBitmap(currentBitmap)
                        startMarkerDetection()
                    }
                }
            } catch (e: Exception) { e.printStackTrace() }
        }
    }

    private fun showGroupSelectionDialog() {
        lifecycleScope.launch(Dispatchers.Main) {
            val filteredGroups = viewModel.getWoundGroups(currentBarcode)
            val groupNames = filteredGroups.map { "${it.barcode.ifEmpty { it.name }} - ${it.location}" }.toMutableList()
            groupNames.add(getString(R.string.analysis_add_new_wound_location))

            if (isDestroyed || isFinishing) return@launch
            
            AlertDialog.Builder(this@AnalysisActivity)
                .setTitle(if (!currentBarcode.isNullOrEmpty()) getString(R.string.analysis_select_wound_location_id, currentBarcode) else getString(R.string.analysis_select_group))
                .setItems(groupNames.toTypedArray()) { _, which ->
                    if (which == groupNames.size - 1) {
                        showCreateGroupDialog()
                    } else {
                        currentBitmap?.let { bmp ->
                            viewModel.saveAnalysisToGroup(filteredGroups[which], bmp, originalImageUri, isLowEndMode, currentStickerDiameter)
                        }
                    }
                }
                .setNegativeButton(getString(R.string.cancel), null).show()
        }
    }

    private fun showCreateGroupDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_add_wound_group, null)
        val nameEditText = dialogView.findViewById<EditText>(R.id.group_name_edit_text)
        val locationEditText = dialogView.findViewById<EditText>(R.id.wound_location_edit_text)
        if (!currentBarcode.isNullOrEmpty()) { nameEditText.setText(currentBarcode); nameEditText.isEnabled = false }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.analysis_create_group_title)).setView(dialogView)
            .setPositiveButton(getString(R.string.analysis_create_and_save)) { _, _ ->
                val barcodeId = nameEditText.text.toString().trim()
                if (barcodeId.isNotEmpty()) {
                    val newGroup = WoundGroupEntity(barcode = barcodeId, name = barcodeId, location = locationEditText.text.toString().trim())
                    currentBitmap?.let { bmp ->
                        viewModel.saveAnalysisToGroup(newGroup, bmp, originalImageUri, isLowEndMode, currentStickerDiameter)
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel), null).show()
    }

    private fun showSaveSuccessDialog(group: WoundGroupEntity) {
        AlertDialog.Builder(this).setTitle(getString(R.string.analysis_save_success_title)).setMessage(getString(R.string.analysis_saved_to_id_location, group.barcode.ifEmpty { group.name }, group.location))
            .setPositiveButton(getString(R.string.analysis_continue_same_patient)) { _, _ -> startActivity(Intent(this, CameraActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_CLEAR_TOP; putExtra("EXTRA_GROUP_ID", group.id); putExtra("EXTRA_BARCODE", currentBarcode); putExtra("RESET_TO_CAMERA", true) }); finish() }
            .setNeutralButton(getString(R.string.analysis_view_details)) { _, _ -> startActivity(Intent(this, WoundGroupDetailActivity::class.java).apply { putExtra(HistoryAnalysisActivity.EXTRA_GROUP_ID, group.id); putExtra(HistoryAnalysisActivity.EXTRA_GROUP_NAME, group.name) }); finish() }
            .setNegativeButton(getString(R.string.analysis_shoot_next_patient)) { _, _ -> startActivity(Intent(this, Home::class.java).apply { flags = Intent.FLAG_ACTIVITY_CLEAR_TOP; putExtra("AUTO_OPEN_SCAN", true) }); finish() }
            .setCancelable(false).show()
    }

    private fun setupDisplayModeSpinner() {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, resources.getStringArray(R.array.settings_display_modes))
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        displayModeSpinner.adapter = adapter
        displayModeSpinner.setSelection(defaultDisplayModeIndex)
        displayModeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                currentDisplayMode = when (pos) { 
                    0 -> DisplayMode.OVERLAY 
                    1 -> DisplayMode.ORIGINAL 
                    2 -> DisplayMode.GRAYSCALE 
                    3 -> DisplayMode.LENGTH 
                    else -> DisplayMode.OVERLAY 
                }
                updateDisplayMode()
            }
            override fun onNothingSelected(p0: AdapterView<*>?) {}
        }
        displayModeContainer.visibility = View.VISIBLE
    }

    private fun setupModelSelector(result: MultiModelHelper.MultiModelResult) {
        val modelIds = mutableListOf("all")
        // 使用 CharSequence 列表，這樣才能帶有顏色資訊
        val modelNames = mutableListOf<CharSequence>(getString(R.string.analysis_all_tissues))
        
        result.individualResults.forEach { (id, res) ->
            modelIds.add(id)
            val locName = ReportGenerator.getLocalizedModelName(this, res.modelName)
            
            // 建立帶顏色的圓點 + 名稱： "● 組織名稱"
            val spannable = SpannableStringBuilder("● ").apply {
                setSpan(ForegroundColorSpan(res.color), 0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(locName)
            }
            modelNames.add(spannable)
        }

        tissueSelectorSpinner.setOnClickListener {
            val checkedItems = BooleanArray(modelIds.size) { i -> selectedModelIds.contains(modelIds[i]) }
            
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.analysis_display_tissue))
                .setMultiChoiceItems(modelNames.toTypedArray(), checkedItems) { _, which, isChecked ->
                    val id = modelIds[which]
                    if (isChecked) {
                        if (id == "all") {
                            selectedModelIds.clear()
                            selectedModelIds.add("all")
                            updateDisplayMode()
                            updateTissueSelectorText(modelNames[0].toString())
                        } else {
                            selectedModelIds.remove("all")
                            selectedModelIds.add(id)
                        }
                    } else {
                        selectedModelIds.remove(id)
                        if (selectedModelIds.isEmpty()) {
                            selectedModelIds.add("all")
                        }
                    }
                }
                .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                    updateDisplayMode()
                    val displayText = if (selectedModelIds.contains("all")) {
                        modelNames[0].toString()
                    } else {
                        val selectedNames = modelIds.mapIndexedNotNull { index, id ->
                            // 這裡顯示在按鈕上時，移除圓點標記只留文字，視覺上較乾淨
                            if (selectedModelIds.contains(id)) {
                                val name = modelNames[index].toString()
                                if (name.startsWith("● ")) name.substring(2) else name
                            } else null
                        }
                        if (selectedNames.size > 2) "${selectedNames.size} ${getString(R.string.analysis_display_tissue)}"
                        else selectedNames.joinToString(", ")
                    }
                    updateTissueSelectorText(displayText)
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }
        
        modelSelectorContainer.visibility = View.VISIBLE
    }

    private fun updateTissueSelectorText(text: String) {
        tissueSelectorSpinner.text = text
    }

    private fun getLabel() = if (viewModel.calibrationFactor > 0) getString(R.string.analysis_ref_marker_calibrated, currentStickerDiameter) else getString(R.string.analysis_ref_marker)

    private fun updateDisplayMode() {
        val cur = currentBitmap ?: return
        if (isLowEndMode) {
            showProgress()
            progressText.text = getString(R.string.analysis_preparing)
        }
        
        val modeIndex = when (currentDisplayMode) {
            DisplayMode.OVERLAY -> 0
            DisplayMode.ORIGINAL -> 1
            DisplayMode.GRAYSCALE -> 2
            DisplayMode.LENGTH -> 3
        }
        viewModel.requestDisplayImage(cur, modeIndex, selectedModelIds, isLowEndMode)
    }

    private fun setupManualMarkingMode() {
        confirmLayout.visibility = View.GONE
        saveToGroupButton.visibility = View.GONE
        resultTextView.setText(getString(R.string.manual_mark_instruction))
        
        imageView.isClickable = true
        imageView.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_DOWN) {
                val values = FloatArray(9); imageView.imageMatrix.getValues(values)
                val imageX = (event.x - values[Matrix.MTRANS_X]) / values[Matrix.MSCALE_X]
                val imageY = (event.y - values[Matrix.MTRANS_Y]) / values[Matrix.MSCALE_Y]
                
                val cur = currentBitmap
                if (cur != null && imageX in 0f..cur.width.toFloat() && imageY in 0f..cur.height.toFloat()) {
                    imageView.isClickable = false; imageView.setOnTouchListener(null)
                    showProgress(); progressText.text = getString(R.string.analysis_preparing)
                    
                    viewModel.handleManualMark(cur, imageX, imageY, colorToleranceLevel, searchAreaSizeIndex, currentStickerDiameter)
                }
                true
            } else false
        }
    }

    private fun showProgress() { runOnUiThread { progressContainer.visibility = View.VISIBLE; progressBar.progress = 0 } }
    private fun hideProgress() { runOnUiThread { progressContainer.visibility = View.GONE } }

    override fun onDestroy() { 
        super.onDestroy()
        currentBitmap?.recycle()
        currentBitmap = null
    }
}