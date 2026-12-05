# T07193 UI 入口验收：UX-08 / UI-02

- 执行日期：2026-12-05
- 设备：Android 模拟器 `mb_verify34`（AVD 根目录 `E:\avd`，Android 14，1080×2340）
- 应用：`com.morningbrief.app.debug`，debug APK
- 后端：本机隔离 8001，测试库中临时将 episode 100 置为 `2026-12-05`，用于首页 Hero 入口
- 网络：模拟器 `10.0.2.2:8001/api/v1/`，俘获门户探测指向本机 204 服务，确保网络状态为 validated

## UX-08 详情页操作分层

**入口路径**：今日 → 点击 Hero 卡「7月30日 · 今日要闻（备播）」→ 详情。

**实际结果：通过**

1. 详情首屏可见 `收藏`、`下载`、`更多` 三个次级操作，播放为整行 filled 主按钮（`ux08-detail-actions.png`）。
2. 下滑可见 `评论` 页签；点击后评论区显示 `评论 (0)` 与 `进入评论` 入口（`ux08-comments-section.png`）。
3. 点击 `进入评论` 打开评论页，标题 `评论`、`12 条 · 每页 5 条 · 本地原型`，评论列表和底部发布框可见（`ux08-comments-page.png`）。
4. 评论入口从详情页可发现，路径无额外弹层，满足「找到评论区并打开一条评论」的入口验收；评论数据为本地原型，未接生产评论接口。

## UI-02 首页 → 详情共享过渡

**入口路径**：今日 → Hero 卡 → 详情。

**实际结果：失败（已登记，转 T07201 处理）**

- 录屏：`ui02-home-detail.mp4`（1080×2340，screenrecord 6.82fps，时长 3.08s）。
- 当前实现为 `AnimatedContent` 的推入/淡入：`MainScaffold.kt` 第 244–248 行，enter `slideInHorizontally(tween(260))` + `fadeIn(tween(180))`，exit `slideOutHorizontally(tween(220))` + `fadeOut(tween(140))`。
- 与 UI-02 的差异：
  1. 过渡时长为 260ms，低于要求的 300–400ms；
  2. 封面未从首页卡片位置连续过渡到详情 Hero，只是整页推入 + 淡入，未使用 `SharedTransitionLayout`；
  3. 录屏帧率仅 6.82fps，无法可靠量测 300–400ms 的逐帧时长，但代码已足以判定不满足「封面共享 + 300–400ms」。
- 期望：T07201 使用 `SharedTransitionLayout` 建立首页 Hero 封面与详情 Hero 的 shared key，时长收敛到 300–400ms，并补减少动画与连续 10 次进出验证。

## 证据文件

- `ux08-detail-actions.png`：详情首屏主播放按钮 + 收藏/下载/更多。
- `ux08-comments-section.png`：详情评论区与「进入评论」。
- `ux08-comments-page.png`：评论页列表与发布框。
- `ui02-home-card.png`：首页 Hero 卡入口。
- `ui02-home-detail.mp4`：首页 Hero → 详情录屏。

## 结论

- UX-08：通过。
- UI-02：失败，原因与复现步骤已登记；共享元素过渡由 T07201 承接。
- T07193 的「每个入口有通过/失败结论与截图」已完成，可标记 verified。
