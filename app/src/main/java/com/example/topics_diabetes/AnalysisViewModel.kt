package com.example.topics_diabetes

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.pow

class AnalysisViewModel(application: Application) : AndroidViewModel(application) {

    val progressState = MutableLiveData<ProgressData>()
    val analysisState = MutableLiveData<AnalysisState>()
    val saveState = MutableLiveData<SaveState>()
    val reportText = MutableLiveData<String>()
    
    val displayImageLiveData = MutableLiveData<Bitmap>()

    var overlayBitmap: Bitmap? = null
    var grayscaleBitmap: Bitmap? = null
    var filteredCombinedBitmap: Bitmap? = null
    var filteredGrayscaleBitmap: Bitmap? = null
    var filteredLengthBitmap: Bitmap? = null

    var detectedCircles = listOf<CircleInfo>()
    var calibrationFactor: Float = 0f
    var currentMaxLengthCm: Float = 0f
    var referenceCirclePixels: Int = 0

    private val filteredPixelCounts = mutableMapOf<String, Int>()
    var analysisResult: MultiModelHelper.MultiModelResult? = null
        private set
        
    private var mainWoundIndices: List<Int> = emptyList()
    private var modelOutputWidth: Int = 0
    private var modelOutputHeight: Int = 0
    private var maxP1: android.graphics.Point? = null
    private var maxP2: android.graphics.Point? = null

    private var multiModelHelper: MultiModelHelper? = null
    private val repository: WoundRepository
    
    private var cachedModelConfigs: List<ModelManager.ModelConfig>? = null
    private val renderMutex = Mutex()
    private var displayJob: Job? = null

    init {
        val dao = WoundDatabase.getDatabase(application).woundDao()
        repository = WoundRepository(dao)
        initializeAI()
    }

