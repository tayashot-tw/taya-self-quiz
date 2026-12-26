# 智考通 ExamLens

一款專為繁體中文備考打造的 **Android 考卷掃描辨識、模擬出題、自動批改與錯題自動組卷 App**。  
採用直覺三步驟介面設計，完全免費無廣告；預設**離線即用**，亦支援選配 **Google Gemini / OpenRouter AI 引擎**解鎖高精度多模態解析與出題。

> 🌐 **網頁版／iPhone・iPad PWA（免安裝、純本機儲存）**：https://tayashot-tw.github.io/ExamLens/  
> 📥 **Android APK 下載**：請前往右側 [Releases 頁面](../../releases/latest) 下載最新版 `ExamLens-v1.6.1.apk`（支援 Android 8.0 以上）。

> ⚠️ **資安與機敏題庫提醒**：  
> - **離線安全模式（預設）**：Android APK 與網頁版（IndexedDB）皆為**零後端架構**，題庫、照片與錯題 100% 儲存在您自己的裝置本機，不經過任何中繼伺服器。  
> - **雲端 AI 模式（選配）**：若您主動開啟 Google Gemini / OpenRouter / OpenAI 等雲端 AI，辨識與出題時考卷內容會傳送至該服務商伺服器處理（免費版 API 資料可能依其條款用於模型改進）。**若為機敏、內部或管制題庫，請務必維持「離線安全模式」，或自行連接本機／內網 AI 伺服器（如 Ollama）！**

---

## 畫面展示

> *(展示截圖中之實際考題內容與金鑰資訊均已模糊化處理)*

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01_home.png" width="220" alt="首頁儀表板" /><br/><b>三步驟首頁儀表板</b></td>
    <td align="center"><img src="docs/screenshots/02_exams.png" width="220" alt="考卷與模擬考" /><br/><b>題庫管理、持續加題與模擬考</b></td>
    <td align="center"><img src="docs/screenshots/03_wrong_book.png" width="220" alt="錯題本與自動組卷" /><br/><b>近幾次錯題一鍵編成新考卷</b></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/04_result.png" width="220" alt="自動批改與原始題本對照" /><br/><b>自動批改、單題裁切原圖與更正題庫</b></td>
    <td align="center"><img src="docs/screenshots/05_ai_settings.png" width="220" alt="AI 引擎設定" /><br/><b>AI 引擎快速切換與連線測試</b></td>
    <td align="center"><img src="docs/screenshots/06_ai_tutorial.png" width="220" alt="金鑰設定教學" /><br/><b>內建圖文教學與金鑰防呆檢查</b></td>
  </tr>
</table>

---

## 核心功能

### 1. 拍照與多格式文件辨識（支援五大題型）
- 支援 **相機拍照**（自動修正 EXIF 方向）、**相簿多張圖片**、**PDF**、**Word（`.docx`）**、**TXT** 與 **直接貼上文字**。
- 完整支援五大題型：**是非題**、**單選題**、**多選題（複選題，支援 A～E）**、**填充題**、**問答題**。
- **跨圖片自動關聯「題目頁 ↔ 解答頁」**：多張圖片中若題目與解答分開在不同頁面（不論順序），系統自動依題號配對答案，並自動辨識多選／是非題型；辨識檢查頁亦提供「**選圖掃解答頁**」與「**批次貼上官方解答**」。
- **專業考卷友善**：嚴格忠實原卷禁止 AI 自行編造選項，清楚標示「✓ 原卷／已確認答案」與「⚠️ AI 推論參考」，亦可直接關閉 AI 試填答案。

### 2. 題庫持續擴充與模擬考生成
- 任何既有題庫隨時可透過 **拍照加題、選圖加題、文件加題、貼字加題、手動單題新增** 持續擴充，並支援單題修改與刪除。
- **一鍵生成模擬考**：可指定題庫來源、題型、題數、限時、打亂題序與選項（單選與多選皆自動重新對應正確字母），或透過 AI 依原考點重新生成全新類似題。
- 支援將任意考卷匯出為 **可列印 A4 PDF**（空白測驗卷版／含答案解析版）。

### 3. 流暢作答、自動批改與單題原圖對照
- **自動跳下一題開關**：是非題與單選題點選後短暫高亮確認即自動跳下一題（多選／填充／問答不誤跳）。
- **智慧自動批改**：是非／單選精準比對、多選詳細提示「漏選／誤選」、填充支援多格與同義詞、問答支援離線關鍵字或 AI 語意評分與詳解。
- **單題裁切「查看原始題本」**：自動結合 AI 座標框與離線 ML Kit 文字框將每一題剪裁存成獨立原圖（支援雙指縮放與切換整頁原圖）。
- **「更正題庫」即時重算成績**：對照原圖發現辨識誤差可直接修正，同步更新題庫、錯題本並即時重新計分。

### 4. 錯題複習 & 近幾次錯題自動編輯新考卷
- 答錯題目自動收錄至錯題本，支援 **清單複習** 與 **翻卡背題**（可標記「已精熟」）。
- **一鍵將近幾次錯題自動編成新考卷**：可篩選「最近 1 / 3 / 5 次或全部測驗」、勾選題型、自動排除已精熟題目，一鍵組卷重考或匯出 PDF。

### 5. 混合引擎（離線即用 ＋ 帳號登入升級 AI）
- **離線內建模式（預設）**：內建 Google ML Kit 中英文離線文字辨識，不連網、免帳號即可使用全部核心流程。
- **AI 增強模式（選配）**：支援 **OpenRouter OAuth 2.0 PKCE 帳號一鍵登入自動匯入**、**Google AI Studio 3 步驟精靈（自動偵測 `AQ.` / `AIza` 金鑰）** 與附教學之手動設定；原生支援最新 **Gemini 3.5 Flash-Lite / Flash** 與 404 自動備援。

---

## 技術架構
- **語言與 UI**：Kotlin + Jetpack Compose + Material 3
- **本機資料庫**：Room（含自動版本遷移）
- **離線 OCR 與文件處理**：Google ML Kit Chinese Text Recognition、Android `PdfRenderer`、`PdfDocument`、原生 ZIP/XML `.docx` 解析
- **AI 與登入**：OkHttp + Gson、Gemini / OpenAI-compatible Multimodal REST API、RFC 8252 Loopback OAuth 2.0 PKCE + Chrome Custom Tabs

## 本機自行編譯

需要 **JDK 17** 與 **Android SDK (API 34)**：

```bash
./gradlew testDebugUnitTest assembleDebug
```

Windows PowerShell：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

編譯完成之 APK 位於 `app/build/outputs/apk/debug/app-debug.apk`。

---

## 支持與贊助（Support）

如果這個專案對你有幫助，歡迎請我喝杯咖啡支持持續開發與維護：

- **PayPal.Me**: <https://paypal.me/tayashot>

