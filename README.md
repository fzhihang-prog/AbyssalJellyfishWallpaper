# Abyssal Biolume — Galaxy Z Fold 8 水母動態桌布

參考 Google Antigravity「Abyssal Biolume」深海生物發光主題所開發的原生 Android 動態桌布（`WallpaperService`），專為 **Samsung Galaxy Z Fold 8** 摺疊雙螢幕、120Hz LTPO AMOLED 顯示與 Material You 動態取色最佳化。

## 核心特色

- **原生動態桌布架構**：完整保留 Samsung One UI 摺疊工具列（Taskbar）、多視窗與多工手勢，支援同時套用於主畫面與鎖定畫面。
- **Fold 8 摺疊／展開雙螢幕自適應構圖**：
  - **封面螢幕（5.5 吋、10:16）**：聚焦 3 隻分層水母與俐落焦散光束，保持桌面圖示區簡潔清晰。
  - **展開內頁（7.6 吋、4:3）**：平順過渡至 7 隻水母全景深海構圖，並於中軸摺痕兩側均衡分佈。
- **4 組深海生物光色盤＋Material You 動態取色**：
  - 內建 `Abyssal Biolume`、`AMOLED 極黑深淵`、`珊瑚紫光海溝`、`極光冰藍深海`，透過 `WallpaperColors` 即時同步系統配色。
- **主畫面滑頁視差＋陀螺儀 3D 景深**：
  - 支援滑動桌面分頁的多層景深視差，以及具備自動握持角度歸零（Auto-Recentering）與旋轉軸對應的陀螺儀 3D 感應。
- **LTPO 120Hz 與 AMOLED 省電控制**：
  - 透過 `Surface.setFrameRate()` 配合 LTPO 螢幕動態調整更新率（120Hz / 60Hz / 30Hz）、支援 AMOLED 純黑深海底色、低電量（≤ 20%）或省電模式自動降載至 30Hz，螢幕隱藏立即釋放繪圖與感測器資源。

## 建置與安裝

詳細開發環境與工具版本請參閱 [GEMINI.md](GEMINI.md)。

```bash
# 編譯 Debug APK
gradle assembleDebug

# 透過 ADB 安裝至 Galaxy Z Fold 8
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
