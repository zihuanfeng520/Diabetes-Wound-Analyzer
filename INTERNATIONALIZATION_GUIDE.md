# 國際化（i18n）實施指南

## ✅ 已完成的工作

### 1. 語言支援基礎設施
- ✅ 創建 `LanguageHelper.kt` - 語言切換管理類
- ✅ 創建 `BaseActivity.kt` - 所有 Activity 的基類（自動支援語言切換）
- ✅ 在登入介面（Welcome.kt）加入語言選擇按鈕

### 2. 字串資源檔案
- ✅ **中文版**（`values/strings.xml`）：220+ 個字串
- ✅ **英文版**（`values-en/strings.xml`）：220+ 個字串

包含所有介面的字串：
- Welcome Activity（登入介面）
- Home Activity（主頁）
- Camera Activity（拍照）
- Analysis Activity（分析）
- History Activity（歷史記錄）
- History Analysis Activity（分析記錄）
- Wound Group Detail Activity（群組詳情）

### 3. 已更新的 Activity
- ✅ `Welcome.kt` - 繼承 BaseActivity，使用字串資源
- ✅ `Home.kt` - 繼承 BaseActivity，部分使用字串資源

---

## 📋 待完成的工作

### 步驟 1: 讓所有 Activity 繼承 BaseActivity

需要更新以下檔案：

#### CameraActivity.kt
```kotlin
// 修改前
class CameraActivity : AppCompatActivity() {

// 修改後
class CameraActivity : BaseActivity() {
```

#### AnalysisActivity.kt
```kotlin
// 修改前
class AnalysisActivity : AppCompatActivity() {

// 修改後
class AnalysisActivity : BaseActivity() {
```

#### HistoryActivity.kt
```kotlin
// 修改前
class HistoryActivity : AppCompatActivity() {

// 修改後
class HistoryActivity : BaseActivity() {
```

#### HistoryAnalysisActivity.kt
```kotlin
// 修改前
class HistoryAnalysisActivity : AppCompatActivity() {

// 修改後
class HistoryAnalysisActivity : BaseActivity() {
```

#### WoundGroupDetailActivity.kt
```kotlin
// 修改前
class WoundGroupDetailActivity : AppCompatActivity() {

// 修改後
class WoundGroupDetailActivity : BaseActivity() {
```

---

### 步驟 2: 更新 XML 布局檔案

#### activity_home.xml
需要將硬編碼的中文改為字串資源：

```xml
<!-- 修改前 -->
<TextView
    android:text="歡迎使用糖尿病管理系統" />

<!-- 修改後 -->
<TextView
    android:text="@string/home_welcome" />
```

**需要更新的字串：**
- `歡迎使用糖尿病管理系統` → `@string/home_welcome`
- `拍照識別` → `@string/home_camera`
- `歷史紀錄(照片)` → `@string/home_history`
- `歷史紀錄(分析)` → `@string/home_analysis`
- `預留功能1/2/3` → `@string/home_placeholder1/2/3`
- `統計報告` → `@string/home_reports`
- `設定` → `@string/home_settings`
- `相機圖片` (contentDescription) → `@string/desc_camera`
- 等等...

#### 其他布局檔案
需要更新的檔案清單：
- `activity_analysis.xml`
- `activity_history.xml`
- `activity_history_analysis.xml`
- `activity_wound_group_detail.xml`

---

### 步驟 3: 更新 Kotlin 程式碼中的硬編碼字串

#### 範例：CameraActivity.kt

```kotlin
// 修改前
Toast.makeText(this, "拍照失敗: ${exc.message}", Toast.LENGTH_SHORT).show()

// 修改後
Toast.makeText(this, getString(R.string.camera_photo_failed_detail, exc.message), Toast.LENGTH_SHORT).show()
```

```kotlin
// 修改前
updateDetectionStatusUI(false, "正在啟動相機...")

// 修改後
updateDetectionStatusUI(false, getString(R.string.camera_starting))
```

```kotlin
// 修改前
.setTitle("照片預覽")
.setMessage("您要使用這張照片還是重新拍攝?")
.setPositiveButton("使用") { _, _ -> ... }
.setNegativeButton("重拍") { _, _ -> ... }

// 修改後
.setTitle(R.string.camera_photo_preview_title)
.setMessage(R.string.camera_photo_preview_message)
.setPositiveButton(R.string.use) { _, _ -> ... }
.setNegativeButton(R.string.retake) { _, _ -> ... }
```

---

## 🔍 如何找到需要替換的字串

