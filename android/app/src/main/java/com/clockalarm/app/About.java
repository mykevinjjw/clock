package com.clockalarm.app;

/** 「關於」頁的文字：授權聲明、原始碼說明、使用的套件。內容與電腦版 About.cs 相同。 */
public final class About {
    private About() {}

    static final String SOURCE = "https://github.com/" + Updater.REPO;

    static final String MIT =
        "MIT License\n\n"
        + "Copyright (c) 2026 kevinjj\n\n"
        + "Permission is hereby granted, free of charge, to any person obtaining a copy "
        + "of this software and associated documentation files (the \"Software\"), to deal "
        + "in the Software without restriction, including without limitation the rights "
        + "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell "
        + "copies of the Software, and to permit persons to whom the Software is "
        + "furnished to do so, subject to the following conditions:\n\n"
        + "The above copyright notice and this permission notice shall be included in all "
        + "copies or substantial portions of the Software.\n\n"
        + "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR "
        + "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, "
        + "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE "
        + "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER "
        + "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, "
        + "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE "
        + "SOFTWARE.";

    static String text(String version) {
        return "鬧鐘 " + version + "\n"
            + "Copyright (c) 2026 kevinjj\n\n"
            + "【授權聲明】\n"
            + "本程式以 MIT 授權釋出：可以免費使用、複製、修改、散布，包括商業用途；"
            + "散布時須保留下方的版權與授權聲明。本程式「按現狀」提供，不附任何保證，"
            + "作者不對使用本程式造成的任何損失負責。以下英文原文為正式條款：\n\n"
            + MIT + "\n\n"
            + "【原始碼】\n"
            + "完整原始碼公開在 GitHub：\n" + SOURCE + "\n"
            + "・手機版（Android，Java）在 android 資料夾；電腦版（Windows，C# + WPF）在 native 資料夾\n"
            + "・每個版本都有對應的 Git 標籤（例如 v" + version + "），可以自己從原始碼建置\n"
            + "・電腦版由 GitHub Actions 從原始碼自動建置後發布\n"
            + "・手機版 APK 都用同一把金鑰簽章；App 內更新只接受簽章相同的 APK\n\n"
            + "【使用的套件】\n"
            + "・沒有使用任何第三方函式庫，沒有廣告，也沒有追蹤或統計程式\n"
            + "・手機版：只用 Android 系統內建的功能（Android SDK）\n"
            + "・電腦版：只用 Windows 內建的 .NET Framework 4.8 與 WPF\n"
            + "・電腦安裝版的安裝精靈：Inno Setup（Copyright (C) Jordan Russell 與 Martijn Laan，依 Inno Setup 授權使用）；"
            + "繁體中文介面翻譯由 Enfeng Tsao、Samuel Lee 提供\n"
            + "・鈴聲全部由程式即時合成，沒有使用錄音檔；介面使用系統字型\n\n"
            + "【網路與資料】\n"
            + "・鬧鐘資料只存在這台裝置上\n"
            + "・只有兩種連線：向 GitHub 檢查更新（可以在設定關掉），以及在同一個區網內和其他裝置同步關鬧鐘\n"
            + "・不會傳送任何個人資料";
    }
}
