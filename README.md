# 鬧鐘

一款同時有 **Windows 桌面版** 和 **Android 版** 的鬧鐘 App。兩個版本都是原生程式（不是網頁包裝）：Windows 版用 C# / WPF，Android 版用 Java。

## 下載

到 [Releases](../../releases) 下載最新版本（[Code signing policy](#code-signing-policy)）：

| 檔案 | 平台 | 需求 |
| --- | --- | --- |
| `Clock-Setup-x.y.z.exe` | Windows（安裝版） | 一般的安裝精靈（Inno Setup）：選擇位置、桌面捷徑、開機啟動；預設裝到 `%LOCALAPPDATA%\Programs\鬧鐘`（不需要系統管理員），可在 Windows「設定 → 應用程式」解除安裝 |
| `Clock-Portable-x.y.z.exe` | Windows（便攜版） | 免安裝，直接執行；鬧鐘與設定存在 exe 旁邊的「鬧鐘資料」資料夾，可以整個放進隨身碟帶著走 |
| `Clock-x.y.z.apk` | Android | Android 11 以上 |

Windows 版需要 Windows 10 / 11 與 .NET Framework 4.8（缺少時會自動下載安裝）。便攜版的判斷：檔名含 `Portable`，或 exe 旁邊有「鬧鐘資料」資料夾。安裝程式由 [installer/clock.iss](installer/clock.iss) 建置。

## 功能

### 共通

- 多組鬧鐘：標籤、重複星期（一次／平日／週末／每天／自訂）、各自的鈴聲與音量
- 貪睡：可設定貪睡分鐘數，以及每個鬧鐘最多貪睡幾次（或不能貪睡）
- 溫和喚醒：音量從小慢慢變大
- 跳過下一次：只略過最近一次，之後照常響
- 計時器、碼錶（可計圈）
- 內建鈴聲全部由程式即時合成，沒有使用任何錄音：
  - 強力叫醒：傳統電子鬧鐘、傳統雙鈴鬧鐘、消防警鈴、刺耳警報、急促警笛、防空警報、潛艇警報
  - 一般：Windows 風、晨間木琴、清脆木琴、漸升音階、數位和弦、經典嗶嗶、電子鬧鈴、清脆鈴鐺、晨光旋律、柔和風鈴、清晨鳥鳴
- 匯入自己的音樂檔當鈴聲
- **區網遠端關鬧鐘**（預設關閉）：同一個 Wi-Fi／區網、配對碼相同的電腦和手機
  - 任何一台在響時，其他台會跳出「某某正在響」，不用設鬧鐘也能直接遠端「關閉」或「貪睡」
  - 兩台設了同時間的鬧鐘時，在一台關掉，另一台也會跟著關
  - 手機開啟後會有一個常駐通知「區網同步中」，用來在背景接收
- 接著耳機時可以選鈴聲從耳機和喇叭一起、只從耳機或只從喇叭
- 自動更新：同意後每天從 GitHub 檢查新版，有新版會先詢問；也可以在設定按「檢查更新」。可選擇接收 beta 版
- 主畫面只顯示鬧鐘，設定收在右上角 ⚙
- 主題顏色可以換

### Windows 版

- 無邊框深色視窗，拖曳上方分頁列移動；關閉時收到系統匣，繼續在背景計時
- 開機自動啟動
- 自動檢查 .NET Framework 4.8：舊電腦缺少時，詢問後自動從微軟下載安裝，裝好會重新開啟鬧鐘（Windows 10 1903 之後與 Windows 11 已內建，不會出現）
- **從睡眠喚醒**：用 Windows 喚醒計時器，電腦睡眠時也會在鬧鐘前醒來
- 響鈴時全螢幕、滑動關閉；可以暫時關掉副螢幕
- 鎖定畫面通知：電腦鎖定時直接在鎖定畫面按「關閉」就能關掉鬧鐘
- 鬧鐘音量就是電腦的實際音量：響鈴時把系統音量調到設定值（並解除靜音），關掉後恢復原本音量
- 也可以選 Windows 本身附的鬧鐘／鈴聲（`C:\Windows\Media`）
- 存檔防斷電：先寫暫存檔再替換，並保留 `.bak` 備份，檔案壞掉會自動從備份還原

### Android 版

- 精確鬧鐘，重開機、更新 App、改時區後自動重新排程
- 響鈴時在鎖定畫面上直接跳出全螢幕畫面；正在用手機時也會跳出
- 編輯鬧鐘用系統的時鐘錶盤選時間
- 鬧鐘卡片往右滑開／關、往左滑刪除（可以復原）
- 從手機內建時鐘 App 匯入鬧鐘（三星時鐘可讀完整清單；其他手機只能讀「下一個鬧鐘」）
- 當機時會記錄錯誤內容，下次開啟可以直接複製回報

#### 第一次使用請允許

- **通知**：響鈴畫面需要它才能在鎖定畫面跳出
- **顯示在其他應用程式上層**：正在用手機時才能跳出響鈴畫面
- **不受電池最佳化限制**：避免系統在背景把 App 關掉，鬧鐘才不會漏響

## 從原始碼建置

### Windows 版

不需要安裝任何 SDK，使用 Windows 內建的 C# 編譯器（.NET Framework 4.8）：

```powershell
powershell -File native\build.ps1
```

輸出：`native\bin\Clock.exe`

資料存在 `%APPDATA%\ClockAlarm`（設定、鬧鐘、匯入的音樂），產生的鈴聲檔放在 `%LOCALAPPDATA%\ClockAlarm`。

### Android 版

需要 JDK 17 以上（可用 Android Studio 附的 `jbr`）和 Android SDK（compileSdk 35）：

```powershell
cd android
gradle assembleRelease
```

輸出：`android\app\build\outputs\apk\release\app-release.apk`

> 目前正式版是用建置電腦上的 debug 金鑰簽署。之後的版本也必須用同一把金鑰簽署，才能直接覆蓋安裝而不會清掉鬧鐘資料。

## 專案結構

```
native/          Windows 版（C# / WPF）
  src/           程式碼
  xaml/          介面（內嵌成資源）
  build.ps1      建置腳本
android/         Android 版（Java，無第三方函式庫）
build/           圖示
scripts/         產生圖示的腳本
```

## 移除

**安裝版**：在 Windows「設定 → 應用程式」找到「鬧鐘」解除安裝。會移除程式、捷徑、開機啟動與備援排程，最後詢問要不要一起刪除鬧鐘資料（預設保留）。

**便攜版**：

1. 在設定裡關掉「開機自動啟動」，然後從系統匣結束鬧鐘（會一併移除工作排程器裡的「鬧鐘 備援啟動」）
2. 刪除 exe 和旁邊的「鬧鐘資料」資料夾

Android 版直接解除安裝即可。

## 會變更的系統設定

- 響鈴時暫時調整系統音量並解除靜音，關掉鬧鐘後恢復（可在設定中選擇是否調到最大）
- 開啟「從睡眠喚醒」時，設定 Windows 喚醒計時器讓電腦在鬧鐘前醒來
- 開啟「響鈴時關掉副螢幕」時，暫時切換成只用主螢幕，關掉鬧鐘後恢復
- 開啟「開機自動啟動」時，在目前使用者的登錄檔 Run 機碼加入一個項目
- 註冊鎖定畫面通知用的 App ID（`HKCU\Software\Classes\AppUserModelId\ClockAlarm.Clock`）

## Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by [SignPath Foundation](https://signpath.org)

Windows 版的 `Clock.exe` 由 [GitHub Actions](.github/workflows/build.yml) 從本儲存庫的原始碼自動建置，再送到 SignPath 簽章；每次正式發布都需要人工核准。

- Committers and reviewers: [mykevinjjw](https://github.com/mykevinjjw)
- Approvers: [mykevinjjw](https://github.com/mykevinjjw)

## Privacy policy

This program will not transfer any information to other networked systems unless specifically requested by the user or the person installing or operating it.

（會連網的情況只有以下幾種，且都要使用者自己開啟或同意：

1. 開啟「區網同步關鬧鐘」後，在本機區網內用 UDP 廣播（port 47321）送出「正在響／已停止／關閉／貪睡」、響鈴時間、鬧鐘標籤和裝置名稱，訊息以配對碼簽章，不會送到網際網路。
2. Windows 版偵測到缺少 .NET Framework 4.8 並經使用者同意後，從微軟官方網站下載安裝程式，適用 [Microsoft 隱私權聲明](https://privacy.microsoft.com/privacystatement)。
3. 使用者同意「自動檢查更新」或按下「檢查更新」時，連到 GitHub（api.github.com）讀取本專案的 Releases 清單，同意更新後下載新版檔案；不會送出鬧鐘內容或個人資料，適用 [GitHub 隱私權聲明](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement)。可以隨時在設定關閉。）

## 授權

[MIT License](LICENSE)

## 版本紀錄

### 1.2.0

整合 1.2.0-beta.1 ～ beta.9 的改動：

- 新增自動更新：同意後每天從 GitHub 檢查新版，有新版先詢問再下載安裝；設定裡可手動「檢查更新」、選擇接收 beta 版
- 選時間可以滑動：電腦版在數字上按住上下拖曳；手機版預設改成滾輪（可切回錶盤）
- 電腦版分成安裝版（Inno Setup 安裝精靈，可從 Windows 設定解除安裝）與便攜版（資料放在 exe 旁邊的「鬧鐘資料」）
- 電腦版：新增備援排程，程式被關掉或當掉時，Windows 工作排程器會在鬧鐘前 2 分鐘把程式叫起來（可喚醒睡眠中的電腦）
- 電腦版：開機自動啟動改用「啟動」資料夾捷徑；再開一次程式時視窗會跳到最前面
- 手機版：接著耳機選「耳機和喇叭都響」時兩邊都會響；修正滾輪選時間存檔後分鐘變成 00；修正對話框沒有底色
- 手機版：更新改用瀏覽器下載 APK，不再要求「安裝應用程式」權限

### 1.2.0-beta.9（預覽版）

- 安裝版改用一般的安裝精靈（Inno Setup，繁體中文）：可選安裝位置、桌面捷徑、開機啟動；解除安裝時詢問是否保留鬧鐘資料。從 beta.8 的安裝版直接覆蓋安裝即可
- 安裝版的自動更新改用新的安裝程式靜默更新，Windows「應用程式」裡的版本號會跟著更新

### 1.2.0-beta.8（預覽版）

- 電腦版分成安裝版（Clock-Setup）與便攜版（Clock-Portable）：安裝版裝到 %LOCALAPPDATA%\Programs\鬧鐘，有開始功能表／桌面捷徑，可從 Windows 設定解除安裝；便攜版資料放在 exe 旁邊的「鬧鐘資料」
- 設定頁的版本號標示安裝版或便攜版

### 1.2.0-beta.7（預覽版）

- 電腦版：程式在背景執行時再開啟一次，視窗會跳到最前面，不再被壓在其他視窗下面

### 1.2.0-beta.6（預覽版）

- 手機版：接著耳機選「耳機和喇叭都響」時，改成分別指定喇叭和耳機各播一份，不再交給系統分配（三星手機原本可能兩邊都沒聲音）

### 1.2.0-beta.5（預覽版）

- 手機版：修正用滾輪選時間（特別是直接打字輸入分鐘）存檔後分鐘變成 00

### 1.2.0-beta.4（預覽版）

- 電腦版：新增備援排程。每次排好下一個鬧鐘，也會在 Windows 工作排程器登記「鬧鐘前 2 分鐘啟動鬧鐘程式」（可喚醒睡眠中的電腦）；程式被關掉或當掉時仍會照常響。自己從選單結束程式時會移除\n- 電腦版：開機啟動或備援排程再開一次時，不會把已經在跑的視窗叫出來

### 1.2.0-beta.3（預覽版）

- 電腦版：開機自動啟動改用「啟動」資料夾捷徑（有些 Windows 11 會略過登錄檔的啟動項目），舊設定自動轉換
- 手機版：更新改成用瀏覽器下載 APK，App 不再要求「安裝應用程式」權限（避免被 Play 安全防護封鎖）
- 手機版：修正對話框沒有底色、文字和背後畫面疊在一起

### 1.2.0-beta.2（預覽版）

- 選時間可以滑動：電腦版在數字上按住上下拖曳；手機版預設改成滾輪（可切回錶盤）

### 1.2.0-beta.1（預覽版）

- 新增自動更新：同意後每天從 GitHub 檢查新版，有新版先詢問再下載安裝；設定裡可手動「檢查更新」、選擇接收 beta 版

### 1.1.1

- 新增「接著耳機時鈴聲從」設定：耳機和喇叭一起響、只從耳機、只從喇叭（電腦和手機都有）
- 手機從內建時鐘匯入：三星時鐘讀不到清單時改讀「下一個鬧鐘」，並可「複製診斷資訊」回報問題

### 1.1.0

- 新增區網遠端關鬧鐘：同一個區網、配對碼相同的裝置，任何一台在響時其他台會跳出提示，可以直接遠端關閉或貪睡
- 兩台設了同時間的鬧鐘時，在一台關掉或貪睡，另一台也會跟著處理
- 設定收進右上角 ⚙，主畫面只留鬧鐘

### 1.0.0

第一個正式版本。
