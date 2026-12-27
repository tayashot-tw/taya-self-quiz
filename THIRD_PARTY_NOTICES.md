# Third-Party Notices（第三方套件授權與聲明）

本專案「手機刷題不求人（taya-self-quiz）」原始碼採用 [MIT License](LICENSE) 授權；以下列出專案所引用之第三方函式庫與服務及其各自授權條款，相關權利與商標均歸原權利人所有。

## 1. Android 應用程式依賴套件

| 函式庫 | 授權條款 | 說明 |
| :--- | :--- | :--- |
| AndroidX (Core, Lifecycle, Activity, Navigation, Room, Browser) | Apache License 2.0 | Android Jetpack 官方元件 |
| Jetpack Compose & Material 3 / Material Icons | Apache License 2.0 | Android 現代化 UI 框架 |
| Kotlin Standard Library & kotlinx.coroutines | Apache License 2.0 | Kotlin 語言與協程支援 |
| OkHttp (`com.squareup.okhttp3:okhttp`) | Apache License 2.0 | HTTP 網路通訊函式庫 |
| Gson (`com.google.code.gson:gson`) | Apache License 2.0 | JSON 序列化／反序列化 |
| [Google LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) (`litertlm-android`) | Apache License 2.0 | Android 本機模型推論 |
| Gemma 4 [E2B](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) 與 [E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) | Apache License 2.0 | 使用者選擇後直接下載的模型，不隨 APK 或題庫備份散布 |
| Google ML Kit Text Recognition Chinese (`com.google.mlkit:text-recognition-chinese`) | [Google ML Kit Terms of Service](https://developers.google.com/ml-kit/terms) | Google 提供之裝置端離線文字辨識專有函式庫（僅透過 Gradle 依賴於編譯階段整合，本儲存庫不含其原始碼或模型檔案） |
| JUnit 4 (`junit:junit`, 僅測試階段使用) | Eclipse Public License 1.0 | 單元測試框架（不打包進正式 APK） |

## 2. 網頁版（PWA）按需載入套件

| 函式庫 | 授權條款 | 說明 |
| :--- | :--- | :--- |
| PDF.js (`pdfjs-dist`) | Apache License 2.0 | 瀏覽器本機 PDF 轉圖渲染 |
| Tesseract.js (`tesseract.js`) | Apache License 2.0 | 瀏覽器本機 WebAssembly 離線 OCR |

## 3. 品牌與免責聲明

- 本專案為獨立開源學習輔助工具，與 **Google（Gemini / AI Studio / ML Kit）**、**OpenAI**、**OpenRouter** 或任何考試機構均無官方隸屬、合作或背書關係；上述名稱與商標均屬各原權利人所有。
- 本工具僅供個人自主學習與複習使用。使用者自行掃描、匯入或分享之考卷、教材與題庫，請務必自行遵守相關著作權法規及所屬單位之資訊安全與保密規範。
