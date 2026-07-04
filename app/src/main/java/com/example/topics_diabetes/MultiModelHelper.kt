package com.example.topics_diabetes

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MultiModelHelper(private val context: Context) {

    companion object {
        private const val TAG = "MultiModelHelper"
    }

    private var modelManager: ModelManager? = null
    
    @Volatile
    private var isInferencing = false

    suspend fun initializeModels(): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                modelManager = ModelManager(context)
                val success = modelManager?.initializeModels() ?: false

                if (success) {
                    Log.d(TAG, "多模型系統初始化成功")
                } else {
                    Log.e(TAG, "多模型系統初始化失敗")
                }
                success
            } catch (e: Exception) {
                Log.e(TAG, "初始化異常", e)
                e.printStackTrace()
                false
            }
        }
    }

    suspend fun runMultiModelInferenceWithProgress(
        inputBitmap: Bitmap,
        onProgress: (current: Int, total: Int, modelName: String) -> Unit
    ): MultiModelResult? {
        isInferencing = true 
        try {
            return withContext(Dispatchers.IO) {
                val manager = modelManager
                if (manager == null || !manager.isAllModelsReady()) {
                    Log.e(TAG, "模型未就緒")
                    return@withContext null
                }

                try {
                    Log.d(TAG, "=== 開始多模型推論 ===")
                    val startTime = System.currentTimeMillis()
                    val models = manager.getAvailableModels()
                    val individualResults = mutableMapOf<String, TissueResult>()
                    
                    var woundMask: FloatArray? = null

                    // 步驟 1: 先執行 GT 模型（傷口範圍檢測）
                    val gtModel = models.find { it.id == "gt_tissue" }
                    if (gtModel != null) {
                        onProgress(1, models.size, gtModel.name)
                        val interpreter = manager.getInterpreter(gtModel.id)
                        if (interpreter != null) {
                            val inputBuffer = when (gtModel.preprocessing) {
                                "resnet50", "bgr_mean" -> convertBitmapToByteBufferResNet50(inputBitmap, gtModel.inputSize)
                                else -> convertBitmapToByteBufferGT(inputBitmap, gtModel.inputSize)
                            }

                            val outputShape = interpreter.getOutputTensor(0).shape()
                            val outputBuffer = ByteBuffer.allocateDirect(outputShape.fold(1) { acc, dim -> acc * dim } * 4)
                            outputBuffer.order(ByteOrder.nativeOrder())

                            interpreter.run(inputBuffer, outputBuffer)

                            outputBuffer.rewind()
                            val outputData = FloatArray(outputBuffer.capacity() / 4)
                            outputBuffer.asFloatBuffer().get(outputData)

                            woundMask = outputData
                            val statistics = calculateStatistics(outputData, gtModel.threshold)

                            individualResults[gtModel.id] = TissueResult(
                                modelId = gtModel.id,
                                modelName = gtModel.name,
                                color = gtModel.color,
                                pixelCount = statistics.positivePixels,
                                percentage = statistics.positiveRatio * 100,
                                averageValue = statistics.averageValue,
                                outputData = outputData,
                                outputShape = outputShape
                            )
                            
                            // ★ 記憶體防護：只釋放 Native 緩衝區指標，移除會卡頓的 GC
                            inputBuffer.clear()
                            outputBuffer.clear()
                        }
                    }

                    // 步驟 2: 執行其他組織分類模型（限制在傷口範圍內）
                    val otherModels = models.filter { it.id != "gt_tissue" }
                    for ((index, modelConfig) in otherModels.withIndex()) {
                        val current = index + 2
                        onProgress(current, models.size, modelConfig.name)

                        val interpreter = manager.getInterpreter(modelConfig.id) ?: continue

                        val inputBuffer = when (modelConfig.preprocessing) {
                            "resnet50", "bgr_mean" -> convertBitmapToByteBufferResNet50(inputBitmap, modelConfig.inputSize)
                            else -> convertBitmapToByteBufferGT(inputBitmap, modelConfig.inputSize)
                        }

                        val outputShape = interpreter.getOutputTensor(0).shape()
                        val outputBuffer = ByteBuffer.allocateDirect(outputShape.fold(1) { acc, dim -> acc * dim } * 4)
                        outputBuffer.order(ByteOrder.nativeOrder())

                        interpreter.run(inputBuffer, outputBuffer)

                        outputBuffer.rewind()
                        val outputData = FloatArray(outputBuffer.capacity() / 4)
                        outputBuffer.asFloatBuffer().get(outputData)

                        val filteredData = if (woundMask != null) applyWoundMask(outputData, woundMask, modelConfig.threshold) else outputData
                        val statistics = calculateStatistics(filteredData, modelConfig.threshold)

                        individualResults[modelConfig.id] = TissueResult(
                            modelId = modelConfig.id,
                            modelName = modelConfig.name,
                            color = modelConfig.color,
                            pixelCount = statistics.positivePixels,
                            percentage = statistics.positiveRatio * 100,
                            averageValue = statistics.averageValue,
                            outputData = filteredData,
                            outputShape = outputShape
                        )

                        // ★ 記憶體防護：只釋放 Native 緩衝區指標，移除會卡頓的 GC
                        inputBuffer.clear()
                        outputBuffer.clear()
                    }

                    val processingTime = System.currentTimeMillis() - startTime
                    val totalPixels = inputBitmap.width * inputBitmap.height
                    
                    val overallStats = OverallStatistics(
                        totalPixels = totalPixels,
                        tissueBreakdown = individualResults.mapValues { it.value.pixelCount }
                    )

                    Log.d(TAG, "=== 多模型推論完成 ===")
                    Log.d(TAG, "總耗時: ${processingTime}ms")

                    // 🌟 終極防護：等 7 個模型全部安全飆完後，再來一次溫和的大掃除！
                    // 保證畫面絕不卡頓，而且記憶體依然乾乾淨淨！
                    System.gc()

                    MultiModelResult(
                        individualResults = individualResults,
                        processingTime = processingTime,
                        overallStats
                    )

                } catch (e: Exception) {
                    Log.e(TAG, "多模型推論失敗", e)
                    e.printStackTrace()
                    null
                }
            }
        } finally {
            isInferencing = false 
        }
    }

    suspend fun runMultiModelInference(inputBitmap: Bitmap): MultiModelResult? {
        return runMultiModelInferenceWithProgress(inputBitmap) { _, _, _ -> }
    }

    private fun convertBitmapToByteBufferGT(bitmap: Bitmap, inputSize: Int): ByteBuffer {
        val resizedBitmap = if (bitmap.width != inputSize || bitmap.height != inputSize) {
            Bitmap.createScaledBitmap(bitmap, inputSize, inputSize, true)
        } else {
            bitmap
        }
        val byteBuffer = ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3)
        byteBuffer.order(ByteOrder.nativeOrder())
        val intValues = IntArray(inputSize * inputSize)
        resizedBitmap.getPixels(intValues, 0, resizedBitmap.width, 0, 0, resizedBitmap.width, resizedBitmap.height)
        for (pixelValue in intValues) {
            byteBuffer.putFloat(((pixelValue shr 16) and 0xFF).toFloat())
            byteBuffer.putFloat(((pixelValue shr 8) and 0xFF).toFloat())
            byteBuffer.putFloat((pixelValue and 0xFF).toFloat())
        }
        
        // ★ 核心防護：補上漏掉的銷毀，如果生出了縮小版新圖，用完立刻殺掉！
        if (resizedBitmap != bitmap) {
            resizedBitmap.recycle()
        }
        
        return byteBuffer
    }

    private fun convertBitmapToByteBufferResNet50(bitmap: Bitmap, inputSize: Int): ByteBuffer {
        val resizedBitmap = if (bitmap.width != inputSize || bitmap.height != inputSize) {
            Bitmap.createScaledBitmap(bitmap, inputSize, inputSize, true)
        } else {
            bitmap
        }
        val byteBuffer = ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3)
        byteBuffer.order(ByteOrder.nativeOrder())
        val intValues = IntArray(inputSize * inputSize)
        resizedBitmap.getPixels(intValues, 0, resizedBitmap.width, 0, 0, resizedBitmap.width, resizedBitmap.height)
        val MEAN_R = 123.68f; val MEAN_G = 116.779f; val MEAN_B = 103.939f
        for (pixelValue in intValues) {
            byteBuffer.putFloat((pixelValue and 0xFF).toFloat() - MEAN_B) 
            byteBuffer.putFloat(((pixelValue shr 8) and 0xFF).toFloat() - MEAN_G) 
            byteBuffer.putFloat(((pixelValue shr 16) and 0xFF).toFloat() - MEAN_R) 
        }
        
        // ★ 核心防護：補上漏掉的銷毀，如果生出了縮小版新圖，用完立刻殺掉！
        if (resizedBitmap != bitmap) {
            resizedBitmap.recycle()
        }
        
        return byteBuffer
    }

    private fun applyWoundMask(modelOutput: FloatArray, woundMask: FloatArray, threshold: Float): FloatArray {
        if (modelOutput.size != woundMask.size) return modelOutput
        val minValue = woundMask.minOrNull() ?: 0f
        val maxValue = woundMask.maxOrNull() ?: 1f
        val valueRange = maxValue - minValue
        val filteredOutput = FloatArray(modelOutput.size)

        for (i in modelOutput.indices) {
            val normalizedGT = if (valueRange > 0) (woundMask[i] - minValue) / valueRange else 0f
            filteredOutput[i] = if (normalizedGT > threshold) modelOutput[i] else 0f 
        }
        return filteredOutput
    }

    private fun calculateStatistics(outputData: FloatArray, threshold: Float): Statistics {
        val totalPixels = outputData.size
        var sum = 0f; var min = Float.MAX_VALUE; var max = Float.MIN_VALUE
        for (value in outputData) {
            sum += value
            min = minOf(min, value)
            max = maxOf(max, value)
        }
        var positivePixels = 0
        if (max > min) {
            for (value in outputData) {
                if ((value - min) / (max - min) > threshold) positivePixels++
            }
        }
        return Statistics(sum / totalPixels, min, max, positivePixels, totalPixels, positivePixels.toFloat() / totalPixels)
    }

    fun isModelsReady(): Boolean = modelManager?.isAllModelsReady() ?: false

    fun close() {
        if (isInferencing) {
            Log.w(TAG, "推論進行中，延遲釋放模型資源以避免 Native Crash")
            CoroutineScope(Dispatchers.IO).launch {
                while (isInferencing) {
                    delay(50)
                }
                modelManager?.close()
                modelManager = null
                Log.d(TAG, "延遲釋放完成")
            }
        } else {
            modelManager?.close()
            modelManager = null
        }
    }

    data class MultiModelResult(
        val individualResults: Map<String, TissueResult>,
        val processingTime: Long,
        val overallStatistics: OverallStatistics
    )

    data class TissueResult(
        val modelId: String,
        val modelName: String,
        val color: Int,
        val pixelCount: Int,
        val percentage: Float,
        val averageValue: Float,
        val outputData: FloatArray,
        val outputShape: IntArray
    )

    data class OverallStatistics(
        val totalPixels: Int,
        val tissueBreakdown: Map<String, Int>
    )

    private data class Statistics(
        val averageValue: Float, val minValue: Float, val maxValue: Float,
        val positivePixels: Int, val totalPixels: Int, val positiveRatio: Float
    )
}