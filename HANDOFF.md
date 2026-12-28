# 手機刷題不求人（TayaSelfQuiz）｜AI 維護交接

更新日期 2026-12-28 · 對應 v1.8.2 · Android `versionCode 19`

[專案首頁](https://github.com/tayashot-tw/taya-self-quiz) · [最新交接文件](https://github.com/tayashot-tw/taya-self-quiz/blob/main/HANDOFF.md) · [網頁版](https://tayashot-tw.github.io/taya-self-quiz/) · [最新公開安裝檔](https://github.com/tayashot-tw/taya-self-quiz/releases/latest)

## 可直接貼給下一位 AI

```text
請接手維護「手機刷題不求人」（TayaSelfQuiz），並用繁體中文與我溝通。
專案 https://github.com/tayashot-tw/taya-self-quiz
交接 https://raw.githubusercontent.com/tayashot-tw/taya-self-quiz/main/HANDOFF.md

請先讀 HANDOFF.md 和 README.md，核對目前分支、版本、工作區變更與最新 Release。
本專案包含 Android App 和 docs/ 網頁版。預設離線，機敏考卷不得自動傳到雲端。
請保留原卷整頁圖、單題裁切圖、答案來源與既有題庫。出卷不可增加原始題庫總題數。
請區分已測試的結果和仍待實機確認的功能。若我尚未提出新任務，簡短回覆「已交接完成」即可。
若已附上新任務，請依任務修改、測試並說明結果。公開發佈前請確認我已要求發佈。
```

## 接手先確認

這份文件記錄 v1.8.2。Release 附件是當時的快照，`main` 可能已有新改動。以目前程式碼、版本標籤和實際測試為準。若只能讀到附件，請說明尚未核對遠端狀態。

在已有的專案根目錄執行下列指令。若尚無原始碼，可先執行 `git clone https://github.com/tayashot-tw/taya-self-quiz.git`，再進入 `taya-self-quiz` 目錄。

```sh
git remote get-url origin
git status --short --branch
git log -1 --oneline
git describe --tags --always
gh release view --repo tayashot-tw/taya-self-quiz --json tagName,url
```

沒有 GitHub CLI 時可查閱 [Releases](https://github.com/tayashot-tw/taya-self-quiz/releases)。不要覆蓋其他人尚未提交的工作。現有開發目錄可能沿用舊名 `ExamLens`，無需改名。

## 目前功能與界線

Android 與 PWA 都能匯入考卷、編輯題目、練習、批改、核對原圖、重組錯題及備份。五種題型為是非、單選、多選、填充、問答。兩端各自保存資料，跨裝置使用備份匯出與還原，沒有題庫同步伺服器。

| 辨識方式 | 使用範圍 | 維護重點 |
|---|---|---|
| 內建離線 | 兩端預設 | Android 用 ML Kit 中文 OCR，網頁用 Tesseract.js。網頁首次載入資源可能需要網路。 |
| 本機 AI | 僅 Android | Gemma 4 E2B 約 2.48 GB，E4B 約 3.49 GB。用於整理考卷，解答配對、組卷和批改沿用離線功能。 |
| 雲端或自訂 API | 兩端選配 | 支援 Gemini、OpenRouter、OpenAI 相容服務。保留外傳風險提示和允許試填參考答案的開關。 |

### 本機 AI 怎麼運作

1. 從首頁進入「AI 設定 → 本機 AI 辨識」，選 E2B 或 E4B，按「下載並使用」。使用者可暫停、續傳、測試及移除模型。16 GB 記憶體的手機可優先試 E4B。
2. `LocalModel.kt` 固定模型版本、位元組數及 SHA-256。從 Hugging Face 下載至 App 私有的 `noBackupFilesDir/local-models`，完整驗證後才安裝。更換權重時同步核對三項資料，並處理舊檔及續傳相容性。
3. `RecognitionMode` 分為 `OFFLINE`、`E2B`、`E4B`、`CLOUD`。雲端功能看 `AiSettings.isCloudEnabled`。單憑已儲存的金鑰不能決定是否外傳。升級前已有雲端設定的使用者會保留原選擇。
4. 照片與 PDF 先做 OCR，模型再依原文整理版面。LiteRT-LM 優先嘗試 GPU，單段頁可附圖。長頁分段，CPU 重試只用文字。模型不可用、結果無法核對或使用者停止時，保留內建離線結果。沒有自動轉送雲端的路徑。
5. 目前支援 64 位元程序的 `arm64-v8a` 和 `x86_64`。未接入 Qualcomm NPU。設定頁「測試」使用內建文字題，通過僅表示該次文字推論和選項核對成功。

### 題庫選擇與計數規則

首頁「題庫題數」和模擬考「全部題庫」的抽題範圍必須一致。兩端使用 `bankQuestions`，依所屬考卷的 `sourceType` 篩選。

| 來源 | 計入總數與全部題庫 |
|---|---|
| `SCANNED` 匯入卷、`SAMPLE` 範例卷 | 是 |
| `MOCK` 模擬卷及 AI 生成卷、`WRONG_REVIEW` 錯題重組卷 | 否 |

v1.8.2 起，兩端的「出題來源」和一般匯入時的「加入現有題庫」透過 `bankExams` 列出所有原卷，沒有六份上限。不要截斷名稱或只取最近幾份。指定單卷要以 ID 檢查來源。兩份原卷各自匯入相同文字時仍各計一次。

「原始題庫」、「練習卷」與「測驗紀錄」各有分頁。練習卷可直接管理、加題及重考，保留所有副本及歷史成績。備份優先列出原卷，同時保留勾選練習卷的功能。不要對全域考卷資料套用原卷篩選。

### 從衍生卷更正原題

- v1.8.1 起，原卷每一題有獨立的 `originKey`。抽題、錯題重組與作答紀錄保留此值。`optionOrder` 表示目前各選項在原卷的位置，例如 `CAB` 的 B 對應原卷 A。再次洗牌要接續換算。原圖及辨識原文留作核對。
- 成績單「更正題庫」與考卷編輯共用 `writeCorrection`。更正要一併寫入原題和本卷，成績單另重算本次作答。不要改寫其他歷史成績。錯題重組以最新原題去重。Android 見 `domain/QuestionOrigin.kt`、`data/repository/ExamRepository.kt`，網頁見 `docs/js/parser.js`、`docs/js/db.js`。
- 舊副本的 `originKey` 為 `null`，只在裁切圖或題幹與來源文字相符、選項能唯一換算且只有一筆原題時回寫。獨立新題用空字串，例如 AI 另出的題目。已刪除來源、配對不明或選項順序無法確認時顯示實際儲存範圍。還原備份時須在同一批內重新配發識別碼。
- 升級不會自動套用過去的更正。可重新開啟該筆成績單並再次儲存，確認出現「已同步更正原始題庫」。若顯示只更新本卷，請到原卷核對並直接修改。

## 修改時要保護的資料

- **機敏題庫**　用自製範例測試。不要把考卷、備份、原圖、可識別資訊、API 金鑰或權杖貼到公開議題、測試日誌、提交或 Release。Android 和網頁版都要保留雲端提示。
- **忠實原卷**　不要補造選項。分清 `ORIGINAL` 原卷或已確認答案、`AI_INFERRED` 推論參考及 `NONE` 未附答案。本機模型只整理版面，不猜答案。保留核對原圖與更正題庫的操作。
- **資料庫**　Android Room 資料庫為 `examlens.db`，結構版本 3，保留 `MIGRATION_1_2` 與 `MIGRATION_2_3`。結構變更要補遷移測試，不可使用破壞性重建。網頁 IndexedDB 為 `ExamLensLocalDB`，目前版本 2。
- **原圖與備份**　Android ZIP 含 `backup.json` 和圖片，網頁 JSON 使用 Data URL。雙向還原須保留整頁原圖及 `qcrop_` 裁切圖。網頁解 ZIP 要從中央目錄讀取檔案大小，Java 寫入的區域標頭可能為零。模型權重不進題庫備份。
- **大型 PDF**　Android 最多處理前 100 頁。沿用逐頁渲染、OCR、儲存、回收與逐頁裁切的流程，避免一次把整份 PDF 解成點陣圖。

## 從哪個檔案開始

Android 程式路徑以下均相對於 [app/src/main/java/com/examlens/app/](https://github.com/tayashot-tw/taya-self-quiz/tree/main/app/src/main/java/com/examlens/app)。網頁檔案則從專案根目錄算起。

| 工作 | 檔案 |
|---|---|
| App 入口、導覽與狀態 | `ExamLensApp.kt`、`MainActivity.kt`、`ui/navigation/ExamLensNavHost.kt`、`ui/viewmodel/MainViewModel.kt` |
| 本機模型與模式切換 | `data/model/LocalModel.kt`、`data/prefs/AppPreferences.kt`、`domain/ModelStore.kt`、`ui/viewmodel/LocalModelController.kt`、`ui/screens/LocalModelCard.kt` |
| 圖文辨識與核對 | `domain/DocumentTextExtractor.kt`、`OcrEngine.kt`、`LocalExamRecognizer.kt`、`LocalExamLayout.kt`、`ExamParser.kt`、`QuestionCropper.kt`（均在 `domain/`） |
| 雲端服務與登入 | `domain/AiExamService.kt`、`domain/OAuthKeyImporter.kt`、`ui/screens/SettingsScreen.kt` |
| 題庫統計與抽題 | `domain/MockExamGenerator.kt`、`ui/viewmodel/MainViewModel.kt`、`ui/components/BankPicker.kt`、`ui/screens/ExamListScreen.kt`、`ui/screens/ScanImportScreen.kt`、`docs/js/parser.js`、`docs/js/app.js` |
| 批改、錯題、原卷及備份 | `domain/AutoGrader.kt`、`data/repository/ExamRepository.kt`、`ui/screens/ResultScreen.kt`、`domain/ExamBackupManager.kt`、`domain/ExamPdfExporter.kt` |
| 網頁版 | `docs/index.html`、`docs/css/styles.css`、`docs/js/{app,parser,ai,db}.js`、`docs/sw.js` |

## 建置與測試

v1.8.2 使用 JDK 17、Android SDK 34、Build Tools 34.0.0、Gradle Wrapper 8.7、Android Gradle Plugin 8.4.2、Kotlin 與 Compose 編譯器 2.2.21、KSP 2.2.21-2.0.4、Room 2.7.2、LiteRT-LM 0.16.1。實際版本見根目錄及 `app/` 的 `build.gradle.kts`。

Windows 請設定 `JAVA_HOME` 與 `ANDROID_HOME`，或透過本機 `local.properties` 指定 SDK。首次建置需下載依賴。若 Kotlin 編譯或測試找不到含中文的路徑，可改在純英文路徑的工作副本重試。

```powershell
.\gradlew.bat "-Pkotlin.compiler.execution.strategy=in-process" testDebugUnitTest assembleDebug
if ($LASTEXITCODE -ne 0) { throw "Android 建置或測試失敗" }
node --test tests/*.test.mjs
if ($LASTEXITCODE -ne 0) { throw "網頁版題庫測試失敗" }
node --check docs/js/app.js
node --check docs/js/parser.js
node --check docs/js/db.js
node --check docs/sw.js
```

macOS 或 Linux 使用 `./gradlew testDebugUnitTest assembleDebug`。依賴已快取時可追加 `--offline`。網頁測試使用 Node.js 24，無須安裝 npm 套件。Android 測試見 `app/src/test/java/com/examlens/app/`，報告在 `app/build/reports/tests/testDebugUnitTest/index.html`。

### 已驗證與待驗證

- **已驗證**　v1.8.2 通過 33 項 Android 單元測試及 8 項 Node.js 測試。以 12 份原卷和 40 份較新的練習卷在隔離 Chrome 測試出題、重考、重新載入、貼文字加題、備份清單與僅剩練習卷的狀況。從最舊原卷出題後仍可選擇全部 12 份。已比對 APK 套件名稱及簽章，尚未在實體手機驗證選單操作。
- **上版驗證**　v1.8.1 通過 32 項 Android 單元測試及 7 項 Node.js 測試。用 SQLite 執行升級 SQL，核對 Room 產生的新版資料表、索引和外鍵。Chrome 在隔離環境測試舊資料升級、錯題重組、重複題、備份還原及刪除原卷。從成績單更正後重載頁面，確認模擬卷 B 對應原卷 A、題幹與選項一併更新、本次分數重算。尚未在實體手機執行升級和更正流程。
- **尚待實機驗證**　ROG Phone 9（16 GB RAM）上兩款模型的完整下載、載入、圖像推論、連續處理多頁 PDF 的速度、發熱和穩定性。已檢查遠端檔案資訊與小範圍下載，尚未完成手機端整套流程。
- **建議驗收**　分別下載 E2B、E4B，途中暫停再續傳。完成後切飛航模式，先按「測試」，再匯入自製的繁中單頁、跨頁解答與多頁 PDF。核對題號、選項、答案來源及所顯示的 GPU／CPU 或離線結果。最後移除模型，確認原題庫與原圖仍能開啟。
- **修改備份時**　用自製資料各做一次 Android → 網頁 → Android 及反向還原，逐題核對原圖、裁切圖、答案與題數。不要拿唯一一份正式題庫做測試。

## 發佈注意事項

- 正式 Android `applicationId` 是 `com.tayashot.selfquiz`，原始碼 `namespace` 沿用 `com.examlens.app`。舊套件搬家用 APK 僅供本機使用，禁止上傳。
- v1.8.2 沿用先前開發機的 debug 簽章。其他電腦產出的 APK 可能無法覆蓋安裝。先以 `apksigner verify --print-certs` 比對新舊憑證，若不同請先處理簽章與備份，避免解除安裝造成資料遺失。不要公開簽章金鑰。
- 編譯輸出在 `app/build/outputs/apk/debug/app-debug.apk`。確認使用者要求發佈後，再更新版本、核對測試、提交指定檔案、推送並建立 GitHub Release。APK 只放 Release，勿將 APK、模型、`local.properties` 或金鑰加入 Git。
- GitHub Pages 使用 `main` 的 `/docs`。修改網頁時要遞增 `docs/sw.js` 的 `CACHE_NAME`，確認部署後的程式與快取版本。CI 範本保留在 `docs/github-actions-build-apk.yml`。
- 發版後更新 README、這份交接文件與測試紀錄。若只新增交接文件，可把檔案附到現有 Release，保留原標籤與 APK。

v1.8.2 的 `SelfQuiz-v1.8.2.apk` SHA-256 為 `f9caae4764ba7051d082c8228c82dc20a39d1a98e0cc49bb681ac4ba79a3e165`。
