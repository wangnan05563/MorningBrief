# Android UI V2 五页高保真稿 · 评审记录

- 基线：`docs/product/android-ui-v2/MorningBrief-Android-UI-V2-Final-PRD.md` + `MorningBrief-Android-UI-V2-Final-Demo.html`
- 视口：390×844（单文件 DEMO 手机壳内截图，2× 输出）
- 状态：五页视觉与降级态完成 AI 自检；正式视觉签收仍以项目负责人确认为准。

## 页面与证据

| 页面 | 截图 | 核心状态 | 降级/边界 |
| --- | --- | --- | --- |
| 首页 | `screenshots/01-home.png` | 问候、搜索、频道筛选、Hero、继续收听、精选、迷你播放器、三 Tab | 空列表显示空态；离线隐藏未下载操作 |
| 频道更新 | `screenshots/02-updates.png` | 二级 Tab、我的偏爱/全部筛选、继续播放、排序/队列、4 张更新卡、进度环 | 历史视图隐藏继续卡；加载失败显示重试 |
| 详情 | `screenshots/03-detail.png` | 返回、分享/更多、标题元信息、封面、播放条、收藏/队列/下载/评论、概览正文 | 离线时下载按钮改为已下载；评论仅在线 |
| 设置 | `screenshots/04-settings.png` | 账户同步卡、外观（主题分段/动态色）、播放、下载存储分组 | 动态色关闭/Android 12 以下回退品牌色 |
| 我的 | `screenshots/05-profile.png` | 夜空 Hero、头像、四项统计、分类 Tab、5 快捷入口、白卡操作行 | 未登录隐藏同步徽标；空订阅显示引导 |

## AC 映射

- AC-03 返回来源页：Playwright 实测首页→详情→首页、频道更新→详情→频道更新。
- AC-04/05 横滑切条与下滑返回：Final DEMO 手势脚本已通过（>64dp / >82dp 阈值）。
- AC-11 设置分组：外观/播放/下载存储/隐私/关于/危险操作均可见。
- AC-12 主题持久化：`mb-final-settings.js` 切换后 reload 仍保持。
- AC-13 动态色：普通控件随色、Hero 保持品牌色；关闭回退固定品牌。

## 自检结论

- 五页均从同一 Final DEMO 截取，无第二套样式来源。
- 页面无外链字体/图片，单文件可离线渲染。
- Playwright 主流程、设置持久化、手势返回均通过，控制台 0 error。
- 待人工确认项：视觉签收人签字、品牌封面素材替换（当前为渐变占位）。