### 方法 1: 使用 Android Studio 的 Lint 檢查
1. 在 Android Studio 中打開專案
2. 點擊 **Analyze → Inspect Code**
3. 查看 "Hardcoded text" 警告
4. 一一修正

### 方法 2: 使用正則搜尋
在 Android Studio 中使用 "Find in Files"（Ctrl+Shift+F）：

**搜尋 Kotlin 檔案中的中文字串：**
```
搜尋模式：[\u4e00-\u9fa5]+
檔案類型：*.kt
```

**搜尋 XML 檔案中的硬編碼文字：**
```
搜尋模式：android:text="[^@]
檔案類型：*.xml
```

---

## 📝 字串資源命名規範

已使用的命名規範：

- **通用字串**: `{action}`
  - 例如: `back`, `cancel`, `delete`, `save`

- **Activity 專屬**: `{activity}_{description}`
  - 例如: `home_welcome`, `camera_starting`, `analysis_failed`

- **Toast 訊息**: `toast_{description}`
  - 例如: `toast_enter_username`, `toast_save_failed`

- **對話框**: `dialog_{type}_{element}`
  - 例如: `dialog_login_title`, `dialog_positive_submit`

- **描述文字**: `desc_{element}`
  - 例如: `desc_camera`, `desc_history`

---

## 🎯 優先順序建議

### 高優先級（使用者直接看到的）
1. ✅ Welcome Activity（已完成）
2. Home Activity（activity_home.xml）
3. Camera Activity
4. Analysis Activity

### 中優先級（常用功能）
5. History Activity
6. History Analysis Activity

### 低優先級（進階功能）
7. Wound Group Detail Activity

---

## 🧪 測試方法

### 1. 測試語言切換
1. 啟動 App
2. 點擊右上角的語言按鈕
3. 選擇 "English"
4. 確認所有文字都變成英文
5. 切換回中文，確認正常

### 2. 測試每個介面
- 依次進入每個介面
- 切換語言
- 確認沒有遺漏的硬編碼中文字串

### 3. 測試 Toast 和 Dialog
- 觸發各種提示訊息
- 確認都正確顯示翻譯後的文字

---

## 💡 實用技巧

### 快速替換字串的技巧

1. **在 Android Studio 中**：
   - 選中硬編碼的字串
   - 按 `Alt + Enter`
   - 選擇 "Extract string resource"
   - Android Studio 會自動生成字串資源

2. **批次替換**：
   - 使用 Find & Replace（Ctrl+R）
   - 開啟正則模式
   - 一次替換一類字串

3. **檢查是否完整**：
   ```bash
   # 在專案根目錄執行
   grep -r "[\u4e00-\u9fa5]" app/src/main/java --include="*.kt"
   grep -r 'android:text="[^@]' app/src/main/res/layout --include="*.xml"
   ```

---

## ✨ 完成後的效果

完成所有國際化後：

1. **使用者可以在登入頁面選擇語言**
2. **整個 App 的語言會立即切換**
3. **語言偏好會被保存，下次打開自動使用**
4. **所有介面、訊息、對話框都會以選擇的語言顯示**

---

## 📚 參考資源

- [Android 官方國際化指南](https://developer.android.com/guide/topics/resources/localization)
- [字串資源格式化](https://developer.android.com/guide/topics/resources/string-resource#formatting-strings)
- 專案中的範例：`Welcome.kt`（已完整國際化）

---

## 🐛 常見問題

### Q: 為什麼切換語言後介面沒有更新？
A: 確認 Activity 已繼承 `BaseActivity` 而不是 `AppCompatActivity`

### Q: 字串中有變數怎麼辦？
A: 使用格式化字串，例如：
```xml
<string name="camera_group_info">拍攝照片將存儲到: %s</string>
```
```kotlin
getString(R.string.camera_group_info, groupName)
```

### Q: 如何處理複數形式？
A: 使用 `plurals` 資源：
```xml
<plurals name="analysis_record_count">
    <item quantity="one">%d 筆記錄</item>
    <item quantity="other">%d 筆記錄</item>
</plurals>
```

---

## ✅ 檢查清單

- [ ] 所有 Activity 都繼承 `BaseActivity`
- [ ] 所有 XML 布局檔案使用 `@string/` 資源
- [ ] 所有 Kotlin 程式碼使用 `getString(R.string.xxx)`
- [ ] Toast 訊息都已國際化
- [ ] AlertDialog 標題和內容都已國際化
- [ ] contentDescription 都使用字串資源
- [ ] 測試語言切換功能正常
- [ ] 測試所有介面在兩種語言下都正常顯示

---

祝你國際化順利！🎉
