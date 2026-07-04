package com.example.topics_diabetes

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import org.json.JSONObject
import java.util.UUID

// 表 1：病歷群組
@Entity(tableName = "wound_group")
data class WoundGroupEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val location: String,
    val barcode: String,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "sync_status") val syncStatus: Int = 0 // 為未來雲端同步鋪路
)

// 表 2：單次分析紀錄
@Entity(
    tableName = "analysis_record",
    foreignKeys = [ForeignKey(
        entity = WoundGroupEntity::class,
        parentColumns = ["id"],
        childColumns = ["group_id"],
        onDelete = ForeignKey.CASCADE // 刪除群組時，底下的紀錄會自動刪除
    )]
)
data class AnalysisRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "group_id", index = true) val groupId: String,
    val date: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "file_prefix") val filePrefix: String, // 關聯硬碟裡的照片檔名
    @ColumnInfo(name = "wound_area") val woundArea: Float,
    @ColumnInfo(name = "max_length") val maxLength: Float,
    
    // ★ 核心修改：把原本寫死的 6 個組織欄位全部砍掉，換成這個動態的 Map！
    @ColumnInfo(name = "tissue_percentages") val tissuePercentages: Map<String, Float> = emptyMap(),
    
    @ColumnInfo(name = "report_content") val reportContent: String
)

// ★ 新增：Room 資料庫的型態轉換器 (TypeConverter)
// 讓資料庫可以自動把 Map 變成 JSON 字串存起來，讀取時又自動變回 Map
class MapTypeConverter {
    @TypeConverter
    fun fromString(value: String): Map<String, Float> {
        val map = mutableMapOf<String, Float>()
        try {
            val jsonObject = JSONObject(value)
            val keys = jsonObject.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = jsonObject.getDouble(key).toFloat()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return map
    }

    @TypeConverter
    fun fromMap(map: Map<String, Float>): String {
        val jsonObject = JSONObject()
        try {
            for ((key, value) in map) {
                jsonObject.put(key, value.toDouble())
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return jsonObject.toString()
    }
}