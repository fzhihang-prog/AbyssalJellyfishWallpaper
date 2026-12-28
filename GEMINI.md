# AbyssalJellyfishWallpaper 開發環境紀錄

本專案為參考 Google Antigravity「Abyssal Biolume」深海生物發光主題開發的原生 Android 動態桌布（`WallpaperService`），針對 Samsung Galaxy Z Fold 8 摺疊雙螢幕（封面 5.5 吋 10:16 與展開內頁 7.6 吋 4:3）、120Hz LTPO AMOLED 螢幕與 Material You 動態取色進行專屬最佳化。

## 執行期與版本

| 項目 | 版本／需求 |
| :--- | :--- |
| JDK | OpenJDK 17 或 21（專案編譯目標 JVM 17） |
| Gradle | 8.8（支援 Android Gradle Plugin `8.6.1`） |
| Kotlin | `2.0.21` |
| Android SDK | `compileSdk = 35`、`targetSdk = 35`、`minSdk = 28` |
| Android Build Tools | `35.0.0` |

## 外部 CLI 與系統工具

- `gradle`（或於 Android Studio 開啟後產生之 `./gradlew`）
- `adb`（Android Platform Tools，用於 USB / 無線除錯安裝 APK 至 Galaxy Z Fold 8）
- Android Studio（選用，用於視覺化編輯、實機除錯與簽署 Release APK）

## 相依的 Antigravity Plugins／MCP

- `android-cli-plugin`（Android CLI 開發技能與裝置工具指引）

## 主要相依函式庫

- `androidx.core:core-ktx:1.15.0`
- `androidx.appcompat:appcompat:1.7.0`
- `com.google.android.material:material:1.12.0`
- `androidx.constraintlayout:constraintlayout:2.2.0`
- `androidx.lifecycle:lifecycle-runtime-ktx:2.8.7`
- `androidx.window:window:1.3.0`（Jetpack WindowManager 摺疊姿態偵測）

## 環境變數與建置安裝指令

- 必要環境變數：`ANDROID_HOME`（或在專案根目錄 `local.properties` 設定 `sdk.dir=<Android SDK 路徑>`）
- 本專案為純離線渲染動態桌布，無需任何外部 API Key 或密鑰。

```bash
# 編譯 Debug APK
gradle assembleDebug

# 產出路徑
# app/build/outputs/apk/debug/app-debug.apk

# 透過 ADB 安裝至已連線的 Galaxy Z Fold 8
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Windows／雲端硬碟建置注意事項

- 建議將專案置於純英文、不含空白與雲端同步鎖定的本機路徑（例如 `C:\Dev\AbyssalJellyfishWallpaper`）下執行 Gradle 編譯，避免非 ASCII 路徑或雲端硬碟同步干擾建置快取。
