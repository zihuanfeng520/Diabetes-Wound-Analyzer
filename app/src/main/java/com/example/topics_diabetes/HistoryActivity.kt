package com.example.topics_diabetes

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.GridView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import android.graphics.Color
import android.content.res.ColorStateList

class HistoryActivity : BaseActivity(), ImageAdapter.OnImageInteractionListener {

    private lateinit var selectFromGalleryButton: Button
    private lateinit var deleteButton: Button
    private lateinit var backButton: Button 
    private lateinit var historyGridView: GridView
    private lateinit var emptyTextView: TextView
    private var imageFiles: Array<File> = emptyArray()
    private var isDeleteMode = false
    private lateinit var imageAdapter: ImageAdapter
    
    private val selectedFiles = mutableSetOf<File>()

    private val pickImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data
            val selectedImageUri = data?.data
            if (selectedImageUri != null) {
                showImageConfirmationDialog(selectedImageUri)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        selectFromGalleryButton = findViewById(R.id.select_from_gallery_button)
        deleteButton = findViewById(R.id.delete_button) 
        backButton = findViewById(R.id.back_button) 
        historyGridView = findViewById(R.id.history_grid_view)
        emptyTextView = findViewById(R.id.empty_text_view)

        // ★ 加入字體自動縮放魔法，防止英文太長把按鈕撐變形
        selectFromGalleryButton.apply {
            maxLines = 1
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeWithDefaults(this, androidx.core.widget.TextViewCompat.AUTO_SIZE_TEXT_TYPE_UNIFORM)
            setOnClickListener { openGallery() }
        }
        
        deleteButton.apply {
            maxLines = 1
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeWithDefaults(this, androidx.core.widget.TextViewCompat.AUTO_SIZE_TEXT_TYPE_UNIFORM)
            // 初始狀態設為紫色
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#6200EE"))
            
            setOnClickListener { 
                if (!isDeleteMode) {
                    enterDeleteMode()
                } else {
                    if (selectedFiles.isNotEmpty()) {
                        showBatchDeleteConfirmationDialog()
                    } else {
                        exitDeleteMode() 
                    }
                }
            }
        }

        backButton.setOnClickListener { finish() } 

        imageAdapter = ImageAdapter(this, imageFiles, false)
        imageAdapter.setOnImageInteractionListener(this)
        historyGridView.adapter = imageAdapter

        loadHistoryImages()
    }

    override fun onResume() {
        super.onResume()
        if (isDeleteMode) {
            exitDeleteMode()
        } else {
            loadHistoryImages()
        }
    }

    private fun enterDeleteMode() {
        isDeleteMode = true
        selectedFiles.clear()
        
        deleteButton.apply {
            text = getString(R.string.delete) + " (0)"
            // 進入刪除模式時，按鈕變紅色
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#D32F2F"))
            setTextColor(Color.WHITE)
        }
        
        selectFromGalleryButton.apply {
            text = getString(R.string.cancel)
            setOnClickListener { exitDeleteMode() }
        }
        
        imageAdapter.setDeleteMode(true)
        imageAdapter.updateSelection(selectedFiles)
        Toast.makeText(this, getString(R.string.history_click_to_delete), Toast.LENGTH_SHORT).show()
    }

    private fun exitDeleteMode() {
        isDeleteMode = false
        selectedFiles.clear()
        
        deleteButton.apply {
            text = getString(R.string.history_delete_images)
            // ★ 退出刪除模式時，恢復紫色
            backgroundTintList = ColorStateList.valueOf(Color.parseColor("#6200EE"))
            setTextColor(Color.WHITE)
        }
        
        selectFromGalleryButton.apply {
            text = getString(R.string.history_select_gallery)
            setOnClickListener { openGallery() }
        }
        
        imageAdapter.setDeleteMode(false)
        imageAdapter.updateSelection(selectedFiles)
    }

