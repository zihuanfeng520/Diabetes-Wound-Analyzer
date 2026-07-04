package com.example.topics_diabetes

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.charts.PieChart 
import com.github.mikephil.charting.components.Legend
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.formatter.PercentFormatter
import com.github.mikephil.charting.formatter.ValueFormatter
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

class WoundGroupDetailActivity : BaseActivity() {

    private lateinit var groupNameTextView: TextView
    private lateinit var locationTextView: TextView
    private lateinit var barcodeTextView: TextView
    private lateinit var creationDateTextView: TextView
    private lateinit var backButton: Button
    private lateinit var deleteButton: Button
    private lateinit var exportButton: Button
    private lateinit var chartButton: Button
    private lateinit var compareButton: Button
    private lateinit var pieChartButton: Button 
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: TextView

    private lateinit var analysisAdapter: AnalysisRecordAdapter
    private val analysisRecords = mutableListOf<AnalysisRecordUI>()

    private var currentGroupId: String? = null
    private var currentBarcode: String = ""

    private lateinit var viewModel: DetailViewModel

    companion object {
        private const val REQUEST_CODE_WRITE_STORAGE = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wound_group_detail)

        currentGroupId = intent.getStringExtra(HistoryAnalysisActivity.EXTRA_GROUP_ID)
        if (currentGroupId == null) {
            Toast.makeText(this, getString(R.string.wound_detail_invalid_id), Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        viewModel = ViewModelProvider(this)[DetailViewModel::class.java]

        initializeViews()
        setupRecyclerView()
        setupObservers()

        viewModel.loadWoundGroupData(currentGroupId!!)
    }

    private fun setupObservers() {
        viewModel.woundGroup.observe(this) { group ->
            if (group != null) {
                currentBarcode = group.barcode
                val displayId = currentBarcode.ifEmpty { group.name.ifEmpty { getString(R.string.detail_record_unknown_id) } }
                groupNameTextView.text = getString(R.string.detail_record_barcode, displayId)
                
                val loc = group.location.takeIf { it.isNotEmpty() } ?: getString(R.string.detail_record_unknown_loc)
                locationTextView.text = getString(R.string.detail_record_location, loc)
                barcodeTextView.visibility = View.GONE

                val dateFormat = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
                creationDateTextView.text = getString(R.string.wound_detail_creation_date, dateFormat.format(Date(group.createdAt)))
            }
        }

        viewModel.records.observe(this) { records ->
            analysisRecords.clear()
            analysisRecords.addAll(records)
            analysisAdapter.notifyDataSetChanged()
            
            if (analysisRecords.isEmpty()) {
                emptyView.visibility = View.VISIBLE
                recyclerView.visibility = View.GONE
            } else {
                emptyView.visibility = View.GONE
                recyclerView.visibility = View.VISIBLE
            }
        }

        viewModel.eventMessage.observe(this) { msg ->
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        viewModel.closeActivityEvent.observe(this) { shouldClose ->
            if (shouldClose) finish()
        }
    }

    private fun initializeViews() {
        groupNameTextView = findViewById(R.id.group_name_text)
        locationTextView = findViewById(R.id.location_text)
        barcodeTextView = findViewById(R.id.barcode_text)
        creationDateTextView = findViewById(R.id.creation_date_text)
        backButton = findViewById(R.id.back_button)
        deleteButton = findViewById(R.id.delete_group_button)
        exportButton = findViewById(R.id.export_report_button)
        chartButton = findViewById(R.id.chart_button)
        compareButton = findViewById(R.id.compare_button)
        pieChartButton = findViewById(R.id.pie_chart_button) 
        recyclerView = findViewById(R.id.analysis_recycler_view)
        emptyView = findViewById(R.id.empty_view)

        backButton.setOnClickListener { finish() }
        deleteButton.setOnClickListener { showDeleteConfirmationDialog() }
        exportButton.setOnClickListener { checkPermissionAndExportPdf() }
        chartButton.setOnClickListener { showTrendChart() }
        compareButton.setOnClickListener { showComparisonDialog() }
        pieChartButton.setOnClickListener { showPieChartDialog() }

        groupNameTextView.setOnClickListener { 
            showEditInfoDialog("barcode", getString(R.string.detail_edit_barcode), currentBarcode) 
        }
        locationTextView.setOnClickListener {
            val locStr = locationTextView.text.toString()
            val cleanLoc = if(locStr.contains(": ")) locStr.split(": ", limit=2)[1] else locStr
            showEditInfoDialog("location", getString(R.string.detail_edit_location), cleanLoc)
        }
    }

    private fun showEditInfoDialog(key: String, title: String, currentValue: String) {
        val editText = EditText(this)
        editText.setText(currentValue)
        editText.setSelection(editText.text.length)
        val container = FrameLayout(this)
        val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.setMargins(50, 20, 50, 20)
        editText.layoutParams = params
        container.addView(editText)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(container)
            .setPositiveButton(getString(R.string.save)) { _, _ ->
                val newValue = editText.text.toString().trim()
                if (newValue != currentValue) viewModel.saveGroupProperty(currentGroupId!!, key, newValue)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showDeleteConfirmationDialog() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.wound_detail_delete_title))
            .setMessage(getString(R.string.wound_detail_delete_message))
            .setPositiveButton(getString(R.string.delete)) { _, _ -> viewModel.deleteWoundGroup(this, currentGroupId!!) }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showPieChartDialog() {
        if (analysisRecords.isEmpty()) {
            Toast.makeText(this, getString(R.string.wound_detail_no_data_to_show), Toast.LENGTH_SHORT).show()
            return
        }

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_tissue_pie_chart, null)
        val spinner = dialogView.findViewById<Spinner>(R.id.record_spinner)
        val pieChart = dialogView.findViewById<PieChart>(R.id.pie_chart)
        val summaryText = dialogView.findViewById<TextView>(R.id.summary_text)

        val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
        val sortedRecords = analysisRecords.sortedByDescending { it.date }
        
        val options = sortedRecords.map { record ->
            val area = record.woundArea
            val areaText = if(area > 0) "$area cm²" else getString(R.string.detail_no_data_label)
            "${dateFormat.format(record.date)} ($areaText)"
        }.toTypedArray()

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, options)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(0)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val uiData = viewModel.generatePieChartData(this@WoundGroupDetailActivity, sortedRecords[position])
                
                if (uiData.pieData != null) {
                    uiData.pieData.setValueFormatter(PercentFormatter(pieChart))
                    pieChart.data = uiData.pieData
                    pieChart.description.isEnabled = false
                    pieChart.centerText = getString(R.string.detail_pie_center)
                    pieChart.setCenterTextSize(16f)
                    pieChart.setUsePercentValues(true) 
                    pieChart.setEntryLabelColor(Color.BLACK)
                    pieChart.setEntryLabelTextSize(10f)
                    pieChart.legend.apply {
                        verticalAlignment = Legend.LegendVerticalAlignment.BOTTOM
                        horizontalAlignment = Legend.LegendHorizontalAlignment.CENTER
                        orientation = Legend.LegendOrientation.HORIZONTAL
                        setDrawInside(false)
                        isWordWrapEnabled = true
                    }
                    pieChart.invalidate()
                } else {
                    pieChart.clear()
                    pieChart.centerText = getString(R.string.detail_no_data_label)
                }
                summaryText.text = uiData.summaryText
                summaryText.setTextColor(uiData.summaryColor)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        AlertDialog.Builder(this).setView(dialogView).setPositiveButton(getString(R.string.close), null).show()
    }

