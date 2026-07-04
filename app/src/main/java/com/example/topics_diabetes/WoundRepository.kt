package com.example.topics_diabetes

class WoundRepository(private val woundDao: WoundDao) {
    
    suspend fun getGroupById(groupId: String): WoundGroupEntity? {
        return woundDao.getGroupById(groupId)
    }

    suspend fun getRecordsByGroupId(groupId: String): List<AnalysisRecordEntity> {
        return woundDao.getRecordsByGroupId(groupId)
    }

    suspend fun updateGroup(group: WoundGroupEntity) {
        woundDao.updateGroup(group)
    }

    suspend fun deleteGroupById(groupId: String) {
        woundDao.deleteGroupById(groupId)
    }

    suspend fun deleteRecordById(recordId: String) {
        woundDao.deleteRecordById(recordId)
    }
}