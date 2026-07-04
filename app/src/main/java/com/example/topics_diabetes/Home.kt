package com.example.topics_diabetes

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.cardview.widget.CardView

class Home : BaseActivity() {

    // 接收掃描結果的 Launcher
    private val scanBarcodeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val barcode = result.data?.getStringExtra("SCANNED_BARCODE")
            if (!barcode.isNullOrEmpty()) {
                // 掃描成功，直接進入相機
                handleScannedBarcode(barcode)
            } else {
                // ★ 這裡已替換為多國語言資源
                Toast.makeText(this, getString(R.string.home_scan_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        setupUI()
        
        // 檢查是否需要自動開啟掃描 (從 AnalysisActivity "拍攝下個病患" 跳轉回來)
        if (intent.getBooleanExtra("AUTO_OPEN_SCAN", false)) {
            val intent = Intent(this, BarcodeScanActivity::class.java)
            scanBarcodeLauncher.launch(intent)
        }
    }
    
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("AUTO_OPEN_SCAN", false)) {
            val scanIntent = Intent(this, BarcodeScanActivity::class.java)
            scanBarcodeLauncher.launch(scanIntent)
        }
    }

    private fun setupUI() {
        // 設定點擊監聽器
        val cardCamera = findViewById<CardView>(R.id.cardCamera)
        val cardHistory = findViewById<CardView>(R.id.cardHistory)
        val cardWoundManagement = findViewById<CardView>(R.id.cardWoundManagement)
        val cardSettings = findViewById<CardView>(R.id.cardSettings)
        
        // 點擊拍照識別 -> 直接跳轉掃描 Barcode
        cardCamera.setOnClickListener {
            val intent = Intent(this, BarcodeScanActivity::class.java)
            scanBarcodeLauncher.launch(intent)
        }

        cardHistory.setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }

        cardWoundManagement.setOnClickListener {
            startActivity(Intent(this, HistoryAnalysisActivity::class.java))
        }

        cardSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    /**
     * 處理取得的 Barcode
     */
    private fun handleScannedBarcode(barcode: String) {
        openCameraForPatient(barcode)
    }

    private fun openCameraForPatient(barcode: String) {
        val intent = Intent(this, CameraActivity::class.java).apply {
            putExtra("EXTRA_BARCODE", barcode)
        }
        startActivity(intent)
    }
}