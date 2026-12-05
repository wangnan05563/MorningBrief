# T07201 共享元素过渡验收

## 结论

首页 Hero → 详情、迷你播放器 → 全屏播放器的封面/标题共享元素过渡已接入并真机通过。共享边界统一 360ms，落在 UI-02/UI-03 要求的 300–400ms；系统“减少动画”下直接切换，无飞入/放大。

- 首页 Hero 标题/封面 key：`hero-<episodeId>-title`、`hero-<episodeId>-cover`
- 详情标题/轮播/加载占位使用同一组 `hero-*` key
- 迷你播放器与全屏播放器使用 `player-<episodeId>-*` key
- 首页 Hero 封面采用 `renderInOverlay = false`，避免返回时放大浮层盖住 Hero 标题；详情目标页仍用默认浮层，进入时封面可完整展开

## 环境

- 设备：Samsung SM-G9980，Android 15，1080×2400（`wm size` override，物理 1440×3200）
- 包名：`com.morningbrief.app.debug`
- 后端：`127.0.0.1:8001`，`/api/health` 返回 `status=ok`；真机通过 `adb reverse tcp:8001 tcp:8001`
- 测试数据：`episode.id=100`，`2026-12-05`，标题“12月5日 · 今日要闻”，频道“游戏咨询”
- 设备动画：抓取慢放帧时临时 `animator_duration_scale=3`，结束后已恢复 `1`；减少动画用例设为 `0`

## 构建

```powershell
$env:JAVA_HOME='F:\Program Files\Android\jdk17\jdk-17.0.20.1+1'
$env:GRADLE_USER_HOME='D:\UserData\Data_Gradle'
cd D:\code\otherProjects\MorningBrief\apps\android
.\gradlew.bat :app:assembleDebug --console=plain
```

结果：`BUILD SUCCESSFUL`，APK 已安装到真机。

## 证据

| 文件 | 说明 |
| --- | --- |
| `home-hero.png` | 首页 Hero 与底部迷你播放器 |
| `detail-loading-shared.png` | 点击 Hero 后 300ms（3× 慢放）：封面从 Hero 位置向左展开，详情首帧已有同 key 占位 |
| `detail-loaded.png` | 详情数据到达，标题/轮播接管共享元素 |
| `home-back-shared.png` | 返回首页 700ms（3× 慢放）：封面回到 Hero 右侧，不再出现盖住标题的大浮层 |
| `player-shared.png` | 迷你播放器 → 全屏 300ms（3× 慢放）：封面从底部放大，标题同步过渡 |
| `player-full.png` | 全屏播放器落位 |
| `reduce-motion.png` | `animator_duration_scale=0`，点击 Hero 500ms 后详情已完整显示，无共享元素飞行 |
| `hero-crash10.log` | 首页 Hero 连续 10 次进入/返回后的 crash buffer，空文件 |
| `mini-crash10.log` | 迷你播放器连续 10 次展开/收起后的 crash buffer，空文件 |

## 稳定性与无障碍

- 首页 Hero：连续 10 次点击进入、系统返回，无崩溃；详情加载占位与数据态均正常。
- 迷你播放器：连续 10 次点击展开、返回，无崩溃；返回首页后迷你播放器恢复。
- Reduce motion：`Settings.Global.ANIMATOR_DURATION_SCALE=0` 时过渡时长归零，详情直接呈现。
- 语义节点抽查（`uiautomator dump`）：
  - 详情：标题“12月5日 · 今日要闻”节点数 1；封面为图片内容，无额外重复描述节点。
  - 播放器：标题“7月27日 · 游戏咨询”节点数 1；频道封面描述节点数 1，无重复播报节点。
- 慢放帧中封面边缘的白色圆角卡片来自频道图标素材自身的白色底卡与阴影，不是额外的共享元素副本；语义树只存在 1 个封面描述。

## 已知说明

- 详情加载占位使用 200dp 高的同 key 封面，保证数据未到达时目标页首帧就有共享元素；数据到达后由轮播无缝接管。
- 本次同时移除了详情轮播原先的 320ms 缩放/淡入（T07184 的临时动效），由共享元素过渡替代，避免两套动画叠加。
