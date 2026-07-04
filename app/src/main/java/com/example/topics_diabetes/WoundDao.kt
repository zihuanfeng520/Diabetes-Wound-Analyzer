package com.example.topics_diabetes

import androidx.room.*

@Dao
interface WoundDao {
    // ---- 群組操作 ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: WoundGroupEntity)

    @Update
    suspend fun updateGroup(group: WoundGroupEntity)

    @Query("DELETE FROM wound_group WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: String)

    // ★ 新增：取得單一病患群組資料
    @Query("SELECT * FROM wound_group WHERE id = :groupId LIMIT 1")
    suspend fun getGroupById(groupId: String): WoundGroupEntity?

    // 取得所有群組，並自動計算每個群組底下有幾張照片
    @Query("SELECT g.*, (SELECT COUNT(id) FROM analysis_record WHERE group_id = g.id) as recordCount FROM wound_group g ORDER BY g.updated_at DESC")
    suspend fun getGroupsWithRecordCount(): List<WoundGroupWithCount>

    // ---- 紀錄操作 ----
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: AnalysisRecordEntity)

    @Query("SELECT * FROM analysis_record WHERE group_id = :groupId ORDER BY date DESC")
    suspend fun getRecordsByGroupId(groupId: String): List<AnalysisRecordEntity>
    
    @Query("DELETE FROM analysis_record WHERE id = :recordId")
    suspend fun deleteRecordById(recordId: String)
}

// 輔助資料結構：用來裝載群組與其數量
data class WoundGroupWithCount(
    @Embedded val group: WoundGroupEntity,
    val recordCount: Int
)