# Countdown46

46 秒倒數計時 Android App（v1.9 source）。

- 自訂倒數秒數（1–999 秒，預設 46 秒）
- 倒數結束送出 6 次通知（每次間隔 0.5 秒，響鈴＋震動），之後自動重新開始倒數
- 顯示循環次數（每次開啟 App 從 0 開始）
- OSD 模式：只顯示倒數數字、其餘全黑，觸摸數字回復
- 倒數中按鈕變為「結束程式」

## 建置
需要 JDK 17 與 Android SDK（platform 34 / build-tools 34.0.0），執行 ./build.sh 產出 APK（需自備 debug.keystore 簽名）。
