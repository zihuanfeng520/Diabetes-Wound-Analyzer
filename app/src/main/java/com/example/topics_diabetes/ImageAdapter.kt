package com.example.topics_diabetes

import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide // ★ 新增引入 Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import java.io.File

class ImageAdapter(
    private val context: Context,
    private var imageFiles: Array<File>,
    private var isDeleteMode: Boolean = false
) : BaseAdapter() {

    private val tag = "ImageAdapter"
    private var interactionListener: OnImageInteractionListener? = null
    private var selectedFiles: Set<File> = emptySet()

    interface OnImageInteractionListener {
        fun onImageClick(file: File)
        fun onImageDeleteClick(file: File)
    }

    fun setOnImageInteractionListener(listener: OnImageInteractionListener) {
        this.interactionListener = listener
    }

    fun setDeleteMode(deleteMode: Boolean) {
        isDeleteMode = deleteMode
        notifyDataSetChanged()
    }

    fun updateData(newImageFiles: Array<File>) {
        imageFiles = newImageFiles
        notifyDataSetChanged()
    }

    fun updateSelection(selected: Set<File>) {
        selectedFiles = selected
        notifyDataSetChanged()
    }

    override fun getCount(): Int = imageFiles.size
    override fun getItem(position: Int): Any = imageFiles[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: ViewHolder

        if (convertView == null) {
            view = LayoutInflater.from(context).inflate(R.layout.grid_item_image, parent, false)
            holder = ViewHolder(view)
            view.tag = holder
        } else {
            view = convertView
            holder = view.tag as ViewHolder
        }

        val file = imageFiles[position]

        try {
            // ★ 修改：丟掉笨重的 BitmapFactory，改用地表最強 Glide！
            // 速度直接飛起來，點擊瞬間變色零延遲！
            Glide.with(context)
                .load(file)
                .centerCrop()
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .into(holder.imageView)

            if (isDeleteMode) {
                if (selectedFiles.contains(file)) {
                    holder.imageView.setColorFilter(Color.argb(120, 255, 0, 0))  
                    view.setBackgroundColor(ContextCompat.getColor(context, android.R.color.holo_red_light))
                } else {
                    holder.imageView.setColorFilter(Color.argb(70, 0, 0, 0))
                    view.setBackgroundColor(Color.TRANSPARENT)
                }
            } else {
                holder.imageView.clearColorFilter()
                view.setBackgroundColor(Color.TRANSPARENT)
            }

            view.setOnClickListener {
                if (isDeleteMode) {
                    interactionListener?.onImageDeleteClick(file)
                } else {
                    interactionListener?.onImageClick(file)
                }
            }

        } catch (e: Exception) {
            Log.e(tag, "Error loading image: ${file.absolutePath}", e)
            holder.imageView.setImageResource(android.R.drawable.ic_menu_report_image)
        }

        return view
    }

    private class ViewHolder(view: View) {
        val imageView: ImageView = view.findViewById(R.id.grid_image)
    }
}