    private fun showTrendChart() {
        if (analysisRecords.size < 2) {
            Toast.makeText(this, getString(R.string.wound_detail_chart_not_enough_data), Toast.LENGTH_SHORT).show()
            return
        }
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_wound_size_chart, null)
        val chart = dialogView.findViewById<LineChart>(R.id.line_chart)
        val assessmentText = dialogView.findViewById<TextView>(R.id.trend_assessment_text)
        val spinner = dialogView.findViewById<Spinner>(R.id.tissue_type_spinner)
        
        // ★ 核心修改：向 ViewModel 索取動態的組織清單
        val dynamicTissueKeys = viewModel.getDynamicTissueKeys()
        val options = dynamicTissueKeys.map { ReportGenerator.getLocalizedModelName(this, it) }.toTypedArray()
        
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, options)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val uiData = viewModel.generateLineChartData(this@WoundGroupDetailActivity, dynamicTissueKeys[position], analysisRecords)
                
                if (uiData.lineData != null) {
                    chart.data = uiData.lineData
                    chart.description.isEnabled = false
                    chart.xAxis.apply {
                        this.position = XAxis.XAxisPosition.BOTTOM
                        valueFormatter = object : ValueFormatter() {
                            override fun getFormattedValue(value: Float): String {
                                val index = value.toInt()
                                return if (index >= 0 && index < uiData.dates.size) uiData.dates[index] else ""
                            }
                        }
                        granularity = 1f
                    }
                    chart.invalidate()
                } else {
                    chart.clear()
                }
                assessmentText.text = uiData.assessmentText
                assessmentText.setTextColor(uiData.assessmentColor)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        AlertDialog.Builder(this).setView(dialogView).setPositiveButton(getString(R.string.close), null).show()
    }

    private fun showComparisonDialog() {
        if (analysisRecords.size < 2) {
            Toast.makeText(this, getString(R.string.wound_detail_need_two_records), Toast.LENGTH_SHORT).show()
            return
        }
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_comparison, null)
        val spinner1 = dialogView.findViewById<Spinner>(R.id.base_record_spinner)
        val spinner2 = dialogView.findViewById<Spinner>(R.id.second_record_spinner)
        val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
        
        val options = analysisRecords.map { record ->
            val area = record.woundArea
            val areaStr = if (area > 0) "$area cm²" else getString(R.string.detail_no_data_label)
            "${dateFormat.format(record.date)} ($areaStr)"
        }.toTypedArray()
        
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, options)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner1.adapter = adapter
        spinner2.adapter = adapter
        
        if (analysisRecords.size > 1) {
            spinner1.setSelection(analysisRecords.size - 1) 
            spinner2.setSelection(0) 
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_comparison_title))
            .setView(dialogView)
            .setPositiveButton(getString(R.string.compare), null) 
            .setNegativeButton(getString(R.string.cancel), null)
            .create()

        dialog.setOnShowListener {
            val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            button.setOnClickListener {
                val idx1 = spinner1.selectedItemPosition
                val idx2 = spinner2.selectedItemPosition
                
                if (idx1 != AdapterView.INVALID_POSITION && idx2 != AdapterView.INVALID_POSITION) {
                    val record1 = analysisRecords[idx1]
                    val record2 = analysisRecords[idx2]

                    if (record1.date.after(record2.date)) {
                        Toast.makeText(this@WoundGroupDetailActivity, getString(R.string.detail_compare_time_error), Toast.LENGTH_LONG).show()
                    } else if (record1.date == record2.date) {
                        Toast.makeText(this@WoundGroupDetailActivity, getString(R.string.detail_compare_same_error), Toast.LENGTH_SHORT).show()
                    } else {
                        showComparisonResult(record1, record2)
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showComparisonResult(record1: AnalysisRecordUI, record2: AnalysisRecordUI) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_comparison_result, null)
        val img1 = dialogView.findViewById<ImageView>(R.id.image_before)
        val img2 = dialogView.findViewById<ImageView>(R.id.image_after)
        val date1Text = dialogView.findViewById<TextView>(R.id.date_before)
        val date2Text = dialogView.findViewById<TextView>(R.id.date_after)
        val comparisonText = dialogView.findViewById<TextView>(R.id.comparison_data_text)
        
        val file1 = record1.overlayImageFile ?: record1.originalImageFile
        val file2 = record2.overlayImageFile ?: record2.originalImageFile
        
        if (file1 != null) Glide.with(this).load(file1).fitCenter().into(img1)
        if (file2 != null) Glide.with(this).load(file2).fitCenter().into(img2)
        
        val dateFormat = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
        date1Text.text = dateFormat.format(record1.date)
        date2Text.text = dateFormat.format(record2.date)
        
        val area1 = record1.woundArea
        val area2 = record2.woundArea
        
        if (area1 > 0 && area2 > 0) {
            val diff = area2 - area1
            val sb = StringBuilder()
            sb.append(getString(R.string.detail_compare_diff_title, area1, area2))
            if (diff < 0) {
                sb.append(getString(R.string.detail_compare_shrink, abs(diff)))
                comparisonText.setTextColor(Color.parseColor("#388E3C"))
            } else {
                sb.append(getString(R.string.detail_compare_expand, diff))
                comparisonText.setTextColor(Color.parseColor("#D32F2F"))
            }
            comparisonText.text = sb.toString()
        } else {
            comparisonText.text = getString(R.string.detail_compare_invalid)
            comparisonText.setTextColor(Color.DKGRAY)
        }
        AlertDialog.Builder(this).setView(dialogView).setPositiveButton(getString(R.string.close), null).show()
    }

    private fun checkPermissionAndExportPdf() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_CODE_WRITE_STORAGE)
            } else {
                startPdfExport()
            }
        } else {
            startPdfExport()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_WRITE_STORAGE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startPdfExport()
            } else {
                Toast.makeText(this, getString(R.string.wound_detail_permission_denied), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startPdfExport() {
        if (analysisRecords.isEmpty()) { 
            Toast.makeText(this, getString(R.string.wound_detail_no_records_export), Toast.LENGTH_SHORT).show()
            return 
        }
        Toast.makeText(this, getString(R.string.wound_detail_generating_pdf), Toast.LENGTH_SHORT).show()
        
        val displayId = currentBarcode.ifEmpty { groupNameTextView.text.toString() }
        val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault())
        
        val pdfRecords = analysisRecords.map {
            PdfExportUtil.PdfRecord(
                date = it.date,
                imageFile = it.overlayImageFile ?: it.originalImageFile,
                woundArea = it.woundArea,
                maxLength = it.maxLength,
                tissuePercentages = it.tissuePercentages
            )
        }

        PdfExportUtil.exportToPdf(
            context = this,
            displayId = displayId,
            titleStr = getString(R.string.wound_detail_pdf_title),
            idStr = getString(R.string.detail_record_barcode, displayId),
            locationStr = locationTextView.text.toString(),
            dateStr = creationDateTextView.text.toString(),
            countStr = getString(R.string.wound_detail_record_count, analysisRecords.size),
            exportTimeStr = getString(R.string.wound_detail_export_time, dateFormat.format(Date())),
            records = pdfRecords,
            onSuccess = { uri, pathMsg ->
                runOnUiThread {
                    Toast.makeText(this, getString(R.string.wound_detail_pdf_success, pathMsg), Toast.LENGTH_LONG).show()
                    if (uri != null) sharePdfReport(uri)
                }
            },
            onError = { errorMsg ->
                runOnUiThread { 
                    Toast.makeText(this, getString(R.string.wound_detail_pdf_failed, errorMsg), Toast.LENGTH_SHORT).show() 
                }
            }
        )
    }

    private fun sharePdfReport(uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.wound_detail_share_report)))
    }

    private fun setupRecyclerView() {
        analysisAdapter = AnalysisRecordAdapter(analysisRecords) { record ->
            showAnalysisDetail(record)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = analysisAdapter
    }

    private fun showAnalysisDetail(record: AnalysisRecordUI) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_analysis_detail, null)
        val imageView = dialogView.findViewById<ImageView>(R.id.detail_image_view)
        val spinner = dialogView.findViewById<Spinner>(R.id.detail_display_spinner)
        val reportTextView = dialogView.findViewById<TextView>(R.id.detail_report_text)
        val closeButton = dialogView.findViewById<Button>(R.id.detail_close_button)
        val titleText = dialogView.findViewById<TextView>(R.id.dialog_title)
        
        val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
        titleText.text = getString(R.string.wound_detail_analysis_time, dateFormat.format(record.date))
        
        reportTextView.text = ReportGenerator.createHistoricalReport(
            context = this@WoundGroupDetailActivity,
            woundArea = record.woundArea,
            maxLength = record.maxLength,
            tissuePercentages = record.tissuePercentages
        )
        
        val finalOriginal = record.originalImageFile
        val finalOverlay = record.overlayImageFile
        val finalGrayscale = record.grayscaleImageFile
        val finalLength = record.lengthImageFile 
        val finalGrid = record.gridImageFile
        
        val displayModes = resources.getStringArray(R.array.detail_display_modes)
        val spinnerAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, displayModes)
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = spinnerAdapter
        
        val dialog = AlertDialog.Builder(this).setView(dialogView).setCancelable(true).create()
        
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val fileToShow = when (position) {
                    0 -> finalOverlay ?: finalOriginal
                    1 -> finalGrayscale ?: finalOriginal
                    2 -> finalOriginal
                    3 -> finalLength ?: finalOriginal
                    4 -> finalGrid ?: finalOriginal
                    else -> finalOriginal
                }
                if (fileToShow != null && fileToShow.exists()) {
                    Glide.with(this@WoundGroupDetailActivity).load(fileToShow).fitCenter().into(imageView)
                } else {
                    Toast.makeText(this@WoundGroupDetailActivity, getString(R.string.detail_img_not_found), Toast.LENGTH_SHORT).show()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        closeButton.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    inner class AnalysisRecordAdapter(
        private val recordsList: List<AnalysisRecordUI>,
        private val onItemClick: (AnalysisRecordUI) -> Unit
    ) : RecyclerView.Adapter<AnalysisRecordAdapter.ViewHolder>() {
        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val previewImageView: ImageView = view.findViewById(R.id.record_image)
            val dateTextView: TextView = view.findViewById(R.id.record_date)
            val summaryTextView: TextView = view.findViewById(R.id.record_area)
            val deleteButton: ImageButton = view.findViewById(R.id.delete_record_button)
        }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_analysis_record, parent, false)
            return ViewHolder(view)
        }
        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val record = recordsList[position]
            val imageFile = record.overlayImageFile ?: record.originalImageFile
            if (imageFile != null) {
                Glide.with(holder.itemView.context).load(imageFile).centerCrop().into(holder.previewImageView)
            }
            val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
            holder.dateTextView.text = dateFormat.format(record.date)
            
            val area = record.woundArea
            val maxLength = record.maxLength
            if (area > 0) {
                var summary = getString(R.string.detail_record_area, area)
                if (maxLength > 0) {
                    summary += " / " + getString(R.string.detail_max_length, maxLength)
                }
                holder.summaryTextView.text = summary
            } else {
                holder.summaryTextView.text = getString(R.string.detail_record_view)
            }
            
            holder.itemView.setOnClickListener { onItemClick(record) }
            
            holder.deleteButton.setOnClickListener {
                AlertDialog.Builder(this@WoundGroupDetailActivity)
                    .setTitle(getString(R.string.detail_delete_title))
                    .setMessage(getString(R.string.detail_record_delete_msg))
                    .setPositiveButton(getString(R.string.delete)) { _, _ ->
                        viewModel.deleteRecord(this@WoundGroupDetailActivity, currentGroupId!!, record)
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .show()
            }
        }
        override fun getItemCount(): Int = recordsList.size
    }
}