    // ★ 核心修復：專屬翻譯官！強制根據 App 內部的語言設定，產生正確語系的 Context
    private fun getLocalizedContext(): Context {
        val context = getApplication<Application>()
        val prefs = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
        val langPref = prefs.getInt("REPORT_LANGUAGE", 0)
        
        val locale = when (langPref) {
            1 -> Locale.TRADITIONAL_CHINESE
            2 -> Locale.ENGLISH
            else -> Locale.getDefault()
        }
        
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    private fun getConfigs(): List<ModelManager.ModelConfig> {
        if (cachedModelConfigs == null) {
            cachedModelConfigs = ModelManager(getApplication()).loadModelConfigs()
        }
        return cachedModelConfigs!!
    }

    private fun initializeAI() {
        viewModelScope.launch(Dispatchers.Default) {
            multiModelHelper = MultiModelHelper(getApplication())
            multiModelHelper?.initializeModels()
        }
    }

    suspend fun getWoundGroups(barcode: String?): List<WoundGroupEntity> = withContext(Dispatchers.IO) {
        val dao = WoundDatabase.getDatabase(getApplication()).woundDao()
        val allGroups = dao.getGroupsWithRecordCount().map { it.group }
        if (!barcode.isNullOrEmpty()) {
            allGroups.filter { it.barcode == barcode }
        } else {
            allGroups
        }
    }

    fun detectMarkerOnly(bitmap: Bitmap, cameraMarker: CameraMarkerData?, currentStickerDiameter: Float, colorTolerance: Int, searchAreaSize: Int) {
        val appContext = getApplication<Application>()
        val locContext = getLocalizedContext() // ★ 叫出翻譯官
        analysisState.postValue(AnalysisState.DetectingMarker)
        
        viewModelScope.launch(Dispatchers.Default) {
            try {
                detectedCircles = emptyList() 
                
                if (cameraMarker != null && cameraMarker.isValid()) {
                    var cameraCircle = CvVisionUtil.scaleCameraMarkerToImage(
                        cameraMarker.x, cameraMarker.y, cameraMarker.r, cameraMarker.c, 
                        cameraMarker.w, cameraMarker.h, bitmap.width, bitmap.height
                    )
                    cameraCircle = cameraCircle.copy(pixelCount = (Math.PI * cameraCircle.radius * cameraCircle.radius).toInt())
                    detectedCircles = listOf(cameraCircle)
                } else {
                    val targetSize = 1080f
                    val maxDim = maxOf(bitmap.width, bitmap.height)
                    val ratio = if (maxDim > targetSize) targetSize / maxDim else 1.0f
                    
                    val proxyW = (bitmap.width * ratio).toInt()
                    val proxyH = (bitmap.height * ratio).toInt()

                    val proxyBitmap = if (ratio < 1.0f) {
                        Bitmap.createScaledBitmap(bitmap, proxyW, proxyH, true)
                    } else {
                        bitmap.copy(Bitmap.Config.ARGB_8888, true)
                    }
                    
                    val detectionResult = EnhancedGreenCircleAnalyzer.detectGreenCirclesFromBitmap(appContext, proxyBitmap, colorTolerance)
                    
                    if (!proxyBitmap.isRecycled) {
                        proxyBitmap.recycle()
                    }

                    if (detectionResult.detected && detectionResult.circles.isNotEmpty()) {
                        val best = detectionResult.circles.maxByOrNull { it.score }!!
                        
                        val safeBitmapForSnap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                        val snapped = CvVisionUtil.snapToActualCircle(safeBitmapForSnap, best.centerX / ratio, best.centerY / ratio, colorTolerance, searchAreaSize)
                        if (!safeBitmapForSnap.isRecycled) {
                            safeBitmapForSnap.recycle()
                        }
                        
                        detectedCircles = listOf(snapped.copy(pixelCount = (Math.PI * snapped.radius.pow(2)).toInt()))
                    }
                }

                if (detectedCircles.isNotEmpty()) {
                    val ref = detectedCircles.maxByOrNull { it.score }
                    if (ref != null) {
                        referenceCirclePixels = ref.pixelCount
                        calibrationFactor = Math.PI.toFloat() * (currentStickerDiameter / 10.0f / 2f).pow(2)
                        analysisState.postValue(AnalysisState.MarkerConfirmReady)
                    }
                } else {
                    analysisState.postValue(AnalysisState.RequireManualMark) 
                }
            } catch (e: Exception) {
                // ★ 錯誤訊息也套用翻譯官
                analysisState.postValue(AnalysisState.Error(e.message ?: locContext.getString(R.string.error_detect_failed)))
            }
        }
    }

    fun startInference(bitmap: Bitmap, currentStickerDiameter: Float, isLowEndMode: Boolean, defaultDisplayModeIndex: Int) {
        val locContext = getLocalizedContext() // ★ 叫出翻譯官
        analysisState.postValue(AnalysisState.Loading)
        
        // ★ 進度條文字套用翻譯官
        progressState.postValue(ProgressData(0, 100, locContext.getString(R.string.analysis_preparing)))

        viewModelScope.launch(Dispatchers.Default) {
            try {
                var attempts = 0
                while (multiModelHelper?.isModelsReady() != true && attempts < 50) { delay(100); attempts++ }
                if (multiModelHelper?.isModelsReady() != true) throw Exception(locContext.getString(R.string.analysis_init_timeout))

                val startTime = System.currentTimeMillis()
                val multiResult = multiModelHelper?.runMultiModelInferenceWithProgress(bitmap) { cur, tot, name -> 
                    // ★ 進度條細節套用翻譯官，解決中英混雜！
                    progressState.postValue(ProgressData(cur, tot, locContext.getString(R.string.analysis_analyzing, ReportGenerator.getLocalizedModelName(locContext, name)))) 
                } ?: throw Exception(locContext.getString(R.string.analysis_inference_failed))

                val processingTime = System.currentTimeMillis() - startTime
                analysisResult = multiResult

                processResultImages(bitmap, multiResult, isLowEndMode)

                val reportStr = ReportGenerator.createScreenReport(
                    context = locContext, multiResult = multiResult, detectedCircles = detectedCircles,
                    calibrationFactor = calibrationFactor, currentStickerDiameter = currentStickerDiameter,
                    currentMaxLengthCm = currentMaxLengthCm, filteredPixelCounts = filteredPixelCounts,
                    referenceCirclePixels = referenceCirclePixels, bmpW = bitmap.width, bmpH = bitmap.height,
                    processingTime = processingTime
                )
                reportText.postValue(reportStr)
                analysisState.postValue(AnalysisState.Success(multiResult))
            } catch (e: Exception) {
                analysisState.postValue(AnalysisState.Error(e.message ?: locContext.getString(R.string.error_analysis_failed)))
            }
        }
    }

    private fun processResultImages(bitmap: Bitmap, multiResult: MultiModelHelper.MultiModelResult, isLowEndMode: Boolean) {
        val gtTissue = multiResult.individualResults["gt_tissue"] ?: return
        modelOutputWidth = if (gtTissue.outputShape.size >= 4) gtTissue.outputShape[2] else bitmap.width
        modelOutputHeight = if (gtTissue.outputShape.size >= 4) gtTissue.outputShape[1] else bitmap.height
        
        val modelConfigs = getConfigs()
        val gtThreshold = modelConfigs.find { it.id == "gt_tissue" }?.threshold ?: 0.5f

        val bestComp = WoundMathUtil.findMainWoundComponent(gtTissue.outputData, modelOutputWidth, modelOutputHeight, gtThreshold)
        mainWoundIndices = bestComp
        
        val maxLengthResult = WoundMathUtil.calculateMaxLength(bestComp, modelOutputWidth, modelOutputHeight)
        maxP1 = maxLengthResult.p1
        maxP2 = maxLengthResult.p2
        
        if (calibrationFactor > 0 && referenceCirclePixels > 0) {
            val scaleFactor = (bitmap.width * bitmap.height).toFloat() / (modelOutputWidth * modelOutputHeight)
            if (referenceCirclePixels / scaleFactor > 0) {
                currentMaxLengthCm = maxLengthResult.maxLengthPixels * Math.sqrt((calibrationFactor / (referenceCirclePixels / scaleFactor)).toDouble()).toFloat()
            }
        }
        
        val isMainWound = BooleanArray(modelOutputWidth * modelOutputHeight)
        bestComp.forEach { isMainWound[it] = true }
        
        // ★ 核心修復：動態計算出照片被 AI 壓縮了幾倍
        val areaScaleFactor = (bitmap.width * bitmap.height).toFloat() / (modelOutputWidth * modelOutputHeight).toFloat()
        
        filteredPixelCounts.clear()
        multiResult.individualResults.forEach { (modelId, tRes) ->
            var newCount = 0
            for (i in 0 until modelOutputWidth * modelOutputHeight) {
                if (isMainWound[i] && tRes.outputData[i] > 0.5f) newCount++ else tRes.outputData[i] = 0f
            }
            // ★ 將算出來的像素數乘上縮放倍率，精準還原成原圖的真實面積比例
            filteredPixelCounts[modelId] = (newCount * areaScaleFactor).toInt()
        }

        if (!isLowEndMode) {
            val maskBitmap512 = Bitmap.createBitmap(modelOutputWidth, modelOutputHeight, Bitmap.Config.ARGB_8888)
            val maskPixels = IntArray(modelOutputWidth * modelOutputHeight) { i -> if (isMainWound[i]) Color.WHITE else Color.TRANSPARENT }
            maskBitmap512.setPixels(maskPixels, 0, modelOutputWidth, 0, 0, modelOutputWidth, modelOutputHeight)
            
            val scaledMask = if (modelOutputWidth != bitmap.width || modelOutputHeight != bitmap.height) {
                val scaled = Bitmap.createScaledBitmap(maskBitmap512, bitmap.width, bitmap.height, true)
                maskBitmap512.recycle()
                scaled
            } else {
                maskBitmap512
            }
            
            overlayBitmap = DrawingUtil.createCombinedOverlay(bitmap, multiResult.individualResults, modelConfigs)
            grayscaleBitmap = DrawingUtil.createCombinedGrayscale(bitmap, multiResult.individualResults, modelConfigs)
            filteredCombinedBitmap = DrawingUtil.createFilteredCombinedBitmap(bitmap, scaledMask, overlayBitmap!!)
            filteredGrayscaleBitmap = DrawingUtil.createFilteredGrayscaleBitmap(bitmap, scaledMask, grayscaleBitmap!!)
            filteredLengthBitmap = DrawingUtil.createLengthBitmap(bitmap, scaledMask, modelOutputWidth, modelOutputHeight, maxP1, maxP2, currentMaxLengthCm)
            
            scaledMask.recycle()
        }
    }

    fun requestDisplayImage(bitmap: Bitmap, displayModeIndex: Int, selectedModelIds: Set<String>, isLowEndMode: Boolean) {
        displayJob?.cancel() 
        displayJob = viewModelScope.launch(Dispatchers.Default) {
            val result = analysisResult ?: return@launch
            
            if (!isLowEndMode) {
                val outBmp = if (selectedModelIds.size == 1 && selectedModelIds.first() != "all") {
                    val modelId = selectedModelIds.first()
                    val singleRes = result.individualResults[modelId]
                    if (singleRes != null) {
                        DrawingUtil.createSingleModelBitmap(bitmap, singleRes, displayModeIndex, maxP1, maxP2, currentMaxLengthCm)
                    } else bitmap.copy(Bitmap.Config.ARGB_8888, true)
                } else if (selectedModelIds.isEmpty() || (selectedModelIds.size == 1 && selectedModelIds.first() == "all")) {
                    when (displayModeIndex) {
                        0 -> filteredCombinedBitmap ?: bitmap
                        1 -> bitmap
                        2 -> filteredGrayscaleBitmap ?: bitmap
                        3 -> filteredLengthBitmap ?: bitmap
                        else -> filteredCombinedBitmap ?: bitmap
                    }
                } else {
                    // 多選模式：根據選中的 ID 和顯示模式進行繪製
                    val allConfigs = getConfigs()
                    val filteredConfigs = allConfigs.filter { it.id in selectedModelIds }
                    
                    when (displayModeIndex) {
                        0 -> DrawingUtil.createCombinedOverlay(bitmap, result.individualResults, filteredConfigs)
                        1 -> bitmap.copy(Bitmap.Config.ARGB_8888, true)
                        2 -> DrawingUtil.createCombinedGrayscale(bitmap, result.individualResults, filteredConfigs)
                        3 -> {
                            // 長度模式：先畫疊加再加線條，或者直接呼叫專屬函式
                            val overlay = DrawingUtil.createCombinedOverlay(bitmap, result.individualResults, filteredConfigs)
                            // 這裡使用簡單處理，直接在疊加上畫長度
                            DrawingUtil.createLengthBitmap(overlay, overlay, modelOutputWidth, modelOutputHeight, maxP1, maxP2, currentMaxLengthCm)
                        }
                        else -> DrawingUtil.createCombinedOverlay(bitmap, result.individualResults, filteredConfigs)
                    }
                }
                if (isActive) displayImageLiveData.postValue(outBmp)
            } else {
                renderMutex.withLock {
                    if (!isActive) return@withLock 
                    val outBmp = generateImageOnDemand(bitmap, displayModeIndex, selectedModelIds)
                    if (isActive) displayImageLiveData.postValue(outBmp)
                }
            }
        }
    }

    private fun generateImageOnDemand(
        originalBitmap: Bitmap,
        displayModeIndex: Int,
        selectedModelIds: Set<String>
    ): Bitmap {
        val result = analysisResult ?: return originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val configs = getConfigs()
        val filteredConfigs = if (selectedModelIds.isEmpty() || "all" in selectedModelIds) configs else configs.filter { it.id in selectedModelIds }

        val safeW = originalBitmap.width
        val safeH = originalBitmap.height

        val maskBitmap512 = Bitmap.createBitmap(modelOutputWidth, modelOutputHeight, Bitmap.Config.ARGB_8888)
        val maskPixels = IntArray(modelOutputWidth * modelOutputHeight) { Color.TRANSPARENT }
        mainWoundIndices.forEach { maskPixels[it] = Color.WHITE }
        maskBitmap512.setPixels(maskPixels, 0, modelOutputWidth, 0, 0, modelOutputWidth, modelOutputHeight)
        
        val safeMask = if (safeW != modelOutputWidth || safeH != modelOutputHeight) {
            val scaled = Bitmap.createScaledBitmap(maskBitmap512, safeW, safeH, true)
            maskBitmap512.recycle()
            scaled
        } else {
            maskBitmap512
        }

        val outBmp: Bitmap
        if (selectedModelIds.size == 1 && selectedModelIds.first() != "all") {
            val modelId = selectedModelIds.first()
            val singleRes = result.individualResults[modelId]
            outBmp = if (singleRes != null) {
                DrawingUtil.createSingleModelBitmap(originalBitmap, singleRes, displayModeIndex, maxP1, maxP2, currentMaxLengthCm)
            } else {
                originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
            }
        } else {
            outBmp = when (displayModeIndex) {
                0 -> {
                    val base = DrawingUtil.createCombinedOverlay(originalBitmap, result.individualResults, filteredConfigs)
                    val filtered = DrawingUtil.createFilteredCombinedBitmap(originalBitmap, safeMask, base)
                    base.recycle()
                    filtered
                }
                1 -> originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
                2 -> {
                    val base = DrawingUtil.createCombinedGrayscale(originalBitmap, result.individualResults, filteredConfigs)
                    val filtered = DrawingUtil.createFilteredGrayscaleBitmap(originalBitmap, safeMask, base)
                    base.recycle()
                    filtered
                }
                3 -> DrawingUtil.createLengthBitmap(originalBitmap, safeMask, modelOutputWidth, modelOutputHeight, maxP1, maxP2, currentMaxLengthCm)
                else -> originalBitmap.copy(Bitmap.Config.ARGB_8888, true)
            }
        }
        
        safeMask.recycle()
        return outBmp
    }

    fun saveAnalysisToGroup(group: WoundGroupEntity, originalBitmap: Bitmap, originalUri: Uri?, isLowEndMode: Boolean, currentStickerDiameter: Float) {
        val appContext = getApplication<Application>()
        val locContext = getLocalizedContext() // ★ 叫出翻譯官
        saveState.postValue(SaveState.Saving)
        
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (analysisResult == null) throw Exception(locContext.getString(R.string.error_invalid_analysis_data))
                val bmpW = originalBitmap.width; val bmpH = originalBitmap.height

                val reportContent = ReportGenerator.generateReport(
                    context = locContext, multiResult = analysisResult!!, group = group, detectedCircles = detectedCircles,
                    calibrationFactor = calibrationFactor, currentStickerDiameter = currentStickerDiameter, currentMaxLengthCm = currentMaxLengthCm,
                    filteredPixelCounts = filteredPixelCounts, referenceCirclePixels = referenceCirclePixels, bitmapWidth = bmpW, bitmapHeight = bmpH
                )

                val woundPixels = filteredPixelCounts["gt_tissue"] ?: (analysisResult?.individualResults?.get("gt_tissue")?.pixelCount ?: 1)
                val realArea = ReportGenerator.pixelsToRealArea(woundPixels, calibrationFactor, referenceCirclePixels, bmpW, bmpH)
                val displayArea = if (calibrationFactor > 0) String.format(Locale.US, "%.2f", realArea) else locContext.getString(R.string.report_note_uncalibrated)
                
                // ★ 照片浮水印也套用翻譯官，讓存下來的圖也是全中文
                var watermarkText = "${SimpleDateFormat("yyyy/MM/dd-HH:mm:ss", Locale.US).format(Date())} ${locContext.getString(R.string.tissue_wound_area)} $displayArea cm²"
                if (currentMaxLengthCm > 0f) watermarkText += " | ${locContext.getString(R.string.trend_max_length)}: ${String.format(Locale.US, "%.2f", currentMaxLengthCm)} cm"

                val filePrefix = FileManager.generateFilePrefix(group.barcode)

                if (!isLowEndMode) {
                    val finalOverlay = filteredCombinedBitmap ?: originalBitmap
                    val finalGrayscale = filteredGrayscaleBitmap ?: originalBitmap
                    val finalLength = filteredLengthBitmap ?: originalBitmap
                    val finalGrid = DrawingUtil.createTissueGridBitmap(originalBitmap, analysisResult!!.individualResults, finalOverlay)

                    FileManager.saveImagesToDisk(
                        context = appContext, groupId = group.id, filePrefix = filePrefix,
                        originalBitmap = originalBitmap,
                        overlayBitmap = finalOverlay,
                        grayscaleBitmap = finalGrayscale,
                        lengthBitmap = finalLength,
                        gridBitmap = finalGrid,
                        watermarkText = watermarkText
                    )
                    finalGrid.recycle()
                } else {
                    if (originalUri != null) {
                        FileManager.copyFileFromUriToDisk(appContext, group.id, "${filePrefix}_original.jpg", originalUri)
                    } else {
                        FileManager.saveSingleBitmapToDisk(appContext, group.id, "${filePrefix}_original.jpg", originalBitmap, watermarkText, false)
                    }
                    
                    val overlay = generateImageOnDemand(originalBitmap, 0, setOf("all"))
                    FileManager.saveSingleBitmapToDisk(appContext, group.id, "${filePrefix}_overlay.jpg", overlay, watermarkText, recycleAfter = true)

                    val grayscale = generateImageOnDemand(originalBitmap, 2, setOf("all"))
                    FileManager.saveSingleBitmapToDisk(appContext, group.id, "${filePrefix}_grayscale.jpg", grayscale, watermarkText, recycleAfter = true)

                    val length = generateImageOnDemand(originalBitmap, 3, setOf("all"))
                    FileManager.saveSingleBitmapToDisk(appContext, group.id, "${filePrefix}_length.jpg", length, watermarkText, recycleAfter = true)

                    val tempOverlayForGrid = generateImageOnDemand(originalBitmap, 0, setOf("all"))
                    val grid = DrawingUtil.createTissueGridBitmap(originalBitmap, analysisResult!!.individualResults, tempOverlayForGrid)
                    FileManager.saveSingleBitmapToDisk(appContext, group.id, "${filePrefix}_grid.jpg", grid, watermarkText, recycleAfter = true)
                    tempOverlayForGrid.recycle()
                }

                fun getPct(key: String): Float {
                    val count = filteredPixelCounts[key] ?: (analysisResult?.individualResults?.get(key)?.pixelCount ?: 0)
                    return if (woundPixels > 0) (count.toFloat() / woundPixels) * 100f else 0f
                }

                val dynamicTissueMap = mutableMapOf<String, Float>()
                analysisResult?.individualResults?.keys?.forEach { key ->
                    if (key != "gt_tissue") dynamicTissueMap[key] = getPct(key)
                }

                val dao = WoundDatabase.getDatabase(appContext).woundDao()
                val existingGroup = repository.getGroupById(group.id)
                if (existingGroup == null) dao.insertGroup(group)
                else repository.updateGroup(group.copy(updatedAt = System.currentTimeMillis()))

                val record = AnalysisRecordEntity(
                    groupId = group.id, 
                    filePrefix = filePrefix, 
                    woundArea = realArea.toFloat(), 
                    maxLength = currentMaxLengthCm,
                    tissuePercentages = dynamicTissueMap,
                    reportContent = reportContent
                )
                dao.insertRecord(record)

                saveState.postValue(SaveState.Success(group))
            } catch (e: Throwable) {
                saveState.postValue(SaveState.Error(e.message ?: locContext.getString(R.string.error_save_failed)))
            }
        }
    }

    fun handleManualMark(bitmap: Bitmap, imageX: Float, imageY: Float, colorTolerance: Int, searchAreaSizeIndex: Int, currentStickerDiameter: Float) {
        val locContext = getLocalizedContext()
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val snappedCircle = CvVisionUtil.snapToActualCircle(bitmap, imageX, imageY, colorTolerance, searchAreaSizeIndex)
                val geometricPixelCount = (Math.PI * snappedCircle.radius * snappedCircle.radius).toInt()
                detectedCircles = listOf(snappedCircle.copy(pixelCount = geometricPixelCount))
                referenceCirclePixels = detectedCircles[0].pixelCount
                calibrationFactor = Math.PI.toFloat() * (currentStickerDiameter / 10.0f / 2f).pow(2)
                
                analysisState.postValue(AnalysisState.MarkerConfirmReady) 
            } catch (e: Exception) {
                analysisState.postValue(AnalysisState.Error(locContext.getString(R.string.error_manual_mark_failed)))
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        displayJob?.cancel()
        multiModelHelper?.close()
        overlayBitmap?.recycle(); grayscaleBitmap?.recycle()
        filteredCombinedBitmap?.recycle(); filteredGrayscaleBitmap?.recycle(); filteredLengthBitmap?.recycle()
    }

    data class ProgressData(val current: Int, val total: Int, val text: String)
    data class CameraMarkerData(val x: Float, val y: Float, val r: Float, val c: Int, val w: Int, val h: Int) {
        fun isValid() = x > 0 && y > 0 && r > 0 && w > 0 && h > 0
    }
    
    sealed class AnalysisState {
        object DetectingMarker : AnalysisState()   
        object MarkerConfirmReady : AnalysisState() 
        object Loading : AnalysisState()            
        object RequireManualMark : AnalysisState()  
        data class Success(val result: MultiModelHelper.MultiModelResult) : AnalysisState()
        data class Error(val message: String) : AnalysisState()
    }
    
    sealed class SaveState {
        object Idle : SaveState()
        object Saving : SaveState()
        data class Success(val group: WoundGroupEntity) : SaveState()
        data class Error(val message: String) : SaveState()
    }
}