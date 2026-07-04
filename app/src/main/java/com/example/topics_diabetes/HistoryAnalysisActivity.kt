package com.example.topics_diabetes

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class HistoryAnalysisActivity : BaseActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var searchEditText: EditText
    private lateinit var scanSearchButton: ImageButton
    private lateinit var totalPatientCountText: TextView 
    private lateinit var backButton: Button
    
    private lateinit var woundGroupAdapter: WoundGroupAdapter
    private val woundGroups = mutableListOf<WoundGroup>()
    private val allWoundGroups = mutableListOf<WoundGroup>()

    // ★ 修正重點：將 registerForActivityResult 移到類別層級宣告，避免閃退
    private val barcodeLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val barcode = result.data?.getStringExtra("SCANNED_BARCODE")
            if (!barcode.isNullOrEmpty()) searchEditText.setText(barcode)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history_analysis)
        initializeViews() 
        setupRecyclerView()
        setupSearchFunction()
        loadWoundGroups()
    }

    override fun onResume() {
        super.onResume()
        loadWoundGroups()
    }

    private fun initializeViews() {
        recyclerView = findViewById(R.id.wound_groups_recycler_view)
        emptyView = findViewById(R.id.empty_view)
        searchEditText = findViewById(R.id.search_edit_text)
        scanSearchButton = findViewById(R.id.scan_search_button)
        totalPatientCountText = findViewById(R.id.total_patient_count_text)
        backButton = findViewById(R.id.back_button)
        backButton.setOnClickListener { finish() }
    }

    private fun setupRecyclerView() {
        recyclerView.layoutManager = LinearLayoutManager(this)
        woundGroupAdapter = WoundGroupAdapter(woundGroups)
        recyclerView.adapter = woundGroupAdapter
    }

    private fun setupSearchFunction() {
        scanSearchButton.setOnClickListener {
            val intent = Intent(this, BarcodeScanActivity::class.java)
            // ★ 修正重點：按鈕點擊時只負責 launch，不再動態註冊
            barcodeLauncher.launch(intent)
        }
        searchEditText.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { filterWoundGroups(s.toString()) }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    private fun loadWoundGroups() {
        lifecycleScope.launch(Dispatchers.IO) {
            val dao = WoundDatabase.getDatabase(this@HistoryAnalysisActivity).woundDao()
            val groupsFromDb = dao.getGroupsWithRecordCount()
            
            allWoundGroups.clear()
            for (gc in groupsFromDb) {
                allWoundGroups.add(WoundGroup(
                    id = gc.group.id,
                    name = gc.group.name.ifEmpty { getString(R.string.analysis_unnamed) },
                    location = gc.group.location,
                    barcode = gc.group.barcode,
                    creationDate = Date(gc.group.createdAt),
                    lastUpdated = Date(gc.group.updatedAt),
                    imageCount = gc.recordCount
                ))
            }
            
            withContext(Dispatchers.Main) {
                filterWoundGroups(searchEditText.text.toString())
                calculateAndShowPatientCount()
            }
        }
    }

    private fun calculateAndShowPatientCount() {
        val uniqueBarcodes = mutableSetOf<String>()
        var countWithoutBarcode = 0
        for (group in allWoundGroups) {
            val currentId = group.barcode.ifEmpty { group.name }
            if (currentId.isNotEmpty()) uniqueBarcodes.add(currentId) else countWithoutBarcode++
        }
        totalPatientCountText.text = getString(R.string.history_patient_count, uniqueBarcodes.size + countWithoutBarcode)
    }

    private fun filterWoundGroups(query: String) {
        val searchText = query.trim().lowercase()
        woundGroups.clear()
        if (searchText.isEmpty()) {
            woundGroups.addAll(allWoundGroups)
        } else {
            allWoundGroups.forEach { group ->
                if (group.barcode.lowercase().contains(searchText) || group.location.lowercase().contains(searchText)) {
                    woundGroups.add(group)
                }
            }
        }
        woundGroupAdapter.notifyDataSetChanged()
        emptyView.visibility = if (woundGroups.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun deleteWoundGroup(woundGroup: WoundGroup) {
        AlertDialog.Builder(this)
            .setTitle(R.string.history_analysis_delete_confirm_title)
            .setMessage(getString(R.string.history_delete_confirm_msg, woundGroup.barcode.ifEmpty { woundGroup.name }))
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch(Dispatchers.IO) {
                    val dao = WoundDatabase.getDatabase(this@HistoryAnalysisActivity).woundDao()
                    dao.deleteGroupById(woundGroup.id) 
                    FileManager.deleteGroupFolder(this@HistoryAnalysisActivity, woundGroup.id) 
                    loadWoundGroups() 
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openDetail(group: WoundGroup) {
        startActivity(Intent(this, WoundGroupDetailActivity::class.java).apply {
            putExtra(EXTRA_GROUP_ID, group.id)
            putExtra(EXTRA_GROUP_NAME, group.name)
        })
    }

    inner class WoundGroupAdapter(private val groups: List<WoundGroup>) : RecyclerView.Adapter<WoundGroupAdapter.ViewHolder>() {
        inner class ViewHolder(v: View) : RecyclerView.ViewHolder(v) {
            val nameText: TextView = v.findViewById(R.id.group_name_text)
            val locText: TextView = v.findViewById(R.id.group_location_text)
            val dateText: TextView = v.findViewById(R.id.group_date_text)
            val countText: TextView = v.findViewById(R.id.group_count_text)
            val viewBtn: Button = v.findViewById(R.id.view_detail_button)
            val deleteBtn: Button = v.findViewById(R.id.delete_group_button)
        }
        override fun onCreateViewHolder(p: ViewGroup, t: Int) = ViewHolder(LayoutInflater.from(p.context).inflate(R.layout.item_wound_group, p, false))
        override fun onBindViewHolder(h: ViewHolder, pos: Int) {
            val g = groups[pos]
            val displayId = g.barcode.ifEmpty { g.name }
            val dateFormat = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
            
            h.nameText.text = getString(R.string.history_list_barcode, displayId)
            val loc = if(g.location.isEmpty()) getString(R.string.history_analysis_location_unspecified) else g.location
            h.locText.text = getString(R.string.history_list_location, loc)
            h.dateText.text = getString(R.string.history_list_created, dateFormat.format(g.creationDate))
            h.countText.text = getString(R.string.history_list_records, g.imageCount)
            
            h.viewBtn.setOnClickListener { openDetail(g) }
            h.itemView.setOnClickListener { openDetail(g) }
            h.deleteBtn.setOnClickListener { deleteWoundGroup(g) }
        }
        override fun getItemCount() = groups.size
    }

    data class WoundGroup(val id: String, val name: String, val location: String, val barcode: String, val creationDate: Date, val lastUpdated: Date, val imageCount: Int)

    companion object {
        const val EXTRA_GROUP_ID = "extra_group_id"
        const val EXTRA_GROUP_NAME = "extra_group_name"
    }
}