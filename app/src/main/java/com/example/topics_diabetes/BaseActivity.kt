package com.example.topics_diabetes

import android.content.Context
import androidx.appcompat.app.AppCompatActivity

/**
 * 基礎 Activity 類別
 * 所有 Activity 都應該繼承此類別以支援語言切換
 */
open class BaseActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LanguageHelper.wrapContext(newBase))
    }
}
