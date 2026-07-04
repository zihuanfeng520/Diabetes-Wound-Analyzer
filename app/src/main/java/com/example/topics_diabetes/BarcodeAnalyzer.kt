package com.example.topics_diabetes

import android.annotation.SuppressLint
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage

/**
 * 使用 ML Kit 解析影像中的 Barcode/QR Code
 */
class BarcodeAnalyzer(private val onBarcodeDetected: (String) -> Unit) : ImageAnalysis.Analyzer {

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage != null) {
            // 將 CameraX 的 ImageProxy 轉換為 ML Kit 的 InputImage
            val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            
            // 取得 BarcodeScanner 實例 (預設支援所有條碼格式)
            val scanner = BarcodeScanning.getClient()

            scanner.process(image)
                .addOnSuccessListener { barcodes ->
                    // 遍歷偵測到的條碼
                    for (barcode in barcodes) {
                        barcode.rawValue?.let { code ->
                            // 只要偵測到一個有效的條碼，就回傳並結束
                            if (code.isNotEmpty()) {
                                onBarcodeDetected(code)
                                return@addOnSuccessListener
                            }
                        }
                    }
                }
                .addOnFailureListener {
                    // 辨識失敗時的處理 (通常忽略，繼續下一幀)
                }
                .addOnCompleteListener {
                    // 務必關閉 imageProxy，否則相機畫面會卡住
                    imageProxy.close()
                }
        } else {
            imageProxy.close()
        }
    }
}