    override fun onImageClick(file: File) {
        if (isDeleteMode) {
            onImageDeleteClick(file)
        } else {
            startAnalysisActivity(Uri.fromFile(file))
        }
    }

    override fun onImageDeleteClick(file: File) {
        if (selectedFiles.contains(file)) {
            selectedFiles.remove(file)
        } else {
            selectedFiles.add(file)
        }
        deleteButton.text = getString(R.string.delete) + " (${selectedFiles.size})"
        imageAdapter.updateSelection(selectedFiles)
    }

    private fun showBatchDeleteConfirmationDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.image_delete_confirm_title)
            .setMessage(getString(R.string.image_delete_confirm_message) + "\n(共 ${selectedFiles.size} 張)")
            .setPositiveButton(R.string.delete) { _, _ ->
                batchDeleteImages()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun batchDeleteImages() {
        var successCount = 0
        for (file in selectedFiles) {
            try {
                if (file.delete()) successCount++
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        
        Toast.makeText(this, getString(R.string.image_delete_success) + " ($successCount)", Toast.LENGTH_SHORT).show()
        exitDeleteMode()
        loadHistoryImages()
    }

    private fun openGallery() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 1)
            }
        } else {
            Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        }
        pickImage.launch(intent)
    }

    private fun showImageConfirmationDialog(imageUri: Uri) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.history_image_selection))
            .setMessage(getString(R.string.history_use_image_question))
            .setPositiveButton(getString(R.string.use)) { _, _ ->
                copyImageToAppDirectoryAndAnalyze(imageUri)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .setCancelable(false)
            .show()
    }

    private fun copyImageToAppDirectoryAndAnalyze(uri: Uri) {
        try {
            val appDir = File(getExternalFilesDir(null), APP_DIRECTORY)
            if (!appDir.exists()) appDir.mkdirs()

            val timeStamp = SimpleDateFormat(FILENAME_FORMAT, Locale.US).format(System.currentTimeMillis())
            val destFile = File(appDir, "$timeStamp.jpg")

            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }

            val savedUri = Uri.fromFile(destFile)
            startAnalysisActivity(savedUri)

            Toast.makeText(baseContext, getString(R.string.history_image_copied), Toast.LENGTH_SHORT).show()
            loadHistoryImages()
        } catch (e: Exception) {
            Toast.makeText(baseContext, getString(R.string.history_copy_failed, e.message ?: ""), Toast.LENGTH_SHORT).show()
        }
    }

    private fun startAnalysisActivity(imageUri: Uri) {
        Toast.makeText(this, R.string.image_analyzing, Toast.LENGTH_SHORT).show()
        val intent = Intent(this, AnalysisActivity::class.java).apply {
            putExtra(CameraActivity.EXTRA_IMAGE_URI, imageUri.toString())
        }
        startActivity(intent)
    }

    private fun loadHistoryImages() {
        val appDir = File(getExternalFilesDir(null), APP_DIRECTORY)
        if (!appDir.exists()) appDir.mkdirs()

        val files = appDir.listFiles { file ->
            file.isFile && (file.name.endsWith(".jpg", ignoreCase = true) ||
                    file.name.endsWith(".jpeg", ignoreCase = true) ||
                    file.name.endsWith(".png", ignoreCase = true))
        }

        if (files != null && files.isNotEmpty()) {
            imageFiles = files.sortedByDescending { it.lastModified() }.toTypedArray()
            historyGridView.visibility = View.VISIBLE
            emptyTextView.visibility = View.GONE
            imageAdapter.updateData(imageFiles)
            deleteButton.visibility = View.VISIBLE
        } else {
            historyGridView.visibility = View.GONE
            emptyTextView.visibility = View.VISIBLE
            imageFiles = emptyArray()
            imageAdapter.updateData(imageFiles)
            deleteButton.visibility = View.GONE
            if (isDeleteMode) exitDeleteMode()
        }
    }

    companion object {
        private const val FILENAME_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS"
        private const val APP_DIRECTORY = "DiabetesPhotos"
    }
}