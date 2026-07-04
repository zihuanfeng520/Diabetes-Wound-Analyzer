package com.example.topics_diabetes

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap // ★ 補回這個被誤刪的 import
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraActivity : BaseActivity() {
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var viewFinder: PreviewView
    private lateinit var captureButton: Button
    private lateinit var analyzeButton: Button
    private lateinit var previewImageView: ImageView
    private lateinit var groupInfoTextView: TextView
    private lateinit var backButton: Button

    private var detectionStatusButton: Button? = null
    private var detectionOverlay: ImageView? = null

    private var tempImageUri: Uri? = null
    private var isGreenCircleDetected = false

    private var lastDetectedCircle: CircleCandidate? = null
    private var capturedCircle: CircleCandidate? = null
    
    private var previewWidth: Int = 0
    private var previewHeight: Int = 0
    private var capturedPreviewWidth: Int = 0
    private var capturedPreviewHeight: Int = 0

    private var groupId: String? = null
    private var groupName: String? = null
    private var currentBarcode: String? = null 

    private var isReturningFromAnalysis = false
    private var isDetectionPaused = false

    private var colorToleranceLevel: Int = 3

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera)

        groupId = intent.getStringExtra("EXTRA_GROUP_ID")
        groupName = intent.getStringExtra("EXTRA_GROUP_NAME")
        currentBarcode = intent.getStringExtra("EXTRA_BARCODE")

        initializeViews()
        setupGroupInfo()
        setupBackPressedHandler()

        loadSettings() 

        updateDetectionStatusUI(false, getString(R.string.camera_starting))

        if (allPermissionsGranted()) startCamera()
        else ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS)

        setupButtonListeners()
        cameraExecutor = Executors.newSingleThreadExecutor()
    }

    override fun onResume() {
        super.onResume()
        loadSettings() 
        if (isReturningFromAnalysis) {
            resetCameraView()
            isReturningFromAnalysis = false
        }
    }

    private fun loadSettings() {
        val sharedPref = getSharedPreferences("AppPrefs", Context.MODE_PRIVATE)
        colorToleranceLevel = sharedPref.getInt("COLOR_TOLERANCE", 3)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("RESET_TO_CAMERA", false)) resetCameraView()
        
        val newGroupId = intent.getStringExtra("EXTRA_GROUP_ID")
        val newGroupName = intent.getStringExtra("EXTRA_GROUP_NAME")
        val newBarcode = intent.getStringExtra("EXTRA_BARCODE")
        
        if (newGroupId != null) { groupId = newGroupId; groupName = newGroupName }
        if (newBarcode != null) currentBarcode = newBarcode
        setupGroupInfo()
    }

    private fun initializeViews() {
        viewFinder = findViewById(R.id.viewFinder)
        captureButton = findViewById(R.id.camera_capture_button)
        analyzeButton = findViewById(R.id.analyze_button)
        previewImageView = findViewById(R.id.preview_image_view)
        groupInfoTextView = findViewById(R.id.group_info_text)
        backButton = findViewById(R.id.back_button)
        backButton.setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        try {
            detectionStatusButton = findViewById(R.id.detection_status_text)
            detectionOverlay = findViewById(R.id.detection_overlay)
        } catch (e: Exception) { Log.e(TAG, "Cannot find detection related views") }

        previewImageView.visibility = View.GONE
        captureButton.isEnabled = false
        analyzeButton.isEnabled = false
    }

    private fun setupGroupInfo() {
        if (!currentBarcode.isNullOrEmpty()) {
            groupInfoTextView.text = getString(R.string.detail_record_barcode, currentBarcode)
            groupInfoTextView.visibility = View.VISIBLE
        } else if (!groupName.isNullOrEmpty()) {
            groupInfoTextView.text = getString(R.string.detail_record_barcode, groupName)
            groupInfoTextView.visibility = View.VISIBLE
        } else {
            groupInfoTextView.visibility = View.GONE
        }
    }

    private fun setupBackPressedHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (previewImageView.visibility == View.VISIBLE) resetCameraView()
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })
    }

    private fun setupButtonListeners() {
        captureButton.setOnClickListener { takePhoto() }
        analyzeButton.setOnClickListener { analyzePhoto() }
    }

    private fun updateDetectionStatusUI(detected: Boolean, customMessage: String? = null, confidence: Float = 1f) {
        isGreenCircleDetected = detected
        runOnUiThread {
            detectionStatusButton?.let { statusButton ->
                val baseMessage = customMessage ?: if (detected) getString(R.string.camera_detected) else getString(R.string.camera_not_detected)
                val message = if (detected && confidence < 1f && customMessage == null) "$baseMessage (${(confidence * 100).toInt()}%)" else baseMessage
                statusButton.text = message
                
                when {
                    detected -> {
                        statusButton.isEnabled = true
                        statusButton.setBackgroundResource(R.drawable.detection_status_button_background)
                        statusButton.setTextColor(Color.WHITE)
                    }
                    else -> {
                        statusButton.isEnabled = false
                        statusButton.setBackgroundResource(R.drawable.detection_status_button_background_warning)
                        statusButton.setTextColor(Color.WHITE)
                    }
                }
                captureButton.isEnabled = true
            } ?: run { captureButton.isEnabled = true }
        }
    }

   private fun takePhoto() {
        val imageCapture = imageCapture ?: return
        isDetectionPaused = true 
        capturedCircle = lastDetectedCircle
        capturedPreviewWidth = previewWidth
        capturedPreviewHeight = previewHeight

        val name = SimpleDateFormat(FILENAME_FORMAT, Locale.US).format(System.currentTimeMillis())
        val tempFile = File(cacheDir, "$name.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()

        updateDetectionStatusUI(false, getString(R.string.camera_taking_photo))

        imageCapture.takePicture(
            outputOptions, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onError(exc: ImageCaptureException) {
                    isDetectionPaused = false 
                    updateDetectionStatusUI(false, getString(R.string.camera_photo_failed))
                }
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    showImagePreview(tempFile)
                }
            }
        )
    }

    private fun showImagePreview(imageFile: File) {
        var originalBitmap = BitmapFactory.decodeFile(imageFile.absolutePath)
        originalBitmap = ImageUtil.handleImageRotation(imageFile, originalBitmap)

        var displayBitmap = originalBitmap

        if (capturedCircle != null && capturedPreviewWidth > 0 && capturedPreviewHeight > 0) {
            val scaleX = originalBitmap.width.toFloat() / capturedPreviewWidth
            val scaleY = originalBitmap.height.toFloat() / capturedPreviewHeight
            val roughCenterX = capturedCircle!!.centerX * scaleX
            val roughCenterY = capturedCircle!!.centerY * scaleY
            val roughRadius = capturedCircle!!.radius * ((scaleX + scaleY) / 2f)

            val refinedCircle = CvVisionUtil.refineCirclePosition(originalBitmap, roughCenterX, roughCenterY, roughRadius, colorToleranceLevel)
            
            val finalCircle = refinedCircle ?: CircleInfo(roughCenterX, roughCenterY, roughRadius, 1f, 0, 1f)
            
            capturedPreviewWidth = originalBitmap.width
            capturedPreviewHeight = originalBitmap.height

            displayBitmap = DrawingUtil.drawCameraPreviewMarker(originalBitmap, finalCircle, getString(R.string.camera_green_marker))
            
            capturedCircle = CircleCandidate(finalCircle.centerX, finalCircle.centerY, finalCircle.radius, finalCircle.circularity, finalCircle.pixelCount, finalCircle.score, 1f)
        }

        previewImageView.setImageBitmap(displayBitmap)
        viewFinder.visibility = View.GONE
        previewImageView.visibility = View.VISIBLE
        detectionOverlay?.visibility = View.GONE

        updateDetectionStatusUI(false, if (capturedCircle != null) getString(R.string.camera_preview_with_marker) else getString(R.string.camera_preview))

        tempImageUri = Uri.fromFile(imageFile)
        captureButton.isEnabled = false
        analyzeButton.isEnabled = true
        analyzeButton.tag = tempImageUri

        AlertDialog.Builder(this)
            .setTitle(R.string.camera_photo_preview_title)
            .setMessage(R.string.camera_photo_preview_message)
            .setPositiveButton(R.string.use) { _, _ ->
                saveImageToAppDirectory(imageFile)
                captureButton.isEnabled = true
                analyzeButton.isEnabled = true
                updateDetectionStatusUI(false, getString(R.string.camera_photo_saved))
            }
            .setNegativeButton(R.string.retake) { _, _ -> resetCameraView() }
            .setCancelable(false)
            .show()
    }

    private fun saveImageToAppDirectory(tempFile: File) {
        val isAutoSaveEnabled = getSharedPreferences("AppPrefs", Context.MODE_PRIVATE).getBoolean("AUTO_SAVE_TO_GALLERY", false)
        val originalBitmap = BitmapFactory.decodeFile(tempFile.absolutePath)
        val rotatedBitmap = ImageUtil.handleImageRotation(tempFile, originalBitmap)

        lifecycleScope.launch(Dispatchers.Main) {
            val destFile = FileManager.saveCameraPhoto(this@CameraActivity, rotatedBitmap, groupId, currentBarcode, isAutoSaveEnabled)
            
            if (rotatedBitmap != originalBitmap) rotatedBitmap.recycle()
            originalBitmap.recycle()

            if (destFile != null) {
                analyzeButton.tag = Uri.fromFile(destFile)
                Toast.makeText(baseContext, getString(R.string.camera_photo_saved_short), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(baseContext, getString(R.string.camera_save_failed, "File error"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun resetCameraView() {
        isDetectionPaused = false 
        viewFinder.visibility = View.VISIBLE
        previewImageView.visibility = View.GONE
        detectionOverlay?.visibility = View.VISIBLE
        updateDetectionStatusUI(isGreenCircleDetected)
        analyzeButton.isEnabled = false
    }

    private fun analyzePhoto() {
        val imageUri = analyzeButton.tag as? Uri ?: return
        val intent = Intent(this, AnalysisActivity::class.java).apply {
            putExtra(EXTRA_IMAGE_URI, imageUri.toString())
            if (groupId != null) putExtra("EXTRA_GROUP_ID", groupId)
            if (groupName != null) putExtra("EXTRA_GROUP_NAME", groupName)
            if (currentBarcode != null) putExtra("EXTRA_BARCODE", currentBarcode)
            capturedCircle?.let { circle ->
                putExtra("EXTRA_CIRCLE_CENTER_X", circle.centerX)
                putExtra("EXTRA_CIRCLE_CENTER_Y", circle.centerY)
                putExtra("EXTRA_CIRCLE_RADIUS", circle.radius)
                putExtra("EXTRA_CIRCLE_PIXEL_COUNT", circle.pixelCount)
                putExtra("EXTRA_PREVIEW_WIDTH", capturedPreviewWidth)
                putExtra("EXTRA_PREVIEW_HEIGHT", capturedPreviewHeight)
            }
        }
        startActivity(intent)
        isReturningFromAnalysis = true 
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .build().also { it.setSurfaceProvider(viewFinder.surfaceProvider) }

            imageCapture = ImageCapture.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .build()

            val useCasesList = mutableListOf<androidx.camera.core.UseCase>(preview, imageCapture!!)

            if (detectionStatusButton != null && detectionOverlay != null) {
                val imageAnalyzer = ImageAnalysis.Builder()
                    .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also {
                        it.setAnalyzer(cameraExecutor, EnhancedGreenCircleAnalyzer(context = this@CameraActivity, colorToleranceLevel = colorToleranceLevel, listener = { result ->
                            if (isDetectionPaused) return@EnhancedGreenCircleAnalyzer 
                            
                            previewWidth = result.imageWidth
                            previewHeight = result.imageHeight
                            
                            if (result.detected && result.circles.isNotEmpty()) lastDetectedCircle = result.circles.first()
                            updateDetectionStatusUI(result.detected, result.message, result.confidence)
                            updateDetectionOverlay(result.areas)
                        }))
                    }
                useCasesList.add(imageAnalyzer)
                updateDetectionStatusUI(false, getString(R.string.camera_detecting))
            } else {
                updateDetectionStatusUI(true, getString(R.string.camera_ready))
            }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, *useCasesList.toTypedArray())
            } catch(exc: Exception) {}
        }, ContextCompat.getMainExecutor(this))
    }

    private fun updateDetectionOverlay(detectedAreas: List<RectF>) {
        detectionOverlay?.let { overlay ->
            runOnUiThread {
                if (overlay.width == 0 || overlay.height == 0 || previewWidth == 0 || previewHeight == 0) return@runOnUiThread
                val bitmap = Bitmap.createBitmap(previewWidth, previewHeight, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                
                val crossPaint = Paint().apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 6f; isAntiAlias = true; setShadowLayer(4f, 2f, 2f, Color.BLACK) }
                val centerX = previewWidth / 2f
                val centerY = previewHeight / 2f
                val crossLength = 40f
                canvas.drawLine(centerX - crossLength, centerY, centerX + crossLength, centerY, crossPaint)
                canvas.drawLine(centerX, centerY - crossLength, centerX, centerY + crossLength, crossPaint)

                val strokePaint = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 5f; isAntiAlias = true }
                val fillPaint = Paint().apply { color = Color.argb(20, 0, 255, 0); style = Paint.Style.FILL }
                val textPaint = Paint().apply { color = Color.GREEN; textSize = 50f; isAntiAlias = true; isFakeBoldText = true; setShadowLayer(6f, 3f, 3f, Color.BLACK) }

                for ((index, area) in detectedAreas.withIndex()) {
                    val scaledRect = RectF(area.left * previewWidth, area.top * previewHeight, area.right * previewWidth, area.bottom * previewHeight)
                    canvas.drawRect(scaledRect, fillPaint)
                    canvas.drawRect(scaledRect, strokePaint)
                    canvas.drawText("✓ ${index + 1}", scaledRect.left + 20, scaledRect.top + 100, textPaint)
                }
                overlay.setImageBitmap(bitmap)
            }
        }
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all { ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) startCamera() else { Toast.makeText(this, getString(R.string.toast_missing_permissions), Toast.LENGTH_SHORT).show(); finish() }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    companion object {
        private const val TAG = "CameraActivity"
        private const val FILENAME_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS"
        private const val REQUEST_CODE_PERMISSIONS = 10
        const val EXTRA_IMAGE_URI = "extra_image_uri"
        private const val APP_DIRECTORY = "DiabetesPhotos"
        private val REQUIRED_PERMISSIONS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.READ_EXTERNAL_STORAGE)
        } else {
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}