package com.example.topics_diabetes

import android.graphics.Point
import java.util.LinkedList

object WoundMathUtil {
    
    // 裝載最大長度運算結果的資料類別
    data class MaxLengthResult(val maxLengthPixels: Float, val p1: Point?, val p2: Point?)

    // 1. BFS 演算法：找出最靠近中央的「主傷口區塊」 (已加入防雜訊與重心鎖定)
    // ★ 修改：加入 threshold (門檻值) 與 minNoiseRatio (雜訊過濾比例) 參數，消滅魔術數字
    fun findMainWoundComponent(
        outData: FloatArray, 
        width: Int, 
        height: Int, 
        threshold: Float = 0.5f,       // ★ 開放門檻值，供外部傳入 JSON 的數值
        minNoiseRatio: Float = 0.001f  // ★ 開放雜訊比例，未來若要微調也能傳入
    ): List<Int> {
        val visited = BooleanArray(width * height)
        val components = mutableListOf<List<Int>>()
        
        // 掃描全圖，把所有相連的傷口區塊找出來
        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * width + x
                // ★ 判斷條件改用動態的 threshold
                if (outData[idx] > threshold && !visited[idx]) {
                    val comp = mutableListOf<Int>()
                    val queue = LinkedList<Int>()
                    queue.add(idx)
                    visited[idx] = true
                    while(queue.isNotEmpty()) {
                        val curr = queue.poll()
                        comp.add(curr)
                        val cx = curr % width
                        val cy = curr / width
                        for(dy in -1..1) {
                            for(dx in -1..1) {
                                if(dx == 0 && dy == 0) continue
                                val nx = cx + dx
                                val ny = cy + dy
                                if(nx in 0 until width && ny in 0 until height) {
                                    val nIdx = ny * width + nx
                                    // ★ 判斷條件改用動態的 threshold
                                    if (outData[nIdx] > threshold && !visited[nIdx]) {
                                        visited[nIdx] = true
                                        queue.add(nIdx)
                                    }
                                }
                            }
                        }
                    }
                    components.add(comp)
                }
            }
        }

        if (components.isEmpty()) return emptyList()

        // 核心修改：找出最靠近「畫面正中心」的區塊，並忽略太小的雜訊
        val imageCenterX = width / 2.0f
        val imageCenterY = height / 2.0f
        
        // ★ 改用傳入的 minNoiseRatio 來計算最小有效像素
        val minValidPixels = (width * height * minNoiseRatio).toInt() 
        
        // 先過濾掉太小的雜訊
        val validComponents = components.filter { it.size >= minValidPixels }
        
        // 如果過濾後沒東西了 (代表傷口都很小)，就退回用原本的全部區塊來找
        val targetComponents = if (validComponents.isNotEmpty()) validComponents else components

        var bestComponent: List<Int>? = null
        var minDistanceSq = Float.MAX_VALUE

        for (comp in targetComponents) {
            // 算出這個區塊的「幾何重心 (Centroid)」
            var sumX = 0L
            var sumY = 0L
            for (idx in comp) {
                sumX += (idx % width)
                sumY += (idx / width)
            }
            val centroidX = sumX.toFloat() / comp.size
            val centroidY = sumY.toFloat() / comp.size

            // 計算重心到畫面正中心的距離平方 (勾股定理：a^2 + b^2 = c^2)
            val dx = centroidX - imageCenterX
            val dy = centroidY - imageCenterY
            val distSq = dx * dx + dy * dy

            // 尋找距離中心最近的區塊
            if (distSq < minDistanceSq) {
                minDistanceSq = distSq
                bestComponent = comp
            }
        }

        return bestComponent ?: emptyList()
    }

    // 2. 計算邊緣點的最大距離
    fun calculateMaxLength(bestComp: List<Int>, width: Int, height: Int): MaxLengthResult {
        if (bestComp.isEmpty()) return MaxLengthResult(0f, null, null)
        
        val borderPoints = mutableListOf<Point>()
        val compSet = bestComp.toSet()
        for (idx in bestComp) {
            val cx = idx % width
            val cy = idx / width
            var isBorder = false
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = cx + dx
                    val ny = cy + dy
                    if (nx !in 0 until width || ny !in 0 until height) {
                        isBorder = true
                    } else {
                        if (!compSet.contains(ny * width + nx)) isBorder = true
                    }
                }
            }
            if (isBorder) borderPoints.add(Point(cx, cy))
        }
        
        var maxDistSq = 0.0
        var maxP1: Point? = null
        var maxP2: Point? = null
        
        for (i in 0 until borderPoints.size) {
            val p1 = borderPoints[i]
            for (j in i + 1 until borderPoints.size) {
                val p2 = borderPoints[j]
                val dx = (p1.x - p2.x).toDouble()
                val dy = (p1.y - p2.y).toDouble()
                val distSq = dx * dx + dy * dy
                if (distSq > maxDistSq) {
                    maxDistSq = distSq
                    maxP1 = p1
                    maxP2 = p2
                }
            }
        }
        
        return MaxLengthResult(Math.sqrt(maxDistSq).toFloat(), maxP1, maxP2)
    }
}