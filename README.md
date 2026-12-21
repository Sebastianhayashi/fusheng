# 聲境 · 手機版（Android）

電腦版「聲境 · 本地音樂播放器」的手機版。三頁左右滑：**音樂庫**、**播放**（封面、控制、隨聲歌詞）、**分析**（聲場與相位、採樣率、即時頻譜、時間頻譜圖）。深色紫配色照電腦版。

## 功能

- **播放**：自己用 MediaExtractor + MediaCodec 解碼、AudioTrack 以檔案原本的採樣率、32 bit 浮點送出（24 bit FLAC 不會先被砍成 16 bit）。支援手機能解的格式（FLAC、WAV、AIFF、MP3、AAC/ALAC、Ogg、Opus…）。背景播放、通知列和藍牙耳機按鍵控制、拔耳機自動暫停、來電／導航語音時讓路。循環（關／全部／單曲）、隨機、音量。記得上次播到哪。
- **音樂庫**：讀手機的媒體庫（MediaStore），可搜尋歌名／歌手／專輯／檔名，依歌名、歌手、加入時間、資料夾排序。
- **歌詞**：先用檔案自己的歌詞（FLAC/Ogg 的 LYRICS、MP3 的 USLT/SYLT、M4A 的 ©lyr、同資料夾同名 .lrc），沒有才上網。上網這段是懸浮歌詞 1.7.1 的 `core/` 原封不動搬過來（網易雲 → QQ音樂 → 酷狗 → LRCLIB、同名不同歌手不收、純文字歌詞估時間、逐字填色、翻譯／羅馬音對齊、快取、本曲時間偏移），兩個 App 抓到的結果一致。點一句跳到那裡；選單有提前／延後 0.5 秒、手動搜尋、重新搜尋、翻譯／羅馬音／逐字開關、來源優先順序。
- **聲場與相位**：播放中直接拿正在播的左右聲道 PCM 算（不是 Android 的 Visualizer）。極座標相位分布（上＝同相、左右＝單邊、下＝反相）、相關度表、左右相關度、側向能量占比、左右能量平衡、L/R dBFS、相關度隨時間（600 格，點選跳轉、跳到最低相關處、平均／最低／負相關格占比）。「整首抽樣分析」在背景把整首每格各解碼一小段來算，不影響播放。
- **採樣率分析**：檔案＝直接讀檔頭（FLAC STREAMINFO、WAV/RF64、AIFF、MP3、Ogg Opus/Vorbis，M4A 交給系統解析）；裝置＝系統輸出採樣率、播放器送出的格式、輸出裝置，會說明有沒有被重新取樣。
- **即時頻譜**：0 – 奈奎斯特頻率、-100 ~ 0 dB；**時間頻譜圖**：最近約 30 秒。

## 權限

- 讀取音樂（必要）、通知（播放控制列）、網路（抓歌詞）。
- 讀同資料夾的 `.lrc`：Android 11 起 App 只能讀音樂檔本身，要讀 .lrc 得在「歌詞選單 → 允許讀取同資料夾的 .lrc 檔」開「所有檔案存取權」。不開也行，只是改用內嵌歌詞或網路歌詞。

## 編譯

和懸浮歌詞一樣不用 Gradle：`./build.sh`（aapt2 → javac → dx → zipalign → apksigner，最後跑 JVM 測試）。
需要的工具寫在 build.sh 開頭；javac 用的 API 35 類別可以是正式的 android.jar，或 Maven Central 上 Robolectric 的 `android-all:15-robolectric-*` jar。
`keystore/debug.jks` 是這個 App 專用的除錯簽章（密碼 android），之後的新版用同一把簽，才能直接覆蓋安裝。

## 測試

- `tools/jvmtest/`：懸浮歌詞原本的核心測試（437 項）＋播放器的頻譜、相關度、相位、PCM 轉換、檔頭與內嵌歌詞解析（92 項），`build.sh` 會自動跑。
- `tools/robotest/`：用 Robolectric 在電腦上把三頁畫面實際畫出來的冒煙測試（Maven 專案；`androidx/test` 底下是為了在連不到 Google Maven 的環境跑而寫的最小替身，不會進 App）。

## 程式結構

```
app/src/main/java/tw/colin/
  floatlyrics/core/        懸浮歌詞 1.7.1 的歌詞引擎（未修改）
  shengjing/
    MainActivity.java      三頁畫面、迷你播放列、選單
    PlayerService.java     播放佇列、MediaSession、通知、音訊焦點、整首分析
    LyricsController.java  本機歌詞優先，再接懸浮歌詞引擎（接法同 LyricService）
    Library.java / Song.java  媒體庫
    audio/                 AudioEngine（解碼＋AudioTrack）、PcmRing、PcmConvert
    analysis/              FFT、頻譜、相關度／相位、播放中分析、整首抽樣分析
    meta/                  檔頭解析（AudioFileInfo）、內嵌歌詞（TagLyrics）
    ui/                    分頁、相位圖、相關度表／時間條、頻譜、時間頻譜圖、歌詞
```
