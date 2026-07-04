package com.example.topics_diabetes

import android.content.Context
import android.graphics.Color
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

class ModelManager(private val context: Context) {

    companion object {
        private const val TAG = "ModelManager"
        private const val CONFIG_FILE = "model_config.json"
    }

    data class ModelConfig(
        val id: String,
        val name: String,
        val version: String,
        val fileName: String,
        val enabled: Boolean,
        val color: Int,
        val inputSize: Int,
        val threshold: Float,
        val preprocessing: String,
        val description: String
    )

    private var modelConfigs: List<ModelConfig> = emptyList()

    // ★ 核心修復：從「吃到飽(全部載入)」改成「單點上菜(一次只保留一個)」
    private var activeInterpreterId: String? = null
    private var activeInterpreter: Interpreter? = null

    fun loadModelConfigs(): List<ModelConfig> {
        try {
            val configJson = context.assets.open(CONFIG_FILE)
                .bufferedReader()
                .use { it.readText() }

            val jsonObject = JSONObject(configJson)
            val modelsArray = jsonObject.getJSONArray("models")

            modelConfigs = (0 until modelsArray.length()).map { i ->
                val model = modelsArray.getJSONObject(i)
                ModelConfig(
                    id = model.getString("id"),
                    name = model.getString("name"),
                    version = model.getString("version"),
                    fileName = model.getString("fileName"),
                    enabled = model.getBoolean("enabled"),
                    color = Color.parseColor(model.getString("color")),
                    inputSize = model.getInt("inputSize"),
                    threshold = model.getDouble("threshold").toFloat(),
                    preprocessing = model.optString("preprocessing", "rgb_0_255"),
                    description = model.getString("description")
                )
            }.filter { it.enabled }

            Log.d(TAG, "載入 ${modelConfigs.size} 個啟用的模型配置")
            return modelConfigs
        } catch (e: Exception) {
            Log.e(TAG, "載入模型配置失敗", e)
            return emptyList()
        }
    }

    // ★ 修改：現在初始化只讀取 JSON 設定檔，超級輕量，0 毫秒完成！
    suspend fun initializeModels(): Boolean = withContext(Dispatchers.IO) {
        try {
            val configs = loadModelConfigs()
            Log.d(TAG, "成功讀取 ${configs.size} 個模型設定，準備啟動「隨選即載」模式")
            configs.isNotEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "模型設定讀取失敗", e)
            false
        }
    }

    fun getAvailableModels(): List<ModelConfig> {
        return modelConfigs.filter { it.enabled }
    }

    fun getModelConfig(modelId: String): ModelConfig? {
        return modelConfigs.find { it.id == modelId }
    }

    // ★ 核心修復：隨選即載 (Load on demand) 機制
    fun getInterpreter(modelId: String): Interpreter? {
        // 1. 如果需要的模型已經在大腦裡，直接用！
        if (activeInterpreterId == modelId && activeInterpreter != null) {
            return activeInterpreter
        }

        // 2. 如果大腦裡有「別的模型」，立刻把它關閉並踢出去，清出記憶體！
        if (activeInterpreter != null) {
            Log.d(TAG, "釋放前一個模型資源: $activeInterpreterId")
            activeInterpreter?.close()
            activeInterpreter = null
            activeInterpreterId = null
            // 順手呼叫掃地機器人，強迫 C++ 底層立刻釋放垃圾
            System.gc() 
        }

        // 3. 把我們現在需要的這個新模型載入大腦
        val config = getModelConfig(modelId) ?: return null
        return try {
            Log.d(TAG, "準備載入新模型: ${config.name}")
            val sharedPref = context.getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
            val isLowEndMode = sharedPref.getBoolean("LOW_END_MODE", false)
            val threadCount = if (isLowEndMode) 1 else 4

            val modelBuffer = loadModelFile(config.fileName)
            val options = Interpreter.Options().apply {
                numThreads = threadCount
            }
            
            val newInterpreter = Interpreter(modelBuffer, options)
            
            // 存入單點緩存
            activeInterpreter = newInterpreter
            activeInterpreterId = modelId
            
            Log.d(TAG, "✓ 模型載入成功: ${config.name} v${config.version} (Threads: $threadCount)")
            newInterpreter
        } catch (e: Exception) {
            Log.e(TAG, "✗ 模型載入失敗: ${config.name}", e)
            null
        }
    }

    // 修改：因為改成了隨選即載，所以只要有設定檔就算「準備好了」
    fun isAllModelsReady(): Boolean {
        return modelConfigs.isNotEmpty()
    }

    fun checkModelFiles(): Map<String, Boolean> {
        val configs = loadModelConfigs()
        return configs.associate { config ->
            config.id to try {
                context.assets.open(config.fileName).use { true }
            } catch (e: Exception) {
                false
            }
        }
    }

    private fun loadModelFile(fileName: String): MappedByteBuffer {
        val fileDescriptor = context.assets.openFd(fileName)
        val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
        val fileChannel = inputStream.channel
        val startOffset = fileDescriptor.startOffset
        val declaredLength = fileDescriptor.declaredLength
        return fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength)
    }

    fun close() {
        activeInterpreter?.close()
        activeInterpreter = null
        activeInterpreterId = null
        Log.d(TAG, "所有模型資源已釋放")
    }
}