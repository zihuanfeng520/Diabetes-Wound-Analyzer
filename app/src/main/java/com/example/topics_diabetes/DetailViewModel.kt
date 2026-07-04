package com.example.topics_diabetes

import android.app.Application
import android.content.Context
import android.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.github.mikephil.charting.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.*
import kotlin.math.abs

class DetailViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: WoundRepository
    private val modelManager = ModelManager(application)

    private val _woundGroup = MutableLiveData<WoundGroupEntity?>()
    val woundGroup: LiveData<WoundGroupEntity?> = _woundGroup

    private val _records = MutableLiveData<List<AnalysisRecordUI>>()
    val records: LiveData<List<AnalysisRecordUI>> = _records

    private val _eventMessage = MutableLiveData<String>()
    val eventMessage: LiveData<String> = _eventMessage

    private val _closeActivityEvent = MutableLiveData<Boolean>()
    val closeActivityEvent: LiveData<Boolean> = _closeActivityEvent

    init {
        val dao = WoundDatabase.getDatabase(application).woundDao()
        repository = WoundRepository(dao)
        
        viewModelScope.launch(Dispatchers.IO) {
            modelManager.initializeModels()
        }
    }

    // ★ 核心新增：動態向 ModelManager 索取目前有啟用的組織清單
    fun getDynamicTissueKeys(): List<String> {
        val configs = modelManager.loadModelConfigs()
        val keys = mutableListOf("wound_area", "max_length") // 固定保留這兩個基本數據
        
        configs.forEach { config ->
            // 把 gt_tissue (已用 wound_area 代替) 排除，其餘啟用的模型都加入選單
            if (config.id != "gt_tissue" && config.id != "wound_area" && config.enabled) {
                keys.add(config.id)
            }
        }
        return keys
    }

    fun loadWoundGroupData(groupId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val group = repository.getGroupById(groupId)
            if (group == null) {
                _eventMessage.postValue(getApplication<Application>().getString(R.string.wound_detail_not_found))
                _closeActivityEvent.postValue(true)
                return@launch
            }
            
            val dbRecords = repository.getRecordsByGroupId(groupId)
            val groupDir = File(getApplication<Application>().getExternalFilesDir(null), "WoundGroups/$groupId")
            
            val uiRecords = dbRecords.map { entity ->
                AnalysisRecordUI(
                    dbId = entity.id,
                    timestamp = entity.filePrefix,
                    date = Date(entity.date),
                    originalImageFile = File(groupDir, "${entity.filePrefix}_original.jpg").takeIf { it.exists() },
                    overlayImageFile = File(groupDir, "${entity.filePrefix}_overlay.jpg").takeIf { it.exists() },
                    grayscaleImageFile = File(groupDir, "${entity.filePrefix}_grayscale.jpg").takeIf { it.exists() },
                    lengthImageFile = File(groupDir, "${entity.filePrefix}_length.jpg").takeIf { it.exists() },
                    gridImageFile = File(groupDir, "${entity.filePrefix}_grid.jpg").takeIf { it.exists() },
                    reportContent = entity.reportContent,
                    woundArea = entity.woundArea,
                    maxLength = entity.maxLength,
                    tissuePercentages = entity.tissuePercentages
                )
            }
            _woundGroup.postValue(group)
            _records.postValue(uiRecords)
        }
    }

    fun saveGroupProperty(groupId: String, key: String, value: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val group = repository.getGroupById(groupId) ?: return@launch
            val updatedGroup = when (key) {
                "barcode" -> group.copy(barcode = value, name = value, updatedAt = System.currentTimeMillis())
                "location" -> group.copy(location = value, updatedAt = System.currentTimeMillis())
                else -> group
            }
            repository.updateGroup(updatedGroup)
            _eventMessage.postValue(getApplication<Application>().getString(R.string.detail_edit_success))
            loadWoundGroupData(groupId) 
        }
    }

    fun deleteWoundGroup(context: Context, groupId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteGroupById(groupId)
            FileManager.deleteGroupFolder(context, groupId)
            _eventMessage.postValue(context.getString(R.string.wound_detail_delete_success))
            _closeActivityEvent.postValue(true)
        }
    }

    fun deleteRecord(context: Context, groupId: String, record: AnalysisRecordUI) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteRecordById(record.dbId)
            FileManager.deleteRecordImages(context, groupId, record.timestamp)
            loadWoundGroupData(groupId) 
        }
    }

    data class PieChartUiData(val pieData: PieData?, val summaryText: String, val summaryColor: Int)

    fun generatePieChartData(context: Context, record: AnalysisRecordUI): PieChartUiData {
        val entries = ArrayList<PieEntry>()
        val colors = ArrayList<Int>()
        var totalInputSum = 0f
        val tempValues = mutableMapOf<String, Float>()

        for ((tissueKey, percent) in record.tissuePercentages) {
            if (percent > 0) {
                tempValues[tissueKey] = percent
                totalInputSum += percent
            }
        }

        if (tempValues.isEmpty()) {
            return PieChartUiData(null, context.getString(R.string.detail_pie_no_data), Color.DKGRAY)
        }

        var maxTissueKey = ""
        var maxVisualPercent = 0f

        for ((key, value) in tempValues) {
            val visualPercent = (value / totalInputSum) * 100f
            entries.add(PieEntry(value, ReportGenerator.getLocalizedModelName(context, key)))
            
            val modelColor = modelManager.getModelConfig(key)?.color ?: Color.GRAY
            colors.add(modelColor)

            if (visualPercent > maxVisualPercent) {
                maxVisualPercent = visualPercent
                maxTissueKey = key
            }
        }

        val dataSet = PieDataSet(entries, "").apply {
            this.colors = colors
            valueTextSize = 12f
            valueTextColor = Color.WHITE
        }

        val sb = StringBuilder()
        sb.append(context.getString(R.string.detail_pie_main_tissue, ReportGenerator.getLocalizedModelName(context, maxTissueKey), maxVisualPercent))
        
        val summaryColor = when {
            maxTissueKey == "necrotic_tissue" && maxVisualPercent > 20 -> {
                sb.append(context.getString(R.string.detail_pie_warn_necrosis))
                Color.RED
            }
            maxTissueKey == "granulation" || maxTissueKey == "epithelization" -> {
                sb.append(context.getString(R.string.detail_pie_good_healing))
                Color.parseColor("#388E3C")
            }
            maxTissueKey == "slough" -> {
                sb.append(context.getString(R.string.detail_pie_warn_slough))
                Color.parseColor("#F57C00")
            }
            else -> {
                sb.append(context.getString(R.string.detail_pie_monitor))
                Color.DKGRAY
            }
        }

        return PieChartUiData(PieData(dataSet), sb.toString(), summaryColor)
    }

    data class LineChartUiData(val lineData: LineData?, val dates: List<String>, val assessmentText: String, val assessmentColor: Int)

    fun generateLineChartData(context: Context, tissueKey: String, records: List<AnalysisRecordUI>): LineChartUiData {
        val entries = ArrayList<Entry>()
        val dates = ArrayList<String>()
        val dateFormat = java.text.SimpleDateFormat("MM/dd", Locale.getDefault())
        val sortedRecords = records.sortedBy { it.date }
        
        var firstSize = 0f
        var lastSize = 0f
        var validCount = 0
        
        sortedRecords.forEach { record ->
            val area = record.getAreaFor(tissueKey)
            entries.add(Entry(validCount.toFloat(), area))
            dates.add(dateFormat.format(record.date))
            if (validCount == 0) firstSize = area
            lastSize = area
            validCount++
        }
        
        if (entries.isEmpty()) {
            return LineChartUiData(null, emptyList(), context.getString(R.string.detail_chart_cannot_extract), Color.DKGRAY)
        }
        
        val labelStr = if (tissueKey == "max_length") {
            context.getString(R.string.detail_chart_y_axis_length, ReportGenerator.getLocalizedModelName(context, tissueKey))
        } else {
            context.getString(R.string.detail_chart_y_axis, ReportGenerator.getLocalizedModelName(context, tissueKey))
        }
        
        val dataSet = LineDataSet(entries, labelStr).apply {
            val mappedKey = if (tissueKey == "wound_area") "gt_tissue" else tissueKey
            val modelColor = modelManager.getModelConfig(mappedKey)?.color ?: when(tissueKey) {
                "max_length" -> Color.parseColor("#FF5722")
                else -> Color.parseColor("#009688")
            }
            
            color = modelColor
            setCircleColor(modelColor)
            valueTextSize = 10f
            lineWidth = 2f
            setDrawValues(true)
        }
        
        val diff = lastSize - firstSize
        val unit = if (tissueKey == "max_length") "cm" else "cm²"
        val sb = StringBuilder()
        
        sb.append(context.getString(R.string.detail_chart_initial_current_dynamic, ReportGenerator.getLocalizedModelName(context, tissueKey), firstSize, lastSize, unit))
        
        var assessmentColor = Color.DKGRAY
        if (tissueKey == "wound_area" || tissueKey == "max_length") {
            if (lastSize < firstSize) {
                val percent = if (firstSize > 0) ((abs(diff) / firstSize) * 100).toInt() else 0
                val str = context.getString(R.string.detail_chart_shrink, percent)
                sb.append(if(tissueKey == "max_length") str.replace("縮小", "縮短") else str)
                assessmentColor = Color.parseColor("#388E3C")
            } else if (lastSize > firstSize) {
                if (firstSize == 0f) {
                    sb.append(context.getString(R.string.detail_chart_new_data))
                } else {
                    val percent = ((diff / firstSize) * 100).toInt()
                    val str = context.getString(R.string.detail_chart_expand, percent)
                    sb.append(if(tissueKey == "max_length") str.replace("擴大", "變長") else str)
                }
                assessmentColor = Color.parseColor("#D32F2F")
            } else {
                sb.append(context.getString(R.string.detail_chart_no_change))
                assessmentColor = Color.parseColor("#F57C00")
            }
        } else {
            if (diff > 0) {
                if (firstSize == 0f) {
                    sb.append(context.getString(R.string.detail_chart_warning_new_tissue))
                } else {
                    val percent = ((diff / firstSize) * 100).toInt()
                    sb.append(context.getString(R.string.detail_chart_increase, diff, percent))
                }
                assessmentColor = Color.RED
            } else if (diff < 0) {
                val percent = if (firstSize > 0) ((abs(diff) / firstSize) * 100).toInt() else 0
                sb.append(context.getString(R.string.detail_chart_decrease, abs(diff), percent))
                assessmentColor = Color.parseColor("#388E3C")
            } else {
                if (firstSize == 0f) {
                    sb.append(context.getString(R.string.detail_chart_good_no_tissue))
                    assessmentColor = Color.parseColor("#388E3C")
                } else {
                    sb.append(context.getString(R.string.detail_chart_no_change))
                }
            }
        }
        return LineChartUiData(LineData(dataSet), dates, sb.toString(), assessmentColor)
    }
}

data class AnalysisRecordUI(
    val dbId: String,
    val timestamp: String,
    val date: Date,
    val originalImageFile: File?,
    val overlayImageFile: File?,
    val grayscaleImageFile: File?,
    val lengthImageFile: File?,
    val gridImageFile: File?,
    val reportContent: String,
    val woundArea: Float,
    val maxLength: Float,
    val tissuePercentages: Map<String, Float>
) {
    fun getAreaFor(tissueKey: String): Float {
        if (tissueKey == "wound_area") return woundArea
        if (tissueKey == "max_length") return maxLength
        val percent = tissuePercentages[tissueKey] ?: 0f
        return woundArea * (percent / 100f)
    }
}