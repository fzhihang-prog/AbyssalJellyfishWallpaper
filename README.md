# Kurage Ocean ASCII — Galaxy Z Fold 8 水母動態桌布

延續個人 Antigravity **Kurage Ocean Theme** 視覺語彙所開發的原生 Android 動態桌布（`WallpaperService`），以深海暗底終端藍圖網格結合即時單寬字元（` .:;to%SX#8@`）ASCII Art 發光水母，專為 **Samsung Galaxy Z Fold 8** 摺疊雙螢幕、120Hz LTPO AMOLED 與 Material You 動態取色最佳化。

## 核心特色

- **即時 ASCII Art 水母光柵引擎**：將 3D 脈動傘膜、半透明中空內腔、放射脈絡、流體口腕與觸手即時投影至單寬字元密度場（` .:;to%SX#8@`），搭配生物螢光底暈、4×3 終端機藍圖格線與漂浮微粒（`::`）。
- **四組 Kurage 官方色盤＋Material You 動態取色**：
  - `Kurage`（預設雙色：`#67E8F9` 青藍 ＋ `#A78BFA` 紫羅蘭，背景 `#07090E`）
  - `Kurage Auto`（深海青藍：`#5EEAD4` ＋ `#38BDF8`，背景 `#060A0F`）
  - `Kurage Think`（深邃紫羅蘭：`#A78BFA` ＋ `#C4B5FD`，背景 `#08070F`）
  - `AMOLED 純黑`（`#000000` 極致純黑省電底色＋青紫雙色霓虹 ASCII）
- **Galaxy Z Fold 8 摺疊雙螢幕自適應**：
  - 封面螢幕（5.5 吋 10:16）：聚焦 2 隻主要 ASCII 水母與精煉字元網格。
  - 展開內頁（7.6 吋 4:3）：自動延展為左右對稱的全景 ASCII 水母群，中央留白避開摺痕並確保桌面圖示與小工具清晰易讀。
- **滑頁視差＋陀螺儀 3D 景深＋LTPO 120Hz 省電**：
  - 支援主畫面滑頁視差、自動歸零陀螺儀 3D 感應、ASCII 字元尺寸調整、`Surface.setFrameRate()` 動態更新率（120Hz／60Hz／30Hz）與低電量（≤ 20%）自動降載。

## 建置與安裝

詳細環境與工具版本請參閱 [GEMINI.md](GEMINI.md)。

```bash
# 編譯 Debug APK
gradle assembleDebug

# 透過 ADB 覆蓋安裝至 Galaxy Z Fold 8
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
