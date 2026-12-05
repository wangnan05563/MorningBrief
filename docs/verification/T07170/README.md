# T07170 TalkBack 焦点与 200% 字号验收

日期：2026-12-05
设备：`mb_clean_34`（Android 14 / API 34，Google APIs x86_64，Pixel 5，1080×2340）
应用：`com.morningbrief.app.debug`（debug APK）
环境：AVD home `E:\avd`，emulator `-no-window -gpu swiftshader_indirect`；后端已停，使用本地缓存。

## 1. TalkBack 焦点路径

开启 `com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService` 后，系统级焦点框可见。

1. 首页冷启动后，焦点框落在底部迷你播放器整条（`talkback-home-mini-focus.png`），content-desc 覆盖节目标题、播放/暂停、下一集。
2. 进入详情页后，焦点框落在顶部返回按钮；详情标题、离线提示、播放控制区均在焦点遍历顺序内（`talkback-detail-back-focus.png`）。
3. 在详情页点「播放」后进入「正在播放 0:02」，再点「暂停」停在 0:21/9:57；返回首页后焦点框仍回到迷你播放器，没有落到空白根节点。
4. 由迷你播放器打开全屏播放器后，焦点框落在顶部收起按钮，标题、进度条、播放/暂停、上一集/下一集、倍速/定时/队列均可见（`talkback-player-focus.png`）。

结论：首页 → 详情 → 播放 → 全屏播放器路径中未出现焦点丢失；返回后焦点可回到迷你播放器。

## 2. 200% 字号

`settings put system font_scale 2.0`，强制停止并重启应用。

- 首页：标题、日期、Hero 标签/标题/时间/推荐语均换行显示；Hero 卡被底部迷你播放器遮住时，列表可继续上滑，`开始听这期` 按钮完整可见（`font200-home.png`、`font200-home-scrolled.png`）。
- 详情：标题两行显示，离线提示完整；上滑后「正在播放」、进度、`暂停` 主按钮和收藏/下载/更多均完整可见（`font200-detail.png`、`font200-detail-scrolled.png`）。
- 全屏播放器：标题两行，进度与 `暂停`、倍速/定时/队列均可见（`font200-player.png`）。
- 未发现关键操作被裁切；极长标题按 Compose 默认换行/省略处理。

结论：200% 字号下关键内容与操作可达，通过。

## 复现命令

```powershell
$adb='F:\Program Files\Android\sdk\platform-tools\adb.exe'
& $adb -s emulator-5554 shell settings put secure enabled_accessibility_services com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService
& $adb -s emulator-5554 shell settings put secure accessibility_enabled 1
& $adb -s emulator-5554 shell settings put system font_scale 2.0
& $adb -s emulator-5554 shell am force-stop com.morningbrief.app.debug
& $adb -s emulator-5554 shell am start -n com.morningbrief.app.debug/com.morningbrief.app.MainActivity
```

## 备注

- 本机模拟器为 `-no-audio`，TalkBack 语音播报未做声学录制；以系统焦点框与无障碍节点顺序作为验收依据。
- 真机 USB 调试仍未建立（当前只有无线 ADB），本记录不声称 USB 真机通过。
