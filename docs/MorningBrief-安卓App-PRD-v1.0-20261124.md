# MorningBrief 安卓 App 产品需求文档（PRD）

| 项目 | 内容 |
| --- | --- |
| 文档编号 | MB-PRD-AND-001 |
| 文档名称 | MorningBrief 安卓 App 产品需求文档 |
| 版本 | V1.0（评审稿） |
| 编写日期 | 2026-11-24 |
| 文档状态 | 待评审 |
| 适用版本 | Android App V1.0（M0～M3） |
| 关联任务 | T06335「安卓App PRD编写：竞品调研与构建流程复用」 |
| 上游文档 | 《需求规格说明书》V1.2、《概要设计说明书》V1.6、《需求规格说明书-小程序功能补充》、《需求规格说明书-小程序多频道适配》 |
| 代码基线 | `apps/miniprogram`（18 个页面）、`backend/app/routers/api`（C 端 33 个路由装饰器） |
| 工程参考 | `D:\code\otherProjects\AirMirror`（Apache-2.0，仅复用构建/发布工程资产，不复用业务代码） |

> **阅读说明**：本文中的「必须 / 建议 / 可选」分别对应 P0 / P1 / P2。P0 为 V1.0 上线门槛，P1 为目标版本内的增强项，P2 为后续版本储备。所有验收标准均以「可观察、可测试」为准，不使用「体验良好」这类不可验证表述。

---

## 0. 摘要（给决策者）

**一句话定位**：把 MorningBrief 从「微信里打开即听」升级为「装进手机、锁屏能听、没网能听、上车能听」的安卓原生音频 App。

**三条核心结论**

1. **技术路线选原生 Kotlin，不选 Flutter / Capacitor。** 本产品的核心竞争力是后台连续播放、离线下载、通知栏/锁屏/蓝牙控制和低功耗；这些能力在 Android 上依赖 `MediaSessionService`、`ExoPlayer`、`WorkManager` 与前台服务类型声明，原生方案的确定性和可测试性最高。小程序 18 个页面的业务逻辑无法直接复用，跨平台方案只能复用 UI 层，收益不足以抵消音频链路的风险。
2. **账号采用「游客本地 + 6 位配对码绑定小程序账号」，不强制微信开放平台登录。** 现有后端用户主键是微信 `openid`，Android 无法直接调用 `wx.login`；申请微信开放平台 App 登录需要额外资质与 UnionID 改造。配对码方案让用户在已登录的小程序里输入 6 位码，即可把 App 设备绑定到原账号，收藏、进度、课程学习记录无缝延续，且不需要新增第三方资质。
3. **工程化直接复用 AirMirror 的「版本号 + 构建 + 一键发布」骨架。** 复用 `scripts/build.ps1`、`scripts/release.ps1`、`versionPatch=YYYYMMDD-NNN`、`versionCode=日期后 6 位×1000+序号`、`release/` 产物收敛、`.build-state` 序列状态、`aapt dump badging` 复核与失败回滚。业务代码、UI、协议不跨项目复用。

**V1.0 P0 范围**

- 今日节目、频道切换/偏爱、节目详情、全屏播放器、播放队列
- 原生后台播放、媒体通知、锁屏/耳机/蓝牙控制
- 离线下载中心（单集/整课批量、断点续传、仅 Wi-Fi、空间管理）
- 更新历史、最近播放、收藏、搜索、课程/有声书章节与进度
- 我的、收听统计、设置、评论、反馈、协议/隐私、删除数据
- 游客模式、配对码登录、多端进度/收藏同步
- 首启引导、权限申请、应用内更新、崩溃兜底
- 构建打包、一键发布、CI 门禁

**V1.0 不做**

- iOS / 鸿蒙原生 / 平板专属布局（P2 评估）
- 视频、直播、用户内容发布、社交信息流
- 付费会员、广告 SDK、电商
- 自建内容生产/审核后台（沿用现有生产端）
- 微信开放平台 App 直接登录（P1 可选，取决于资质）

**关键成功指标（上线后 90 天）**

| 指标 | 目标 | 口径 |
| --- | --- | --- |
| 启动到可播放（暖启动 P50） | ≤ 1.2 s | 中端机（Android 12、4 GB RAM），本地有 token 与首页缓存 |
| 冷启动到首屏（P50 / P95） | ≤ 2.0 s / 3.5 s | 首次安装后第二次启动起统计 |
| 音频起播（Wi-Fi P95） | ≤ 1.5 s | 点击播放到首帧音频可听 |
| 后台播放 1 小时耗电 | ≤ 4%（屏幕关闭、蓝牙关闭） | 代表机型实测，飞行模式除外 |
| 下载成功率 | ≥ 98% | 单集下载完成数 / 发起数（弱网单列） |
| 崩溃自由用户 | ≥ 99.5% | crash-free users |
| ANR 率 | ≤ 0.3% | ANR 次数 / 启动次数 |
| 7 日留存 | ≥ 30% | 新增设备次日回访口径 |
| 小程序老用户绑定率 | ≥ 40%（30 天内） | 触达用户中完成配对码绑定比例 |

---

## 1. 产品概述

### 1.1 背景

MorningBrief 是一套「抓取 → AI 改写 → 语音合成 → 拼接混音 → 人工审核 → 定时发布」的全自动语音节目生产系统，听众端目前只有微信小程序。小程序覆盖了完整收听闭环：首页/播放、队列、下载、收藏、历史、搜索、频道订阅、课程学习、反馈与数据删除，共 18 个页面、3 类频道（新闻资讯 `news` / 课程 `course` / 有声读物 `audiobook`）。

但微信小程序在音频场景存在结构性上限：

- **后台播放受微信宿主约束**：锁屏、切后台、蓝牙耳机、车载系统的控制能力有限，长音频连续播放的稳定性不可控。
- **离线能力弱**：下载依赖 `wx.saveFile` 的本地持久目录与存储配额，无法做批量课程下载、断点续传、空间治理和离线库管理。
- **通知触达弱**：只能依赖订阅消息，用户授权一次只能触达一次，无法形成稳定的新节目提醒。
- **性能与交互受限**：双线程渲染、页面栈限制、无法使用原生媒体通知、无法做启动预加载与复杂手势。
- **分发受限于微信**：无法进入手机桌面、应用商店、车载与穿戴场景。

因此，安卓 App 不是「把小程序页面搬过去」，而是围绕「连续收听」重做一层原生容器：保留内容与账号资产，补上后台、离线、通知、车载与性能能力。

> **关于任务描述中的竞品示例**：T06335 描述里举例「屏幕镜像、远程控制」，与本产品品类不符；本 PRD 的竞品调研按「播客 / 有声书 / 课程音频」品类执行。`AirMirror` 仅作为构建打包与一键发布的工程参考，不作为功能对标对象。

### 1.2 产品定位与核心价值

**定位**：一款「每天 10 分钟、打开就听、闭上屏也不断」的 AI 语音节目 App。

**核心价值（按优先级）**

1. **连续听**：从通勤到下车、从手机到耳机/车机，播放不中断，进度不丢失。
2. **离线听**：地铁、飞机、地下车库无网络也能听；课程可以一次下载整门。
3. **省心听**：新节目自动就绪、听完自动清理、睡眠定时淡出，不需要用户管理文件。
4. **跨端 continuity**：与微信小程序共享账号、收藏、进度、课程学习记录，换端不换体验。
5. **内容不变**：新闻早报、每日听书、课程学习三类频道的内容生产与审核口径完全沿用现有系统。

### 1.3 目标用户与典型场景

| 用户群 | 占比（现有画像） | 核心诉求 | 对 App 的要求 |
| --- | --- | --- | --- |
| 通勤白领 | 约 50% | 地铁/公交碎片时间听完一期；换乘、进电梯不中断 | 后台播放、断点续播、离线缓存、锁屏控制 |
| 驾驶人群 | 约 20% | 开车时不便操作屏幕，需要语音/方向盘/车机控制 | Android Auto（P1）、蓝牙按键、自动连播、大触控区 |
| 中老年用户 | 约 20% | 更适应「听」而不是「读」，操作路径要短 | 大字号、少层级、明显播放按钮、避免复杂手势 |
| 内容消费者/学习者 | 约 10% | 追更、收藏、课程章节学习、做笔记 | 订阅、收藏、课程进度、倍速、书签、文稿 |

**典型场景**

- **07:00 通勤**：打开 App，首页直接续播昨天没听完的节目；地铁无信号时自动切离线文件。
- **08:30 下车**：耳机摘下，播放暂停并记住位置；到公司打开小程序，进度已同步。
- **21:00 睡前**：开启 30 分钟睡眠定时，音量渐弱后暂停；次日早晨通知新一期已就绪。
- **周末学习**：把整门课程批量下载，按章节顺序听，学完打勾，进度回传后端。
- **长途驾驶**：手机连车机，通过 Android Auto 选节目、快进、切换队列，全程不碰手机。

### 1.4 产品目标与成功指标

**产品目标**

- 把小程序现有 18 个页面的能力完整迁移，功能不减项。
- 用原生能力解决「后台、离线、通知、车载、性能」五类小程序短板。
- 与小程序保持同一账号体系与内容口径，形成「微信触达 + App 深度使用」的双端组合。
- 建立可复用的 Android 工程流水线，后续每个版本可在 30 分钟内完成构建、校验、发布。

**指标口径说明**

- 留存与活跃：以设备维度统计，卸载重装去重；游客与登录用户分开看。
- 播放指标：以「有效播放」计，单次播放 ≥ 30 秒才计入。
- 质量指标：以线上真实用户采样，灰度期单独统计。
- 业务指标：以小程序同期数据为基线，不做跨品类绝对值对比。

### 1.5 范围界定

| 范围内（V1.0） | 范围外（V1.0） |
| --- | --- |
| 现有 18 个小程序页面的功能迁移与原生适配 | iOS、鸿蒙 NEXT、Web 端 |
| 后台播放、媒体通知、蓝牙/耳机控制 | 视频播放、直播、实时语音互动 |
| 离线下载、批量课程下载、空间管理 | 用户上传内容、UGC 社区、私信 |
| 游客模式、配对码登录、多端同步 | 付费会员、广告 SDK、电商 |
| 课程章节、学习进度、收藏、评论 | 内容生产、审核、运营后台改造 |
| 应用内更新、构建发布流水线 | 应用商店首发（P1 评估） |
| Android Auto（P1）、桌面小组件（P2） | 平板/折叠屏专属布局（P2） |

### 1.6 关键决策与待确认项

| 编号 | 决策点 | 结论/建议 | 理由 | 状态 |
| --- | --- | --- | --- | --- |
| Q-01 | 原生 vs Flutter vs Capacitor | **原生 Kotlin + Jetpack Compose** | 后台音频、下载、通知、车机能力确定性最高；可直接复用 AirMirror 的 Gradle 工程骨架 | 已定 |
| Q-02 | 登录方式 | **游客本地 + 6 位配对码绑定小程序账号**；微信开放平台登录作为 P1 备选 | 不依赖开放平台资质；复用现有 `openid` 账号与数据；绑定动作在已登录小程序内完成 | 已定 |
| Q-03 | 分发渠道 | **GitHub Release 为主 + COS 镜像兜底**；国内应用商店 P1 | 与 AirMirror 的发布管线一致；GitHub 在国内部分网络不可达，必须提供镜像 | 已定 |
| Q-04 | 最低系统版本 | **minSdk 26（Android 8.0）** | 覆盖前台服务、通知渠道、MediaSession 等关键 API；兼顾老旧机型 | 已定 |
| Q-05 | 播放内核 | **AndroidX Media3（ExoPlayer）** | HLS/渐进式、倍速、断点、MediaSession、通知控制成熟；社区资料多 | 已定 |
| Q-06 | 首页结构 | **保留小程序三 Tab：今日 / 更新 / 我的**，新增全局迷你播放器 | 降低迁移学习成本；播放器常驻满足「随时续播」 | 已定 |
| Q-07 | 推送 | **V1 本地提醒（WorkManager 每日检查）+ P1 厂商推送** | 避免首版引入多家推送 SDK 与隐私合规成本；本地提醒已能覆盖「新节目已就绪」 | 已定 |
| Q-08 | 平板/折叠屏 | P2 再做专属布局，V1 只保证可旋转、不破版 | 用户占比低，优先手机闭环 | 已定 |
| Q-09 | 后端域名 | 生产环境使用独立 HTTPS 域名，禁止把开发隧道域名打进正式包 | 现有小程序生产地址是开发隧道形态，不适合公开分发与长期运营 | **待确认域名与证书** |
| Q-10 | App 备案/软著 | 上架国内商店前必须完成 App 备案、软著与隐私检测 | 合规硬门槛，影响发布时间 | **待确认资质进度** |

**假设**

- 现有后端接口保持 `/api/v1` 契约与 `{code,message,data}` 响应结构不变；新增接口按同一规范扩展。
- 内容音频仍由 COS/CDN 提供，App 不承担转码与分发。
- 生产端仍为单机 exe + SQLite；App 上线带来的并发增量在 V1 容量假设内（见 §5.1）。
- 小程序端可以增加「绑定 App」入口（一个页面 + 一个接口调用），由本 PRD 一并定义。

---

## 2. 现状盘点：小程序功能基线

### 2.1 页面级功能清单

| # | 小程序页面 | 页面角色 | 现有核心能力 | App 承载位置 | 优先级 |
| --- | --- | --- | --- | --- | --- |
| 1 | `index` 今日节目 | 首页/播放入口 | 今日节目、频道胶囊、多频道今日列表、续播、行内播放、收藏、睡眠定时、搜索入口、偏爱引导 | 今日 Tab + 迷你播放器 | P0 |
| 2 | `history` 频道更新 | 更新流 | 全频道更新列表、频道筛选、分页、下拉刷新、队列角标、已播放标记 | 更新 Tab | P0 |
| 3 | `profile` 我的 | 个人中心 | 用户信息、登录、四项统计、我的课程与进度、最近/收藏/频道/下载/有声书入口、设置、退出 | 我的 Tab | P0 |
| 4 | `detail` 节目详情 | 内容详情/播放 | 元数据、封面虚化、文稿分段与图片轮播、来源、播放控制、倍速、上下首、队列弹窗、收藏、下载、评论/点赞、AI 提示、离线兜底 | 节目详情页 | P0 |
| 5 | `search` 搜索节目 | 搜索 | 关键词搜索、类型过滤（新闻/课程/有声书）、分页 | 搜索页 | P0 |
| 6 | `channels` 全部频道 | 频道发现 | 按类型分组、订阅/取消订阅 | 频道页（我的/发现） | P0 |
| 7 | `course` 课程 | 课程主页 | 封面、简介、完成度、订阅、章节正序、已学完状态、整课批量下载、下载进度、AI 提示 | 课程详情页 | P0 |
| 8 | `download` 我的下载 | 离线库 | 按频道分组、总占用、离线播放、删除、清空、按标题导出 | 资料库-下载 | P0 |
| 9 | `favorites` 我的收藏 | 收藏库 | 类型筛选、播放、取消收藏 | 资料库-收藏 | P0 |
| 10 | `recent` 收听记录 | 历史 | 最近播放列表、进度、续播 | 资料库-最近 | P0 |
| 11 | `queue` 播放队列 | 队列管理 | 队列列表、拖拽排序、删除、清空、跳播 | 队列页/播放器弹层 | P0 |
| 12 | `settings` 设置 | 设置 | 默认倍速、自动连播、仅 Wi-Fi 自动播放、无缝过渡、更新提醒、缓存清理、账号/数据删除 | 设置页 | P0 |
| 13 | `preferred-settings` 偏爱频道 | 偏好 | 选择偏爱频道、保存、首页「我的偏爱」模式 | 首启引导 + 设置 | P0 |
| 14 | `feedback` 意见反馈 | 反馈 | 分类、正文、联系方式、提交 | 反馈页 | P0 |
| 15 | `about` 关于我们 | 关于 | 版本、产品说明、链接、开源许可 | 关于页 | P0 |
| 16 | `agreement` 用户协议 | 合规 | 协议全文 | 关于-协议 | P0 |
| 17 | `privacy` 隐私政策 | 合规 | 隐私全文、权限说明 | 关于-隐私 | P0 |
| 18 | `webview` 查看原文 | 外链 | 稿件来源原文 | 系统浏览器/内置 WebView | P1 |

### 2.2 跨页面能力

| 能力 | 小程序实现要点 | App 迁移要求 |
| --- | --- | --- |
| 登录与鉴权 | `wx.login` 换 JWT，7 天有效期；401 自动重新 `wx.login` | 配对码登录 + 刷新令牌；401 自动刷新；失败引导重新配对 |
| 播放器 | `BackgroundAudioManager` 单例；队列、倍速、睡眠定时、自动连播、HLS→MP3 兜底 | `MediaSessionService` + ExoPlayer；保持同一套队列与兜底语义 |
| 进度 | 5 秒节流上报；本地 + 后端双写；按 openid 隔离 | 本地 Room 先写、后台批量同步；断网续传；冲突合并 |
| 收藏 | 本地 + 后端双写，按 openid 隔离 | 本地乐观更新 + 同步队列；删除使用 tombstone |
| 下载 | `wx.saveFile` 持久目录 + 本地索引；按 openid 隔离 | Media3/OkHttp 下载；Room 索引；批量、断点、空间治理 |
| 课程进度 | 基于 playlogs 聚合，`position/duration ≥ 0.95` 视为学完 | 同一判定阈值；本地聚合 + 后端校准 |
| 评论 | 列表、发布、点赞/取消赞 | 保留；增加分页、删除自己的评论（P1） |
| 埋点 | `trackPageView/trackEvent` 本地缓冲后上报 | 统一事件模型；匿名/登录可关；失败不阻塞 |
| 加载态 | 600ms 骨架、2s 慢加载提示、8s 超时重试 | 沿用分级加载态，增加离线态与缓存态 |
| 合规 | AI 生成提示按 `disclaimer_level` 分级；来源 URL 展示 | 同口径保留；分享海报与文稿页必须带提示 |

### 2.3 小程序限制与 App 机会

| 限制 | 用户影响 | App 解决方案 | 需求编号 |
| --- | --- | --- | --- |
| 后台播放受宿主限制 | 锁屏/切后台易断，长节目听不完 | 前台 `MediaSessionService`，系统级媒体通知与锁屏控制 | FR-APP-01/02 |
| 下载依赖小程序文件配额 | 课程不能整门下载，空间不可控 | WorkManager 下载中心、批量队列、断点续传、空间配额 | FR-APP-03 |
| 订阅消息一次性 | 新节目提醒不稳定 | 本地每日检查 + 通知；P1 厂商推送 | FR-EXT-13 |
| 无原生车机能力 | 驾驶场景操作危险 | Android Auto（P1）+ 蓝牙/耳机按键（P0） | FR-EXT-08 |
| 页面栈与渲染限制 | 大列表卡顿、启动慢 | Compose + Paging3 + 基线 Profile + 图片缓存 | NFR-PERF |
| 无系统分享 | 分享路径受限 | Android Sharesheet + 时间戳分享（P2） | FR-BASE-18 |
| 无法后台预取 | 弱网起播慢 | 首页/下一集预取、离线优先播放 | FR-APP-09 |

### 2.4 迁移原则

1. **功能不减**：18 个页面的能力全部有 App 承载位置；允许合并页面，不允许丢能力。
2. **账号不断**：小程序用户的收藏、进度、课程记录通过配对码绑定延续；绑定前以游客本地库运行。
3. **习惯不破**：保留三 Tab、品牌色、内容卡片语言；把「微信胶囊」替换为 Android 顶栏，不重新发明导航。
4. **能力增强**：只在原生能力明确优于小程序的地方做加法，不为了「像 App」而增加无价值功能。
5. **双端同源**：内容、稿件、来源、AI 提示、审核状态均以后端为准，App 不做二次加工。

---

## 3. 用户角色与权限

| 角色 | 说明 | 可用能力 | 限制 |
| --- | --- | --- | --- |
| 游客 | 首次安装、未绑定账号 | 浏览今日/更新/频道、搜索、播放、本地收藏/进度/下载、设置、反馈（需登录？见下） | 不参与云端同步；换机不保留；评论/反馈需登录 |
| 登录听众 | 通过配对码绑定小程序账号 | 全部收听能力 + 云端收藏/进度/课程 + 评论/反馈 + 多端同步 | 受账号状态与 token 有效期约束 |
| 课程学习者 | 登录用户中订阅课程/有声书者 | 章节学习、整课下载、完成度、学习记录 | 课程版权内容仅在线/授权离线，不导出 |
| 运营/内容管理员 | 使用现有运营后台，不使用听众 App | 生产、审核、发布、统计 | 不在本 App 范围内 |
| 系统 | App 自身 | 预取、同步、下载、更新检查 | 受系统后台限制与用户授权约束 |

**权限矩阵（关键操作）**

| 操作 | 游客 | 登录听众 | 说明 |
| --- | --- | --- | --- |
| 播放/暂停/倍速/睡眠定时 | ✅ | ✅ | 本地能力 |
| 收藏/进度（本地） | ✅ | ✅ | 游客存本地，绑定后合并 |
| 收藏/进度（云端） | ❌ | ✅ | 需 JWT |
| 下载/离线播放 | ✅ | ✅ | 下载不强制登录；绑定后归属账号 |
| 评论/点赞 | ❌ | ✅ | 后端要求鉴权 |
| 提交反馈 | ❌ | ✅ | 现有接口要求鉴权；游客可跳登录 |
| 删除服务器数据 | ❌ | ✅ | 现有 `DELETE /account/data` |
| 整课批量下载 | ✅（本地） | ✅ | 版权提示需确认 |

---

## 4. 功能需求详述

### 4.1 需求编号与优先级规则

- **P0（必须）**：V1.0 上线门槛；缺失即不可发布。
- **P1（建议）**：V1.x 内完成；不阻塞首发，但需在版本规划中排期。
- **P2（可选）**：后续版本储备；本 PRD 只定义方向与验收边界。
- 每条需求必须有「验收标准」；验收以真机/模拟器可复现步骤为准。

### 4.2 基础功能（源自小程序）

| 编号 | 功能 | 优先级 | 需求描述 | 验收标准（摘要） |
| --- | --- | --- | --- | --- |
| FR-BASE-01 | 启动与配置 | P0 | 冷/暖启动加载远程配置、版本门槛、隐私同意、游客身份初始化 | 首次启动先展示隐私同意；拒绝后不初始化任何网络与本地采集；配置失败用内置默认值 |
| FR-BASE-02 | 今日节目 | P0 | 展示今日日期、全部/频道/我的偏爱三种视图、今日各频道节目、续播卡片、行内播放 | 有缓存先显示缓存再刷新；无节目展示「今日尚未发布」；加载分级与重试同小程序 |
| FR-BASE-03 | 频道切换与偏爱 | P0 | 频道胶囊横向滚动、切频道刷新今日列表、偏爱频道过滤、未设置时引导 | 切换 300ms 内出现加载态；偏爱为空展示引导；选择结果跨重启保留 |
| FR-BASE-04 | 更新历史 | P0 | 全频道更新流、频道筛选、分页、下拉刷新、已播放标记、队列角标 | 首屏 20 条；上拉加载更多；空态/错误态/离线态可区分；已播放标记与进度一致 |
| FR-BASE-05 | 节目详情 | P0 | 元数据、封面背景、文稿分段/图片、来源、播放控制、收藏、下载、评论、AI 提示 | 文稿默认折叠、点击后加载；来源可复制/打开；无文稿时不留空白区 |
| FR-BASE-06 | 播放器与播放控制 | P0 | 全屏播放器、进度拖拽、倍速、上下首、睡眠定时、播放错误兜底 | 拖动后 500ms 内不被时间回调覆盖；倍速跨集保留；HLS 失败自动切 MP3 |
| FR-BASE-07 | 播放队列 | P0 | 查看、拖拽排序、删除、清空、跳播、自动连播 | 重启后队列恢复；播放当前项高亮；删除当前项后自动播下一首 |
| FR-BASE-08 | 下载与离线 | P0 | 单集下载、暂停/继续/取消、下载列表、空间占用、离线播放 | 断网可播已下载；下载失败可重试；删除记录同时删文件 |
| FR-BASE-09 | 收藏 | P0 | 收藏/取消、列表、类型筛选、状态同步 | 乐观更新 200ms 内反馈；失败回滚并提示；多端最终一致 |
| FR-BASE-10 | 最近播放 | P0 | 最近列表、进度、续播、清空单条/全部 | 按播放时间倒序；进度百分比准确；清空后首页续播同步消失 |
| FR-BASE-11 | 课程/有声书 | P0 | 封面、简介、完成度、订阅、章节正序、已学完、整课下载 | 章节状态与后端进度一致；批量下载可暂停/继续；完成度 ≥95% 判定学完 |
| FR-BASE-12 | 搜索 | P0 | 关键词搜索、类型过滤、分页、搜索历史 | 1 字符起搜防抖 300ms；无结果空态；历史可清空 |
| FR-BASE-13 | 我的与统计 | P0 | 用户信息、四项统计、我的课程、功能入口、登录/退出 | 统计与后端一致；退出后本地账号数据清理、游客库保留策略明确 |
| FR-BASE-14 | 设置 | P0 | 默认倍速、自动连播、仅 Wi-Fi、通知、缓存、账号、关于 | 设置即时生效并持久化；清除缓存不删收藏/进度/下载索引 |
| FR-BASE-15 | 评论 | P0 | 评论列表、发布、点赞/取消赞、分页 | 发布后列表即时插入；失败保留草稿；敏感词拦截提示 |
| FR-BASE-16 | 意见反馈 | P0 | 分类、正文、联系方式、提交 | 10–500 字校验；提交成功有回执；失败可重试 |
| FR-BASE-17 | 协议/隐私/删除数据 | P0 | 协议与隐私全文、权限说明、删除服务器数据 | 删除需二次确认；删除后 token 失效并回游客态 |
| FR-BASE-18 | 分享与原文 | P1 | 系统分享、复制链接、打开来源原文 | 分享卡片含标题/频道/时长；原文用系统浏览器或内置 WebView |
| FR-BASE-19 | 账号绑定与登录 | P0 | 游客模式、6 位配对码、绑定、刷新令牌、退出 | 配对码 120 秒有效、一次性；绑定后本地数据合并；退出可回游客 |
| FR-BASE-20 | 埋点与告警 | P0 | 页面/播放/下载/错误事件；匿名告警上报 | 事件可关；失败不阻塞；不含 PII；上报限流 |

#### 4.2.1 今日与频道（FR-BASE-02/03）

**页面结构**

- 顶部：日期（如「11 月 24 日 · 周一」）、搜索入口、天气/问候可省略。
- 频道胶囊：`全部`、`我的偏爱`、各订阅/推荐频道；横向滚动，选中态使用品牌蓝。
- 主体：今日 Hero 卡（最新一期，封面、标题、频道、时长、播放按钮）；随后按频道分组的今日节目列表。
- 续播卡：若存在 7 天内未听完的节目，置于 Hero 卡上方或下方，展示「继续收听 · 12:34 / 18:00」。
- 底部：迷你播放器（正在播放时始终可见）。

**交互规则**

- 切换频道：保留当前滚动位置按频道重置到顶部；已播放节目显示「已播放」弱标记。
- 行内播放：点击卡片播放按钮即播，不进入详情；点击卡片主体进入详情。
- 偏爱模式：只显示用户选中的频道；未设置时展示引导卡，点击进入偏好设置。
- 下拉刷新：触发 `/episodes/today` 与频道列表刷新；失败保留旧数据并提示。
- 首次登录/绑定后：若未设置偏爱，弹一次引导（可跳过，7 天内不再弹）。

**验收标准**

- 有缓存时首屏 ≤ 500ms 出内容；无缓存时先骨架，2s 后显示「网络较慢」，8s 后显示重试。
- 频道切换不串数据：快速切换 5 个频道，最终展示与最后选中频道一致。
- 今日无节目：显示空态与「查看往期」入口，不显示错误 toast。

#### 4.2.2 更新与历史（FR-BASE-04）

- 列表项：封面、标题、频道名、日期、时长、进度条、已播放/已下载标记。
- 筛选：全部 / 新闻 / 课程 / 有声书 / 单个频道。
- 分页：每页 20 条，滚动到底自动加载；无更多显示「没有更多了」。
- 下拉刷新：保留列表位置，仅更新数据；刷新失败不清空。
- 队列角标：底部 Tab「更新」右上角显示待播数量，播放队列变化实时更新。

#### 4.2.3 节目详情（FR-BASE-05）

**信息区**

- 封面背景（高斯模糊，取自主封面或文稿首图）、频道标签、日期、时长、AI 生成提示（按 `disclaimer_level`）。
- 标题、来源列表（可复制/打开）、收藏、下载、分享。
- 课程章节进入时显示「第 X 章 / 共 Y 章」。

**播放区**

- 大播放按钮、进度条、当前/总时长、上一首/下一首、倍速、睡眠定时、队列入口。
- 播放错误：显示持久错误条与重试；若本地有下载，自动切换离线文件并提示「正在播放已下载版本」。

**文稿区**

- 默认折叠，点击「查看完整文稿」后加载 `/episodes/{id}/script`。
- 分段渲染：文本 + 图片；当前播放段高亮（按段落时间戳）；点击段落可跳转（若段落有时间轴）。
- 来源与版权：每段来源可点击；文末展示版权说明。

**评论与合规**

- 评论列表分页；输入框固定在底部，键盘弹起不遮挡；点赞乐观更新。
- AI 提示条不可被分享海报裁掉；课程类频道按 `disclaimer_level` 展示不同强度提示。

#### 4.2.4 播放器与队列（FR-BASE-06/07）

- 全屏播放器从迷你播放器上滑/点击进入，下滑收起；支持系统返回键逐层返回。
- 进度条：拖动时显示预览时间，松手 seek；章节节目显示章节分隔点。
- 倍速：0.5/0.75/1.0/1.25/1.5/1.75/2.0/2.5/3.0（P0 至少覆盖小程序 0.75–2.0，P1 扩展）。
- 睡眠定时：关闭/15/30/45/60 分钟/本章结束；最后 30 秒音量渐弱；支持摇一摇重置（P1）。
- 队列：当前项高亮；拖拽排序；左滑删除；清空需二次确认；自动连播受「仅 Wi-Fi 自动播放」约束。
- 音频焦点：来电/其他 App 播放时暂停或降低音量；恢复后按系统规范续播。
- 耳机拔出：暂停并保存进度；蓝牙断开：暂停，不自动切外放。

#### 4.2.5 下载与离线（FR-BASE-08）

- 单集下载：详情页/列表项均可触发；显示进度、速度、剩余时间；支持暂停/继续/取消。
- 批量下载：课程页「下载整门」；队列串行或最多 2 并发；显示总体进度与逐章状态。
- 约束：默认仅 Wi-Fi；可在设置改为「Wi-Fi + 移动网络」；低电量（<15%）暂停批量任务。
- 存储：显示占用；设置空间上限（如 2GB/5GB/10GB/不限）；超限时按「最久未听 + 已听完」优先清理。
- 离线播放：播放源选择顺序为「本地下载 → 当前 URL → HLS 兜底」；离线时隐藏无法使用的评论/搜索入口。
- 文件归属：游客下载归属于设备；绑定后归属账号；退出登录时按用户选择保留或清理。

#### 4.2.6 课程与有声书（FR-BASE-11）

- 课程主页：封面、简介、总章数、已完成、完成度环、订阅按钮、批量下载。
- 章节列表：正序；每章显示序号、标题、时长、已学完/进行中/未开始、下载状态。
- 学习判定：`position/duration ≥ 0.95` 或后端 `completed=true`；本地与后端取「更完成」状态。
- 连播：章节播完自动下一章；整课播完显示「本课已学完」并推荐同频道下一门。
- 批量下载：确认版权提示后开始；可暂停/继续；失败章节可单独重试。

#### 4.2.7 搜索（FR-BASE-12）

- 入口：首页右上角、更新页、资料库。
- 搜索范围：标题模糊匹配，后端 FTS5 优先、LIKE 降级；类型过滤沿用 `channel_type`。
- 交互：输入 300ms 防抖；空关键词不请求；搜索历史最多 10 条，可单条删除/清空。
- 结果：高亮关键词；显示频道、日期、时长；点击进入详情或直接播放。
- 离线：仅搜索本地已缓存的节目/下载（P1）。

#### 4.2.8 我的与设置（FR-BASE-13/14）

**我的**

- 头部：头像、昵称、登录状态；未登录显示「绑定微信小程序账号」。
- 统计：累计收听时长、收听期数、完播期数、收藏数。
- 我的课程：按类型（有声读物/课程/新闻）切换；卡片显示进度；空态引导去首页。
- 入口：最近播放、我的收藏、我的频道、我的下载、意见反馈、设置、关于。
- 退出：清理当前账号本地数据（可选择保留下载）；回到游客态。

**设置**

- 播放：默认倍速、自动连播、仅 Wi-Fi 自动播放、无缝过渡、跳过静音（P1）、音量增强（P1）。
- 下载：仅 Wi-Fi、自动下载新节目（P1）、空间上限、清理已听完、下载位置（P1）。
- 通知：新节目提醒、通知权限状态、后台限制引导。
- 外观：跟随系统/浅色/深色（P1）、动态取色（P1）。
- 存储：缓存大小、清除缓存（不删收藏/进度/下载）、清除全部下载。
- 账号：绑定状态、切换账号、删除我的数据、隐私政策、用户协议、开源许可。
- 关于：版本号、检查更新、反馈、官网/仓库链接。

#### 4.2.9 评论、反馈、合规（FR-BASE-15/16/17）

- 评论：登录后可用；支持分页、发布、点赞；发布失败保留草稿；不在播放器首屏展示，避免干扰收听。
- 反馈：分类（功能建议/播放问题/内容问题/其他）、正文 10–500 字、可选联系方式；可附加截图（P1，走 COS 预签名上传）。
- 协议/隐私：首次启动与设置内均可访问；隐私政策需列出权限与第三方 SDK 清单。
- 删除数据：展示影响条数（来自 `/account/data`），二次确认后删除；删除成功即退出登录并清本地账号数据。
- AI 提示：详情、文稿、分享海报三处必须展示；`disclaimer_level=none` 不展示。

### 4.3 扩展功能（源自竞品调研）

| 编号 | 功能 | 优先级 | 借鉴来源 | 需求描述 | 验收标准（摘要） |
| --- | --- | --- | --- | --- | --- |
| FR-EXT-01 | 自动下载新节目 | P1 | AntennaPod 自动下载 | 订阅频道可开启「新节目自动下载」；默认仅 Wi-Fi、保留最近 N 期 | 新节目发布后 24h 内可离线；可设置保留期数与空间上限 |
| FR-EXT-02 | 智能存储清理 | P1 | AntennaPod 智能删除 | 按「已听完 > 最久未听 > 低优先级频道」清理；保留收藏与进行中 | 清理后空间达标且不误删收藏/当前队列 |
| FR-EXT-03 | 精细播放增强 | P1 | Voice / AntennaPod | 0.5–3.0 倍速、跳过静音、音量增强、暂停后自动回退 3/5/10 秒 | 各开关独立生效；重启保留；不影响进度上报 |
| FR-EXT-04 | 睡眠定时增强 | P1 | Voice | 本章结束、渐弱淡出、摇一摇重置、定时结束不自动连播 | 定时结束准确率 ±5 秒；摇一摇仅在定时激活时生效 |
| FR-EXT-05 | 书签与时间戳笔记 | P2 | Voice | 单集内保存多个时间点、备注、类型（重点/复习/疑问） | 书签可跳转、可编辑/删除；随账号同步（P2） |
| FR-EXT-06 | 文稿同步与章节 | P1 | Podcini | 文稿段随播放高亮、自动滚动、点击跳转；章节列表 | 高亮误差 ≤ 1 段；滚动不抢用户手动操作 |
| FR-EXT-07 | 多端同步 | P0 | Audiobookshelf | 收藏、进度、课程完成度与小程序双向同步；离线队列补传 | 双端 1 分钟内一致（在线）；冲突按「最近更新」合并 |
| FR-EXT-08 | 车载与耳机 | P1 | AntennaPod | Android Auto 浏览/播放/队列；蓝牙/耳机按键上下首、快进快退 | Auto 下可完成选节目、暂停、切歌；驾驶中不出现深层弹窗 |
| FR-EXT-09 | 桌面小组件 | P2 | AntennaPod | 4×2 小组件：今日节目、播放/暂停、进度 | 点击可直达播放器；刷新延迟 ≤ 30 分钟 |
| FR-EXT-10 | 学习统计与打卡 | P2 | 竞品学习类 | 周/月收听时长、连续学习天数、课程完成证（本地） | 统计与后端口径一致；可关闭 |
| FR-EXT-11 | 时间戳分享 | P2 | Podcini | 分享「从 12:34 开始」的深链/卡片 | 接收端打开后从指定时间播放 |
| FR-EXT-12 | 离线搜索 | P1 | AntennaPod | 无网时搜索本地下载/缓存节目与文稿 | 结果 ≤ 300ms；无结果明确提示「仅搜索本地」 |
| FR-EXT-13 | 新节目提醒 | P1 | Audiobookshelf / AntennaPod | 本地每日检查订阅频道；有新节目发通知；可配置时间与频道 | 通知点击直达节目；重复不打扰；权限拒绝时降级为角标 |
| FR-EXT-14 | 播放历史统计 | P2 | AntennaPod | 单集播放次数、跳过行为、完播率（本地） | 不上传敏感行为；可一键清除 |

**扩展功能的取舍原则**

- 优先采用「提升连续收听」的能力（自动下载、睡眠、车载、书签），不引入社交/推荐算法。
- 竞品中的「本地文件导入、OPML 导入、播客 RSS 订阅」不采用：MorningBrief 是封闭内容平台，内容由生产端统一供给，开放 RSS 会破坏审核与版权边界。
- 竞品的「多服务器/自建服务器」不采用：本产品只有一套官方后端，避免用户配置成本。
- 竞品的「Chromecast」暂不采用：国内使用率低，且与手机/车机场景重叠；P2 再评估 DLNA。

### 4.4 专属 App 功能（UI 升级与体验增强）

| 编号 | 功能 | 优先级 | 需求描述 | 验收标准（摘要） |
| --- | --- | --- | --- | --- |
| FR-APP-01 | 原生后台播放 | P0 | `MediaSessionService` + ExoPlayer，锁屏/切后台/长时间播放不中断 | 锁屏播放 30 分钟不断；系统杀后台后可从通知恢复 |
| FR-APP-02 | 媒体通知与系统控制 | P0 | 通知栏播放/暂停/上下首/进度/关闭；锁屏、耳机、蓝牙按键 | 各入口状态同步；Android 13 通知权限拒绝时仍可播放 |
| FR-APP-03 | 下载中心 | P0 | 批量、暂停/继续、断点、仅 Wi-Fi、空间上限、自动清理 | 见 FR-BASE-08；下载任务在 App 被杀后由 WorkManager 恢复 |
| FR-APP-04 | 游客模式与本地库 | P0 | 未绑定也能完整收听、收藏、下载；本地数据按设备隔离 | 首次启动 30 秒内可播放；绑定后数据可合并 |
| FR-APP-05 | 配对码登录 | P0 | 6 位配对码 + 倒计时 + 轮询；绑定后拉取云端数据 | 120 秒有效；错误码区分过期/已使用/不存在；绑定成功 3 秒内完成首同步 |
| FR-APP-06 | 首启引导 | P0 | 隐私同意、账号绑定（可跳过）、偏爱频道、通知权限、后台限制说明 | 5 步内完成；每步可跳过；拒绝权限不阻塞核心播放 |
| FR-APP-07 | Material 3 与深色模式 | P1 | 品牌色种子、浅/深色、动态取色（Android 12+）、edge-to-edge | 深浅色对比度 ≥ 4.5:1；系统切换即时生效 |
| FR-APP-08 | 手势与动效 | P1 | 播放器上滑展开/下滑收起、列表滑动删除、播放按钮按压反馈 | 手势不冲突；误触可撤销；动效时长 150–300ms |
| FR-APP-09 | 启动与预加载 | P0 | 首页缓存、下一集预取、封面预加载、基线 Profile | 暖启动 P50 ≤ 1.2s；下一集起播 ≤ 800ms |
| FR-APP-10 | 应用内更新 | P0 | 检查 GitHub Release/COS 清单、下载 APK、SHA-256 校验、安装引导 | 强制更新不可跳过；下载中断可续；签名不一致时拒绝安装并提示 |
| FR-APP-11 | 崩溃日志与反馈附件 | P1 | 本地保存最近 3 次崩溃栈；反馈页可附加日志/截图 | 不含 token/openid；用户可清除；上传前预览 |
| FR-APP-12 | 大屏适配 | P2 | 平板/折叠屏双栏、横屏播放器 | 展开态不破版；折叠切换不重启播放 |
| FR-APP-13 | 无障碍 | P0 | TalkBack 语义、48dp 触控、字体重排、字幕/文稿可读 | P0 页面 TalkBack 可完成播放/暂停/切集/下载 |
| FR-APP-14 | 后台限制引导 | P0 | 检测厂商省电策略，引导加入白名单/自启动 | 仅提示，不强制；跳转系统设置可返回 |
| FR-APP-15 | 驾驶模式 | P2 | 大按钮、语音播报状态、减少视觉信息 | 驾驶中仅保留播放/暂停/上下首 |
| FR-APP-16 | 账号切换 | P2 | 多账号绑定与快速切换 | 切换后数据隔离；不串号 |

### 4.5 优先级汇总与版本切片

| 版本 | 目标 | 包含需求 | 退出标准 |
| --- | --- | --- | --- |
| M0 工程底座（约 1 周） | 可构建、可发布、接口冻结 | FR-ENG-01/02/03/04/05、API 契约、项目骨架 | `build.ps1` 出包；`release.ps1 -DryRun` 通过；CI 绿 |
| M1 收听闭环（约 2 周） | 能听、能后台、能离线 | FR-BASE-01/02/05/06/07/08/19 + FR-APP-01/02/03/04/09 | 真机连续播放 1 小时；下载/离线播放通过 |
| M2 完整迁移（约 2 周） | 小程序功能不减 | FR-BASE-03/04/09/10/11/12/13/14/15/16/17 + FR-EXT-07 | 18 页能力映射验收表全绿 |
| M3 体验增强（约 1–2 周） | 达到发布标准 | FR-BASE-18/20 + FR-EXT-01/02/03/04/06/08/12/13 + FR-APP-05/06/07/08/10/11/13/14 | P0 全绿；P1 完成 ≥ 80%；发布检查表通过 |

> 版本切片是排期建议，不是需求优先级；P0 需求不得因切片被砍。

---

## 5. 非功能需求

### 5.1 性能与容量

| 编号 | 指标 | 目标 | 测量条件 | 备注 |
| --- | --- | --- | --- | --- |
| NFR-PERF-01 | 冷启动到首屏 | P50 ≤ 2.0s，P95 ≤ 3.5s | Android 12、4GB RAM、首次安装后第二次启动 | 不含首次隐私同意页 |
| NFR-PERF-02 | 暖启动到可播放 | P50 ≤ 1.2s | 进程存活、有首页缓存 | 以「播放按钮可点」为准 |
| NFR-PERF-03 | 列表滚动 | 50 条列表滚动 ≥ 55fps，无掉帧 > 3 帧/秒 | 中端机 90Hz 屏幕 | 封面图使用 Coil 缓存 |
| NFR-PERF-04 | 音频起播 | Wi-Fi P95 ≤ 1.5s；4G P95 ≤ 2.5s | 已缓存详情，未下载音频 | HLS 首片到达时间 |
| NFR-PERF-05 | 搜索响应 | 本地 ≤ 300ms；在线 P95 ≤ 800ms | 1–3 字符关键词 | 后端 FTS5 可用时 |
| NFR-PERF-06 | 下载吞吐 | 不低于系统网络带宽的 70% | 100MB 文件、Wi-Fi 5 | 单任务；多任务并发另测 |
| NFR-PERF-07 | 内存峰值 | 播放页 ≤ 180MB；后台 ≤ 120MB | 1 小时连续播放 | 不含系统缓存 |
| NFR-PERF-08 | 后台耗电 | 1 小时 ≤ 4%；8 小时待机 ≤ 2% | 屏幕关闭、蓝牙关闭、音量 30% | 代表机型实测 |
| NFR-PERF-09 | APK 体积 | universal ≤ 35MB；arm64 ≤ 25MB | R8 + 资源裁剪 | 含 Media3 与 Compose |
| NFR-PERF-10 | 包体合规 | 16KB page size 兼容 | Android 15+ 设备/Play 要求 | 所有 native 库检查 |
| NFR-CAP-01 | 后端容量假设 | 5,000 DAU；200 并发元数据请求；50 进度写入/秒 | 单机 exe + SQLite WAL | 超过则触发扩容评估 |

**性能设计要点**

- 启动：`App Startup` 按需初始化；首页使用 Room 缓存 + 远程配置默认值；封面使用 Coil 磁盘缓存；禁止主线程 IO。
- 播放：预加载下一集 `MediaItem` 与封面；`SimpleCache` 缓存最近播放；起播前不等待文稿/评论。
- 列表：Paging3 + `LazyColumn` key 稳定；图片固定尺寸，避免测量抖动；长列表不做嵌套滚动。
- 包体：仅保留 arm64-v8a 与 armeabi-v7a（debug 加 x86_64）；R8 开启；资源 shrink 在稳定后开启；基线 Profile 覆盖启动与播放路径。

### 5.2 可靠性与可用性

| 编号 | 要求 | 验收 |
| --- | --- | --- |
| NFR-REL-01 | 播放器崩溃/被杀后可恢复 | 通知/桌面重新进入，队列与进度不丢；`MediaSessionService` 重启后恢复当前项 |
| NFR-REL-02 | 网络失败可重试 | 所有读接口指数退避 3 次；写接口进入本地队列，联网后补传 |
| NFR-REL-03 | 音频源兜底 | HLS 失败自动切 MP3；CDN 失败切备用域名（配置项）；本地下载优先 |
| NFR-REL-04 | 数据一致性 | 播放进度误差 ≤ 5 秒；收藏/课程完成度多端最终一致（≤ 1 分钟在线） |
| NFR-REL-05 | 下载完整性 | 完成后校验文件大小/可选 SHA-256；损坏自动重下；断点续传成功率 ≥ 95% |
| NFR-REL-06 | 升级安全 | 版本号单调递增；签名一致；降级安装被拒绝并提示 |
| NFR-REL-07 | 弱网体验 | 2G/弱 Wi-Fi 下不 ANR；加载态分级；可切离线 |
| NFR-REL-08 | 存储不足 | 下载前检查空间；不足时提示清理；不产生半文件 |

**错误码与用户提示（关键）**

| 场景 | 用户提示 | 动作 |
| --- | --- | --- |
| 401 token 过期 | 「登录已过期，正在恢复」 | 静默刷新；失败弹配对码登录 |
| 今日未发布 | 「今日节目尚未发布，先听听往期」 | 展示往期入口，不报错 |
| 音频 404/403 | 「音频暂不可用，已尝试备用源」 | 切备用 URL/本地；仍失败显示重试 |
| 下载空间不足 | 「存储空间不足，请清理后重试」 | 打开存储管理 |
| 配对码过期 | 「配对码已过期，请在 App 刷新」 | 重新生成 |
| 强制更新 | 「当前版本已停止服务，请更新后使用」 | 跳转下载页，不可跳过 |

### 5.3 安全与隐私

| 编号 | 要求 | 实现/验收 |
| --- | --- | --- |
| NFR-SEC-01 | 传输安全 | 全站 HTTPS TLS 1.2+；`usesCleartextTraffic=false`；禁止把开发 HTTP 地址打进 release |
| NFR-SEC-02 | 令牌存储 | Access/Refresh Token 存 `EncryptedSharedPreferences`（Keystore 支持）；不写日志、不写明文文件 |
| NFR-SEC-03 | 最小权限 | 通知（Android 13+）、网络、前台服务、安装未知应用（更新时）；不申请通讯录/定位/存储裸权限 |
| NFR-SEC-04 | 日志脱敏 | release 关闭 verbose；崩溃日志不含 token/openid/手机号；反馈附件上传前用户确认 |
| NFR-SEC-05 | 代码安全 | R8 混淆；签名 v2/v3；`debuggable=false`；禁止 WebView 任意 URL 加载 |
| NFR-SEC-06 | 账号安全 | 配对码 6 位、120 秒、一次性、限试 3 次；刷新令牌可吊销；退出登录写黑名单 |
| NFR-SEC-07 | 数据删除 | 复用 `DELETE /account/data`；本地同步清理；删除后 token 立即失效 |
| NFR-SEC-08 | 隐私合规 | 首启隐私政策；权限使用前说明；第三方 SDK 清单；提供「撤回同意/删除数据」路径 |
| NFR-SEC-09 | 内容合规 | AI 生成提示、来源标注、版权声明不可移除；分享海报不得裁剪提示 |
| NFR-SEC-10 | 供应链 | 依赖锁定版本；`dependencyCheck`/OSV 扫描；GPL/AGPL 代码不进入业务包 |

**权限清单（AndroidManifest 口径）**

| 权限 | 用途 | 申请时机 |
| --- | --- | --- |
| `INTERNET` / `ACCESS_NETWORK_STATE` | 网络与网络类型判断 | 安装即授予 |
| `POST_NOTIFICATIONS` | 媒体通知/新节目提醒 | Android 13+，首次播放或开启提醒时 |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | 后台播放 | 播放开始时 |
| `FOREGROUND_SERVICE_DATA_SYNC` | 批量下载/同步 | 长任务开始时 |
| `WAKE_LOCK` | 播放/下载保持唤醒 | 播放/下载期间 |
| `REQUEST_INSTALL_PACKAGES` | 应用内更新安装 APK | 用户点击安装时 |
| `RECEIVE_BOOT_COMPLETED`（P1） | 重启后恢复下载/提醒 | 用户开启自动下载后 |
| `BLUETOOTH_CONNECT`（P1） | 蓝牙设备控制/显示 | Android 12+，连接车机/耳机时 |

> 不申请：定位、通讯录、日历、相机、麦克风、读取全部文件。分享海报如需保存图片，使用 `MediaStore` 的图片写入权限范围（Android 10+ 无需存储权限）。

### 5.4 兼容性

| 编号 | 要求 | 验收 |
| --- | --- | --- |
| NFR-COMPAT-01 | 系统版本 | Android 8.0–16（API 26–36）可安装运行；targetSdk 35 |
| NFR-COMPAT-02 | 屏幕 | 320dp–600dp 宽；刘海/挖孔/手势导航；横竖屏不破版 |
| NFR-COMPAT-03 | 厂商 ROM | 华为/小米/OPPO/vivo/荣耀/三星代表机型；无 GMS 可运行 |
| NFR-COMPAT-04 | 字体 | 系统字体缩放 200% 不截断关键操作；支持「大字体」模式 |
| NFR-COMPAT-05 | 深色模式 | Android 10+ 跟随系统；切换不重启播放 |
| NFR-COMPAT-06 | 车机/耳机 | 蓝牙 AVRCP、有线耳机按键、Android Auto（P1） |
| NFR-COMPAT-07 | 多窗口 | 分屏/画中画不崩；P2 适配折叠屏 |
| NFR-COMPAT-08 | 语言 | V1 简体中文；文案外置，预留 i18n |

### 5.5 无障碍

| 编号 | 要求 | 验收 |
| --- | --- | --- |
| NFR-A11Y-01 | TalkBack | P0 页面所有可操作控件有语义、角色、状态；播放/暂停/进度可读 |
| NFR-A11Y-02 | 触控目标 | ≥ 48dp；相邻目标间距 ≥ 8dp |
| NFR-A11Y-03 | 对比度 | 文本 ≥ 4.5:1；大文本 ≥ 3:1；深浅色均满足 |
| NFR-A11Y-04 | 动态字体 | 200% 缩放不重叠、不截断；支持系统「粗体」 |
| NFR-A11Y-05 | 动效 | 遵循系统「减少动画」设置；关键动效可关闭 |
| NFR-A11Y-06 | 焦点顺序 | 播放器控件焦点顺序符合视觉顺序；不跳过迷你播放器 |

### 5.6 可观测性

- **本地日志**：环形缓冲最近 7 天/10MB；分级 DEBUG/INFO/WARN/ERROR；release 默认 INFO；崩溃栈单独保存 3 份。
- **事件模型**：`app_launch`、`page_view`、`play_start/pause/complete`、`download_start/success/fail`、`login_pair`、`update_check`、`error`；公共字段：版本、渠道、网络类型、设备档次（不采 IMEI/OAID/Android ID）。
- **上报**：复用 `POST /api/v1/client/report` 做告警与错误聚合；批量、失败丢弃、限流；用户可在设置关闭「使用统计」。
- **运营看板**：V1 以服务端日志聚合为主；不引入第三方分析 SDK；P1 可接自建 Umami/PostHog。
- **崩溃**：V1 本地保存 + 用户反馈附件；P1 评估自建 Sentry 或厂商崩溃服务（需隐私清单）。

### 5.7 合规与内容安全

- **App 备案**：国内分发前完成工信部 App 备案；隐私政策、用户协议、权限清单与备案信息一致。
- **软著/资质**：应用商店上架需软件著作权；内容类 App 可能需 ICP/网络文化相关资质，按实际内容形态评估。
- **AI 内容标识**：沿用频道 `disclaimer_level`；详情/文稿/分享三处展示；不得默认折叠或隐藏。
- **版权**：节目音频、封面、文稿仅限 App 内播放/下载，不提供导出/二次分发；下载文件存应用私有目录。
- **未成年人**：V1 不做青少年模式；若后续开放评论/社区，需补青少年保护与内容审核。
- **广告**：音频内广告由生产端拼接，App 不加载第三方广告 SDK；不采集广告标识。

---

## 6. 技术架构与实现

### 6.1 技术选型对比

| 维度 | 原生 Kotlin + Compose | Flutter | Capacitor/WebView |
| --- | --- | --- | --- |
| 后台音频稳定性 | 高（Media3 + 前台服务） | 中（依赖 audio_service 插件与原生桥） | 低（WebView 音频受限） |
| 通知/锁屏/车机 | 原生完整 | 需插件，能力受插件覆盖 | 基本不可用 |
| 下载/断点/后台任务 | WorkManager 原生 | 插件 + 原生桥 | 不可靠 |
| 包体 | 中（Compose + Media3） | 较大（引擎） | 较小但体验差 |
| 开发效率 | 中 | 高（若团队熟悉） | 高（复用 Web 资产） |
| 与小程序逻辑复用 | 无（需重写） | 无（需重写） | 低（小程序非 H5，不能直接复用） |
| 长期维护 | 高（Android 官方栈） | 中（插件生态） | 低（壳 + Web 混合问题） |
| 结论 | **采用** | 备选 | 否决 |

**选型结论**：原生 Kotlin + Jetpack Compose；播放内核 Media3；本地 Room；后台任务 WorkManager；网络 Retrofit/OkHttp；依赖注入 Hilt；图片 Coil；序列化 Kotlinx Serialization；分页 Paging 3；设置 DataStore。

### 6.2 总体架构

```mermaid
graph TB
  subgraph Android["Android App"]
    UI["Compose UI\nToday / Updates / Profile / Player"]
    VM["ViewModel\nStateFlow + UiState"]
    REPO["Repository\nEpisode / Favorite / Progress / Course"]
    NET["Retrofit + OkHttp\nAuthInterceptor / Retry"]
    DB[("Room\nEpisode / Progress / Favorite / Download / Queue")]
    DS[("DataStore\nSettings / Tokens")]
    PLAYER["Media3\nExoPlayer + MediaSessionService"]
    DL["WorkManager\nDownload / Sync / Reminder"]
    CACHE[("SimpleCache\nAudio Cache")]
  end

  subgraph Cloud["现有消费端"]
    API["/api/v1\nFastAPI / SCF"]
    COS[("COS + CDN\n音频 / 封面 / 稿件资源")]
    ADMIN["生产端 exe\nSQLite + 审核 + 发布"]
  end

  UI --> VM --> REPO
  REPO --> DB
  REPO --> DS
  REPO --> NET
  REPO --> PLAYER
  REPO --> DL
  PLAYER --> CACHE
  DL --> NET
  NET --> API
  API --> COS
  ADMIN --> COS
  ADMIN --> API
```

**分层职责**

| 层 | 模块 | 职责 | 禁止 |
| --- | --- | --- | --- |
| UI | `feature:*` | 页面、组件、交互、状态渲染 | 不直接访问网络/数据库 |
| 状态 | `feature:*` ViewModel | 组合状态、处理用户意图、调用 Repository | 不持有 Context/播放器实例 |
| 领域/数据 | `core:data` | 接口、Room、DataStore、Repository、同步策略 | 不包含 Android UI 依赖 |
| 播放 | `core:player` | 播放器封装、队列、MediaSession、睡眠定时 | 不直接渲染 UI |
| 设计 | `core:designsystem` | 颜色、字体、组件、图标、动效 | 不包含业务逻辑 |
| 壳 | `app` | 导航、启动、DI、权限、更新、全局配置 | 不堆业务代码 |

### 6.3 模块划分

```text
:app
├── :core:model          # 纯 Kotlin 数据模型（Episode/Channel/Progress/...）
├── :core:common         # 结果类型、时间/格式化、日志、扩展
├── :core:network        # Retrofit API、拦截器、错误映射、配置
├── :core:database       # Room Entity/DAO/迁移、本地数据源
├── :core:datastore      # 设置、令牌、设备标识
├── :core:data           # Repository、同步、缓存策略
├── :core:player         # Media3 播放器、队列、MediaSession、睡眠定时
├── :core:designsystem   # 主题、令牌、通用组件
├── :feature:home        # 今日、频道、更新
├── :feature:detail      # 详情、评论、文稿
├── :feature:player      # 全屏播放器、队列 UI
├── :feature:library     # 下载/收藏/最近/队列管理
├── :feature:course      # 课程/有声书
├── :feature:search      # 搜索
└── :feature:profile     # 我的、设置、反馈、关于、配对登录
```

**模块依赖规则**

- `feature:*` 只能依赖 `core:*`，不得互相依赖；跨 feature 跳转用导航事件/Deep Link。
- `core:data` 依赖 `core:network`、`core:database`、`core:datastore`、`core:model`；不依赖 `core:player`。
- `core:player` 只依赖 `core:model` 与 `core:common`，通过接口接收 `PlayableMedia`，避免与数据层循环依赖。
- `app` 负责把各 feature 的导航图拼起来，并提供 `PlayerController` 的单例作用域。

### 6.4 关键数据流

#### 6.4.1 启动与配置

```mermaid
sequenceDiagram
  participant U as 用户
  participant A as App
  participant DS as DataStore
  participant API as 后端
  participant DB as Room
  U->>A: 点击图标
  A->>DS: 读取隐私同意/设备ID/token/设置
  alt 首次启动
    A->>U: 隐私政策同意
    A->>A: 初始化游客身份
  end
  A->>DB: 读取首页缓存/队列/最近
  A->>API: GET /app/config（超时 2s）
  API-->>A: 版本门槛/功能开关/更新清单
  A->>API: GET /episodes/today（带缓存 ETag）
  API-->>A: 今日数据
  A->>DB: 写入缓存
  A->>U: 渲染首页 + 迷你播放器
```

**规则**：配置请求失败不阻塞首页；使用内置默认配置与上次缓存；强制更新判断在首页渲染前完成，但只阻断「继续使用」，不阻断隐私同意。

#### 6.4.2 播放与后台

```mermaid
sequenceDiagram
  participant U as 用户
  participant UI as 播放器 UI
  participant PC as PlayerController
  participant MS as MediaSessionService
  participant EX as ExoPlayer
  participant API as 后端
  U->>UI: 点击播放
  UI->>PC: play(episode, queue)
  PC->>MS: startService + setMediaItems
  MS->>EX: prepare/play
  EX-->>MS: onIsPlayingChanged / onPositionDispos
  MS-->>PC: StateFlow
  PC-->>UI: 更新按钮/进度/通知
  loop 每 5 秒或暂停/切集
    PC->>API: POST /playlogs/progress（本地先写 Room）
  end
  U->>UI: 锁屏/切后台
  MS->>EX: 继续播放（前台服务）
```

#### 6.4.3 下载与离线播放

```mermaid
sequenceDiagram
  participant U as 用户
  participant UI as 详情/课程页
  participant DR as DownloadRepository
  participant WM as WorkManager
  participant NET as OkHttp/Media3
  participant DB as Room
  U->>UI: 点击下载
  UI->>DR: enqueue(episode, wifiOnly)
  DR->>DB: 写入 DownloadEntity(QUEUED)
  DR->>WM: enqueueUniqueWork("download-<id>")
  WM->>NET: 下载（Range/分片）
  NET-->>WM: 进度/完成
  WM->>DB: 更新进度/URI/大小/校验
  WM-->>UI: WorkInfo/Flow 更新
  U->>UI: 无网播放
  UI->>DR: resolvePlayableUri(episode)
  DR-->>UI: 本地 URI（优先）
```

#### 6.4.4 进度同步与冲突

| 数据 | 本地 | 服务端 | 合并策略 |
| --- | --- | --- | --- |
| 播放进度 | `positionMs`、`updatedAt`、`dirty` | `position`、`duration`、`completed`、`updated_at` | 最近更新时间优先；本地时钟比服务端快 > 5 分钟时以服务端为准；同集取「最近一次有效播放」而非最大位置 |
| 收藏 | `episodeId`、`createdAt`、`deletedAt` | 收藏列表 | 并集；本地删除保留 30 天 tombstone，防止另一端复活 |
| 课程完成度 | 本地聚合 | `/courses/{id}/progress` | 取更高完成度；章节以「完成」为不可逆状态 |
| 队列 | 本地 | 不同步 | 各端独立；登录不覆盖本地队列 |
| 下载 | 本地 | 不同步 | 换机需重新下载；收藏/进度同步 |

**同步触发**：登录/绑定后全量；每次前台恢复增量；进度写入本地后 5 秒批量；WorkManager 每 6 小时兜底；网络恢复立即重试。

### 6.5 播放器设计

| 组件 | 设计 |
| --- | --- |
| 播放服务 | `MediaSessionService`，`onGetSession` 返回 `MediaSession`；`MediaSession.Callback` 处理播放/暂停/切歌/seek |
| 播放内核 | `ExoPlayer`，`DefaultMediaSourceFactory`；HLS 用 `HlsMediaSource`，渐进式用 `ProgressiveMediaSource` |
| 媒体项 | `MediaItem` 携带 `mediaId=episodeId`、标题、作者（频道）、封面、时长；`MediaMetadata` 供通知/车机读取 |
| 队列 | `PlayerController` 维护 `List<Episode>` 与当前 index；调用 `setMediaItems(items, index, positionMs)` |
| 缓存 | `SimpleCache` + `LeastRecentlyUsedCacheEvictor`（默认 2GB）；`CacheDataSource.Factory` 优先命中 |
| 音频焦点 | `AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_SPEECH)`；来电/其他媒体按系统规范暂停或 duck |
| 通知 | `DefaultMediaNotificationProvider` 定制品牌色/图标；通知动作：播放/暂停、上一首/下一首、关闭 |
| 锁屏/耳机 | MediaSession 自动接入；耳机按键上下首、快进/快退；蓝牙 AVRCP |
| 倍速 | `setPlaybackSpeed(rate)`；0.5–3.0；切换集保持 |
| 睡眠定时 | 协程倒计时；最后 30 秒线性降音量；到点 `pause()`，不触发自动连播 |
| 跳过静音 | 基于 Media3 `AudioProcessor` 链实现；无法使用的设备降级为关闭并提示（P1） |
| 音量增强 | 仅对语音内容，最大 +6dB；提供开关与重置（P1） |
| 错误兜底 | `Player.Listener.onPlayerError`：HLS→MP3→备用域名→本地缓存→提示重试 |
| 播放统计 | 每 5 秒/暂停/切集上报；`listened_seconds` 按实际播放增量计算；完播阈值 95% |

**状态机**

```text
IDLE → PREPARING → READY → PLAYING ⇄ PAUSED
                    ↓          ↓
                 BUFFERING   ENDED → (自动下一首 | 停止)
                    ↓
                  ERROR → (切源重试 | 用户重试)
```

### 6.6 本地数据设计

**Room 表（V1）**

| 表 | 主键 | 关键字段 | 说明 |
| --- | --- | --- | --- |
| `episodes` | `id` | `channelId, title, date, duration, audioUrl, hlsUrl, coverUrl, channelType, scriptUpdatedAt` | 详情/列表缓存；过期 7 天 |
| `channels` | `id` | `name, type, coverUrl, description, subscribed` | 频道缓存 |
| `play_progress` | `episodeId` | `positionMs, durationMs, completed, updatedAt, dirty, listenedSeconds` | 本地优先 |
| `favorites` | `episodeId` | `createdAt, updatedAt, deletedAt, dirty` | tombstone |
| `downloads` | `episodeId` | `state, bytes, totalBytes, localUri, quality, error, updatedAt` | 与 WorkManager 对应 |
| `queue_items` | `id` | `episodeId, position, addedAt` | 队列顺序 |
| `search_history` | `id` | `keyword, searchedAt` | 最多 10 条 |
| `bookmarks`（P2） | `id` | `episodeId, positionMs, note, type, createdAt` | 随账号同步 |
| `sync_ops` | `id` | `type, payload, createdAt, retryCount` | 离线写队列 |

**DataStore 键**

`privacy_accepted`、`device_id`、`access_token`、`refresh_token`、`token_expires_at`、`user_json`、`default_speed`、`auto_play_next`、`wifi_only_autoplay`、`wifi_only_download`、`skip_silence`、`volume_boost`、`theme_mode`、`download_limit_bytes`、`preferred_channel_ids`、`update_channel`、`analytics_enabled`、`last_sync_at`。

**文件目录**

```text
files/
├── downloads/<channelId>/<episodeId>.mp3|.m4a
├── cache/audio/            # SimpleCache
├── cache/images/           # Coil
└── logs/                   # 本地日志（最多 10MB）
```

### 6.7 网络层

- **Base URL**：`BuildConfig.API_BASE_URL`，由 Product Flavor 注入；`dev` 指向开发环境，`prod` 指向独立 HTTPS 域名。禁止在代码中硬编码隧道域名。
- **拦截器**：`AuthInterceptor` 附加 Bearer；401 时用 `TokenAuthenticator` 刷新一次；刷新失败清 token 并跳配对页。
- **重试**：GET 指数退避 3 次（500ms/1.5s/4s）；POST 不自动重试业务写，交给 `sync_ops` 队列。
- **缓存**：`Cache-Control`/ETag；首页/详情/频道列表使用 HTTP 缓存 + Room 双缓存；离线优先读 Room。
- **超时**：连接 10s、读取 20s、写入 20s；下载单独 60s。
- **序列化**：Kotlinx Serialization，忽略未知字段，兼容后端新增字段。
- **响应包装**：统一解析 `{code,message,data}`；`code=0` 成功；401/403 走鉴权；其他弹业务提示。
- **证书**：V1 使用系统 CA；P1 评估证书锁定（需可远程更新 pin，避免证书轮换锁死）。

### 6.8 下载管理

| 项 | 方案 |
| --- | --- |
| 任务调度 | WorkManager `enqueueUniqueWork("download-<episodeId>", KEEP, request)` |
| 约束 | `NetworkType.CONNECTED` 或 `UNMETERED`（按设置）；低电量时暂停批量 |
| 长任务 | 批量/大文件使用前台服务 `dataSync`，展示进度通知；单集小文件可后台 |
| 下载协议 | 优先 MP3 渐进式（OkHttp Range）；仅 HLS 时使用 Media3 离线下载/分片缓存 |
| 断点 | ETag/Last-Modified + Range；服务端不支持 Range 时从头下载并提示 |
| 校验 | Content-Length 对比；可选 `audio_sha256`（后端新增字段，P1） |
| 并发 | 默认 1；批量课程最多 2；用户可调（P1） |
| 存储 | 应用私有目录；空间上限；按「已听完→最久未听→低优先级」清理 |
| 通知 | 进度、暂停/继续、取消；完成提示可关闭 |
| 失败 | 分类：网络/空间/权限/源失效；可重试；连续失败 3 次标记「需检查」 |

### 6.9 与后端的接口变更

#### 6.9.1 复用的现有接口

| 模块 | 接口 | App 用途 | 变更 |
| --- | --- | --- | --- |
| 节目 | `GET /api/v1/episodes/today` | 今日 | 无 |
| 节目 | `GET /api/v1/episodes/history` | 更新流 | 无 |
| 节目 | `GET /api/v1/episodes/search` | 搜索 | 无 |
| 节目 | `GET /api/v1/episodes/{id}` | 详情 | 建议补 `audio_sha256`、`updated_at`（可选） |
| 节目 | `GET /api/v1/episodes/{id}/script` | 文稿/来源 | 无 |
| 进度 | `POST /api/v1/playlogs/progress` | 上报 | 无 |
| 进度 | `GET /api/v1/playlogs/progress/{id}` | 拉取 | **新增 `updated_at`** |
| 进度 | `GET /api/v1/playlogs/recent` | 最近 | 无 |
| 收藏 | `GET/POST/DELETE /api/v1/favorites`、`GET /check/{id}` | 收藏 | 无 |
| 频道 | `GET /api/v1/channels` | 频道列表 | 无 |
| 订阅 | `GET /api/v1/subscriptions/channels`、`POST/DELETE /channels/{id}` | 订阅 | 无 |
| 课程 | `GET /api/v1/courses/{channel_id}/progress` | 课程进度 | 无 |
| 评论 | `GET/POST /api/v1/comments`、`POST/DELETE /{id}/like` | 评论 | 无 |
| 用户 | `GET /api/v1/users/stats`、`PUT /profile`、`POST /avatar` | 我的 | 无 |
| 反馈 | `POST /api/v1/feedbacks` | 反馈 | P1 增加附件字段 |
| 账号 | `GET/DELETE /api/v1/account/data` | 删除数据 | 无 |
| 告警 | `POST /api/v1/client/report` | 错误上报 | 无 |
| 上传 | `POST /api/v1/cos/presign-upload` | 反馈截图（P1） | 无 |
| 认证 | `POST /api/v1/auth/logout` | 退出 | 无 |

#### 6.9.2 新增接口（P0）

| 方法 | 路径 | 鉴权 | 请求 | 响应（data） | 说明 |
| --- | --- | --- | --- | --- | --- |
| GET | `/api/v1/app/config` | 否 | `version_code`、`channel` | `min_version_code, latest_version_code, force_update, update_url, sha256, privacy_url, agreement_url, feature_flags, announcement` | App 启动配置/更新门槛 |
| POST | `/api/v1/auth/app/pair/create` | 否（限流） | `device_name, device_model, app_version` | `pair_id, pair_code, expires_in, poll_token` | 生成 6 位配对码（120s） |
| POST | `/api/v1/auth/app/pair/confirm` | 是（小程序 JWT） | `pair_code` | `bound: true` | 小程序内确认绑定；同一用户可多设备 |
| POST | `/api/v1/auth/app/pair/poll` | 否（poll_token） | `pair_id, poll_token` | `status, access_token, refresh_token, expires_in, user` | App 轮询；confirmed 时一次性下发令牌 |
| POST | `/api/v1/auth/app/refresh` | 否（refresh_token） | `refresh_token` | `access_token, refresh_token, expires_in` | 刷新并轮换 refresh token |
| POST | `/api/v1/auth/app/unbind` | 是 | `device_id` | `success` | 解绑当前设备（P1） |

#### 6.9.3 新增数据表（后端）

| 表 | 字段 | 说明 |
| --- | --- | --- |
| `app_devices` | `id, user_id, device_id, device_name, device_model, app_version, last_seen_at, revoked_at` | 设备绑定；`device_id` 为 App 生成的 UUID，不含硬件标识 |
| `app_pair_tickets` | `id, pair_code_hash, poll_token_hash, user_id, status, expires_at, confirmed_at, consumed_at, attempts` | 配对码只存哈希；一次性消费 |
| `app_refresh_tokens` | `id, user_id, device_id, token_hash, expires_at, rotated_from, revoked_at, created_at` | 刷新令牌轮换与吊销 |
| `play_logs.updated_at`（字段） | 现有表补列 | 用于进度冲突合并；如已有 `played_at` 可映射 |

#### 6.9.4 兼容与版本策略

- 新增接口全部挂 `/api/v1`，不改变现有小程序接口语义；小程序端不需要升级即可继续使用。
- 后端新增字段一律可选，App 做空值兜底；旧版本 App 不因新增字段崩溃。
- App 通过 `app/config` 获取 `min_version_code`；低于门槛时展示强制更新页，避免旧版本打新接口。
- 灰度：`feature_flags` 控制新功能；`rollout_percent` 控制更新提示比例；服务端可按 `device_id` 哈希分桶。
- 回滚：关闭开关即可回退功能；严重问题把 `min_version_code` 调回旧版本并下架 Release。

### 6.10 与 AirMirror 的复用接口定义

> 以下「接口」指工程脚本/构建契约，不是 HTTP API。复用原则：**只复用工程骨架与发布纪律，不复用 AirMirror 的业务代码、UI、协议实现**。

| AirMirror 资产 | 复用方式 | MorningBrief 适配 |
| --- | --- | --- |
| `scripts/build.ps1` | 复制后改造 | 保留参数语义与依赖检查顺序；移除 PC 打包；新增 `-Flavor dev/prod`、`-Bundle`（AAB，可选） |
| `scripts/release.ps1` | 复制后改造 | 保留 `-DryRun/-Tag/-SkipBuild/-SkipTests/-Notes`；移除 `-SkipPc`；新增 `-Channel github/cos/both`、`-RolloutPercent` |
| `app/build.gradle.kts` 的 `versionPatch`/`versionCode` 逻辑 | 抽取为 convention plugin | 版本前缀改为 `1.0.0`；tag 匹配 `v1.0.0-*`；`.build-state` 路径不变 |
| APK 重命名 `afterEvaluate` 逻辑 | 抽取为 `gradle/apk-naming.gradle.kts` | 前缀改 `MorningBrief`；保留 `-universal-` 与 debug 标记 |
| 签名配置（`-P` 参数 + `.env` 兜底） | 复制 | 键名改为 `MORNINGBRIEF_KEYSTORE*`；debug 与 release 同证书，保证应用内更新可覆盖 |
| `.build-state/patch-sequence.json` / `patch.txt` | 复制 | 同一口径，保证清理 `release/` 不重置序号 |
| `release/` 产物收敛布局 | 复制 | `release/debug`、`release/release`、`release/build`、`release/.gradle`、`release/kotlin`、`release/scannerwork` |
| `aapt dump badging` 复核 | 复制 | 发布前校验 `versionName`/`versionCode` 与 tag 一致 |
| GitHub Release 双通道（gh / GITHUB_TOKEN REST） | 复制 | 仓库改为 MorningBrief；保留草稿失败回滚 |
| 构建产物 `-unsigned` 警告 | 复制 | 未签名包禁止发布；CI 增加 `apksigner verify` |

**脚本契约（必须保持稳定，供 CI 与人工共用）**

| 脚本 | 参数 | 行为 | 退出码 |
| --- | --- | --- | --- |
| `scripts/android/build.ps1` | `-Release`、`-Flavor`、`-SkipTests`、`-Patch`、`-VersionPatch`、`-KeystoreFile`、`-KeystorePassword`、`-KeyAlias`、`-KeyPassword`、`-Bundle` | 检查 JDK17/Android SDK → 生成/校验版本号 → `test`/`lint` → `assemble` → 复制产物到 `release/` | 0 成功；1 前置失败；2 构建失败 |
| `scripts/android/release.ps1` | `-DryRun`、`-Tag`、`-SkipBuild`、`-SkipTests`、`-Notes`、`-Channel`、`-RolloutPercent`、签名参数 | 前置检查 → 构建 → `aapt`/`apksigner` 复核 → 打 tag → 建 Release → 上传 APK/SHA256/清单 → 失败回滚 | 0 成功；1 前置失败；2 发布失败 |
| `scripts/android/verify-apk.ps1` | `-Apk`、`-ExpectedVersionName`、`-ExpectedVersionCode` | 校验版本、签名、SHA-256、包名、minSdk/targetSdk | 0 通过；1 不通过 |

**复用边界**

- AirMirror 为 Apache-2.0；复制脚本需在 `NOTICE` 中保留版权与许可说明。
- 不复制 AirMirror 的 `app/src`、协议实现、UI 组件、资源文件。
- 不引入 GPL/LGPL/AGPL 竞品代码；竞品仅参考架构与交互，不复制实现。

### 6.11 技术风险与应对

| 风险 | 影响 | 概率 | 应对 |
| --- | --- | --- | --- |
| 后端单机 exe + SQLite 容量不足 | 播放/进度接口变慢，影响留存 | 中 | 上线前压测；进度写入缓冲；下载走 COS；超过阈值迁移云托管 |
| 生产 API 域名/备案未就绪 | 无法公开分发 | 高 | 提前申请域名、证书、App 备案；内测用 GitHub 分发 + 独立测试域名 |
| 国产 ROM 后台杀进程 | 后台播放/下载中断 | 高 | 前台服务 + 电池优化引导 + 厂商白名单；下载可恢复 |
| HLS/MP3 源不稳定 | 起播失败 | 中 | 双源兜底 + 本地缓存 + CDN 备用域名 |
| 微信配对码流程被用户忽略 | 老用户不绑定，数据割裂 | 中 | 首启引导 + 小程序入口 + 绑定送权益（P1）；游客也能完整收听 |
| GitHub 下载慢/不可达 | 更新失败 | 高 | COS 镜像 + 应用内多源下载 + SHA256 校验 |
| Compose 包体/启动开销 | 低端机体验下降 | 中 | 基线 Profile、R8、图片缓存、按需初始化；低端机降级动效 |
| 16KB page size 不兼容 | Android 15+ 安装/上架失败 | 中 | 依赖检查 + `zipalign`/`check_elf_alignment` 门禁 |

---

## 7. UI/UX 设计指南

### 7.1 设计原则

1. **听觉优先，视觉克制**：页面为「开始播放」服务，不在首屏堆信息；封面、标题、播放按钮三件套优先。
2. **品牌延续**：沿用小程序商务浅白主题（低饱和商务蓝 `#3F6C8F`、浅灰底、白色卡片、小圆角），让老用户一眼认出是同一个产品。
3. **Android 原生感**：Material 3、系统返回/预测性返回、系统分享、通知栏媒体控制、edge-to-edge；不做「微信皮肤」。
4. **单手可达**：主要操作位于屏幕下半部；播放器底部控制区固定；列表滑动操作有替代按钮。
5. **状态可见**：加载、离线、下载、同步、登录过期都有明确状态，不用「转圈到死」。
6. **迁移平滑**：保留三 Tab 与文案体系；新能力用一次性引导解释，不改变既有路径。

### 7.2 设计令牌

**颜色（浅色）**

| Token | 值 | 用途 |
| --- | --- | --- |
| `primary` | `#3F6C8F` | 主按钮、选中态、进度条 |
| `onPrimary` | `#FFFFFF` | 主色上的文字/图标 |
| `primaryContainer` | `#DFEAF2` | 次级按钮底、选中胶囊底 |
| `onPrimaryContainer` | `#1F3C52` | 容器上的文字 |
| `secondary` | `#6C93AF` | 辅助强调 |
| `background` | `#F7F8FA` | 页面底 |
| `surface` | `#FFFFFF` | 卡片、弹层 |
| `surfaceVariant` | `#F2F4F7` | 输入框、分组底 |
| `outline` | `#E5E8EC` | 描边、分割线 |
| `textPrimary` | `#1F2733` | 标题、正文 |
| `textSecondary` | `#58636F` | 副标题、元信息 |
| `textMuted` | `#98A2AE` | 弱提示、占位 |
| `danger` | `#B0554A` | 错误、删除 |
| `success` | `#4B7F63` | 完成、已下载 |
| `warning` | `#9C7A3C` | 弱网、空间不足 |

**颜色（深色）**

| Token | 值 |
| --- | --- |
| `background` | `#12161C` |
| `surface` | `#1A2129` |
| `surfaceVariant` | `#222B35` |
| `primary` | `#8FB6D2` |
| `onPrimary` | `#0E1B24` |
| `primaryContainer` | `#2F5674` |
| `onPrimaryContainer` | `#DFEAF2` |
| `textPrimary` | `#F3F6F8` |
| `textSecondary` | `#B9C4CE` |
| `textMuted` | `#7F8C99` |
| `outline` | `#33404D` |
| `danger` | `#D98B80` |
| `success` | `#7FB89A` |
| `warning` | `#D3B47A` |

**字体**

| 级别 | 字号/行高 | 字重 | 用途 |
| --- | --- | --- | --- |
| Display | 28/36 sp | 600 | 播放器标题、空态大标题 |
| H1 | 24/32 sp | 600 | 页面标题 |
| H2 | 20/28 sp | 600 | 卡片标题、课程名 |
| BodyLarge | 16/24 sp | 400 | 正文、文稿 |
| Body | 14/22 sp | 400 | 列表副标题、设置项 |
| Label | 12/18 sp | 500 | 标签、时间、状态 |
| Caption | 11/16 sp | 400 | 版权、辅助说明 |

字体族：`system-ui, "PingFang SC", "Noto Sans CJK SC", sans-serif`；数字使用等宽数字（`font-feature-settings: "tnum"`）保证进度/时长不跳动。

**间距、圆角、阴影**

| Token | 值 | 用途 |
| --- | --- | --- |
| `space.xs` | 4dp | 图标与文字 |
| `space.s` | 8dp | 组件内 |
| `space.m` | 12dp | 卡片内 |
| `space.l` | 16dp | 页面边距 |
| `space.xl` | 24dp | 分组间距 |
| `space.xxl` | 32dp | 大区块 |
| `radius.card` | 12dp | 卡片 |
| `radius.button` | 12dp | 按钮 |
| `radius.sheet` | 24dp（顶部） | 底部弹层 |
| `radius.pill` | 999dp | 胶囊 |
| `elevation.1` | 1dp | 卡片 |
| `elevation.2` | 3dp | 悬浮按钮/播放器 |
| `elevation.3` | 6dp | 底部弹层 |

**动效**

- 标准时长 250ms；快速反馈 150ms；页面转场 300ms。
- 曲线 `FastOutSlowIn`；播放器展开/收起使用共享元素（封面）。
- 遵循系统「减少动画」；下载进度不使用循环呼吸动画，避免耗电。

### 7.3 导航结构

```mermaid
graph LR
  Splash[启动] --> Privacy[隐私同意]
  Privacy --> Onboard[首启引导]
  Onboard --> Main[主框架]
  Main --> Today[今日]
  Main --> Updates[更新]
  Main --> Profile[我的]
  Today --> Detail[节目详情]
  Updates --> Detail
  Detail --> Player[全屏播放器]
  Mini[迷你播放器] --> Player
  Player --> Queue[播放队列]
  Profile --> Library[资料库]
  Profile --> Settings[设置]
  Profile --> Pairing[绑定账号]
  Profile --> Feedback[意见反馈]
  Profile --> About[关于]
  Library --> Detail
  Course[课程详情] --> Detail
  Search[搜索] --> Detail
  Channels[全部频道] --> Course
```

**页面清单**

| 页面 | 路由名（建议） | 入口 | 优先级 |
| --- | --- | --- | --- |
| 启动/隐私 | `splash` | 桌面图标 | P0 |
| 首启引导 | `onboarding` | 首次启动 | P0 |
| 今日 | `home/today` | 底部 Tab | P0 |
| 更新 | `home/updates` | 底部 Tab | P0 |
| 我的 | `profile` | 底部 Tab | P0 |
| 节目详情 | `episode/{id}` | 列表/搜索/通知 | P0 |
| 全屏播放器 | `player` | 迷你播放器/详情 | P0 |
| 播放队列 | `queue` | 播放器/详情 | P0 |
| 资料库 | `library/{tab}` | 我的 | P0 |
| 课程详情 | `course/{channelId}` | 频道/我的课程 | P0 |
| 搜索 | `search` | 首页/更新/资料库 | P0 |
| 全部频道 | `channels` | 我的/首页 | P0 |
| 设置 | `settings` | 我的 | P0 |
| 绑定账号 | `pairing` | 首启/我的/登录过期 | P0 |
| 意见反馈 | `feedback` | 设置/我的 | P0 |
| 关于/协议/隐私 | `about/{doc}` | 设置 | P0 |
| 下载管理 | `library/downloads` | 资料库 | P0 |
| 收藏 | `library/favorites` | 资料库 | P0 |
| 最近播放 | `library/recent` | 资料库 | P0 |
| Android Auto | `car` | 车机 | P1 |
| 桌面小组件 | `widget` | 桌面 | P2 |

### 7.4 核心页面原型与规格

#### 7.4.1 首启引导（Onboarding）

```text
┌─────────────────────────────┐
│  MorningBrief               │
│  每天早上，听见世界          │
│                             │
│  [插图：耳机 + 晨光]         │
│                             │
│  ● 后台播放，锁屏不断        │
│  ● 离线下载，地铁也能听      │
│  ● 与小程序收藏/进度同步     │
│                             │
│  [ 绑定微信小程序账号 ]      │
│  [ 先随便逛逛 ]              │
│                             │
│  隐私政策 · 用户协议         │
└─────────────────────────────┘
```

- 步骤：隐私同意 → 产品价值 → 绑定账号（可跳过）→ 选偏爱频道（可跳过）→ 通知/后台权限说明（可跳过）。
- 绑定卡片展示 6 位配对码与倒计时；下方给「在小程序：我的 → 绑定 App」步骤图。
- 所有权限均在「用到时」再申请，首启只解释，不连续弹系统框。

#### 7.4.2 今日（Home / Today）

```text
┌─────────────────────────────┐
│ 11月24日 周一          🔍   │
│ [全部] [我的偏爱] [新闻早报] │
│ ┌─────────────────────────┐ │
│ │ 今日节目                 │ │
│ │ ┌────┐ 标题两行          │ │
│ │ │封面│ 18:00 · 新闻早报   │ │
│ │ └────┘        [ ▶ ]      │ │
│ └─────────────────────────┘ │
│ 继续收听  12:34 / 18:00  ▶   │
│                             │
│ 新闻早报                     │
│ ○ 标题一          08:00  ▶  │
│ ○ 标题二          07:30  ▶  │
│                             │
│ 每日听书                     │
│ ○ 第 12 章        15:20  ▶  │
│                             │
├─────────────────────────────┤
│ ▶ 正在播放 · 标题…   ⏸  ⏭   │
└─────────────────────────────┘
```

- Hero 卡：16:9 封面或方形封面 + 渐变遮罩；标题最多 2 行；播放按钮 56dp。
- 续播卡：仅在存在未完成节目时出现；显示「继续收听」与进度。
- 频道分组：每组标题 + 最多 3 条 + 「查看全部」；避免无限长首页。
- 迷你播放器：高 64dp，封面 40dp，标题单行滚动，播放/暂停 + 下一首；上滑展开播放器。

#### 7.4.3 节目详情（Episode Detail）

```text
┌─────────────────────────────┐
│ ←  新闻早报                  │
│ [封面虚化背景]               │
│  ┌────┐  标题                │
│  │封面│  11月24日 · 18:00    │
│  └────┘  AI 生成 · 来源 3    │
│                             │
│  [ ▶ 播放 ]  ☆收藏  ⬇下载   │
│                             │
│  节目简介                    │
│  ……                          │
│                             │
│  ▸ 查看完整文稿              │
│                             │
│  评论 (12)                   │
│  ……                          │
├─────────────────────────────┤
│ ▶ 正在播放 · 标题…   ⏸  ⏭   │
└─────────────────────────────┘
```

- 封面背景取自主封面，模糊半径 24dp，叠加 60% 白色/深色遮罩保证文字对比度。
- 播放入口固定；向下滚动时折叠为顶栏迷你播放器。
- 文稿默认折叠；展开后按段落渲染，图片轮播高度自适应 300–640dp。
- 来源列表使用 chips，点击复制或打开原文；无来源时不展示该区块。
- 评论区在文稿之后，避免首屏被评论占据。

#### 7.4.4 全屏播放器（Now Playing）

```text
┌─────────────────────────────┐
│ ⌄                 ⋮         │
│                             │
│        ┌─────────┐          │
│        │  封面    │          │
│        └─────────┘          │
│                             │
│  标题                        │
│  新闻早报 · 11月24日          │
│                             │
│  12:34 ─────●──────── 18:00 │
│                             │
│    ⏮   ⏸（56）   ⏭          │
│                             │
│  1.0x   睡眠 30m   队列 12   │
│  ☆ 收藏   ⬇ 已下载  分享     │
│                             │
│  ▸ 文稿同步                  │
└─────────────────────────────┘
```

- 封面 280dp 方形，圆角 16dp；背景取封面主色渐变（低饱和）。
- 进度条高度 4dp，拖拽时滑块 20dp；章节节目显示小刻度。
- 底部工具行：倍速、睡眠、队列、收藏、下载、分享；最多两行，避免拥挤。
- 文稿同步入口在底部，不默认展开；播放时当前段落高亮。
- 下滑收起；系统返回收起播放器回详情/列表。

#### 7.4.5 更新（Updates）

- 顶部：标题「更新」+ 筛选 chip（全部/新闻/课程/有声书）；右侧队列入口带角标。
- 列表：日期分组（今天/昨天/更早）；每项封面 56dp、标题、频道、时长、进度条、状态图标。
- 交互：点击播放按钮即播；点击主体进详情；左滑「加入队列/下载」；长按更多。
- 状态：加载骨架、空态「订阅频道后，新节目会出现在这里」、错误重试、离线提示。

#### 7.4.6 资料库（Library）

- 顶部 Tab：下载 / 收藏 / 最近 / 队列；支持横向滑动切换。
- 下载：按频道分组，显示占用与总空间；顶部「管理」进入多选删除；每项显示大小、时长、下载状态。
- 收藏：类型筛选；左滑取消收藏（带撤销）。
- 最近：按播放时间倒序；显示进度；单条删除/清空。
- 队列：当前项高亮；拖拽排序；清空需二次确认。
- 空态：每个 Tab 独立文案与 CTA，不共用「暂无数据」。

#### 7.4.7 课程详情（Course）

- 头部：封面、课程名、简介、总章数、完成度环、订阅按钮。
- 操作：继续学习（定位到上次章节）、下载整门、分享。
- 章节列表：序号、标题、时长、状态（已学完/进行中/未开始）、下载图标；当前章节高亮。
- 批量下载：底部进度条 + 暂停/继续；失败章节红色标记，可单独重试。
- AI 提示：课程类频道按 `disclaimer_level` 在头部展示。

#### 7.4.8 我的（Profile）

- 头部：头像 64dp、昵称、绑定状态；未绑定显示「绑定微信小程序账号」按钮。
- 统计卡：2×2 网格（累计收听、收听期数、完播、收藏），数字使用 Display 字体。
- 我的课程：横向卡片列表；显示进度与「继续」。
- 功能列表：最近播放、收藏、频道、下载、反馈、设置、关于；每组分割线，不使用九宫格。
- 退出登录：底部文字按钮；二次确认；说明本地数据保留策略。

#### 7.4.9 设置（Settings）

- 分组：播放 / 下载 / 通知 / 外观 / 存储 / 账号 / 关于。
- 控件：Switch 即时保存；选择项打开底部弹层；危险操作（清空下载、删除数据）红色文字 + 二次确认。
- 每个设置项下方有一行说明（如「仅 Wi-Fi 时自动播放下一集」），避免用户误解。
- 版本号可点击 5 次进入开发者选项（仅 debug 包；release 不提供）。

#### 7.4.10 绑定账号（Pairing）

```text
┌─────────────────────────────┐
│ ←  绑定微信小程序账号        │
│                             │
│      3 8 2 6 4 1            │
│      剩余 01:47             │
│                             │
│  1. 打开微信小程序 MorningBrief│
│  2. 我的 → 绑定 App          │
│  3. 输入上方 6 位配对码       │
│                             │
│  [ 刷新配对码 ]              │
│  [ 先不绑定，继续使用 ]       │
└─────────────────────────────┘
```

- 大字号 6 位码，分组显示；支持点击复制。
- 轮询每 2 秒；成功后展示「已同步 X 条收藏 / X 条进度」，1.5 秒后进入首页。
- 失败状态：过期、已使用、网络错误、账号异常，分别给不同文案与动作。

### 7.5 交互规范

| 场景 | 规范 |
| --- | --- |
| 迷你播放器 | 单击展开播放器；上滑展开；播放/暂停按钮独立响应；下一首长按可切集 |
| 返回 | 播放器 → 详情 → 列表逐层；预测性返回手势；不直接杀进程 |
| 列表滑动 | 左滑显示「加入队列/下载/删除」；删除后 Snackbar 可撤销（3 秒） |
| 下拉刷新 | 今日/更新/资料库支持；刷新时保留旧内容，顶部指示器 |
| 播放按钮 | 单击切换播放/暂停；加载中显示环形进度；错误显示感叹号并可点重试 |
| 进度拖拽 | 拖动时暂停时间回调更新；松手 seek；章节吸附（±2 秒） |
| 下载 | 单击开始/暂停；长按弹出「取消/删除/优先下载」；批量页显示总进度 |
| 通知 | 播放/暂停、上一首/下一首、关闭；进度条可拖动（Android 13+） |
| 系统分享 | 使用 Sharesheet；分享文案含标题、频道、链接；P2 支持时间戳 |
| 触觉反馈 | 播放/暂停、下载完成、配对成功使用轻/中震动；可跟随系统关闭 |
| Toast/Snackbar | 成功用 Snackbar（可撤销）；错误用带「重试」的 Snackbar；不堆叠 > 1 条 |
| 权限 | 先解释再弹系统框；拒绝后展示「去设置」；不重复骚扰 |

### 7.6 状态与边界场景

| 状态 | 表现 | 用户动作 |
| --- | --- | --- |
| 首次加载 < 600ms | 直接内容，不显示骨架 | — |
| 加载 > 600ms | 骨架屏 | — |
| 加载 > 2s | 顶部「网络较慢」提示 | 可继续等待/切离线 |
| 加载 > 8s | 错误卡 + 重试 | 重试/返回 |
| 空数据 | 插画 + 一句说明 + CTA | 去订阅/去搜索/查看往期 |
| 离线 | 顶部灰色条「当前无网络，展示离线内容」 | 打开下载/重试 |
| 音频不可用 | 详情播放区错误条 | 重试/换源/下载 |
| 下载失败 | 列表项红色状态 + 原因 | 重试/删除/反馈 |
| 存储不足 | 下载前弹窗 + 占用明细 | 清理/取消 |
| 登录过期 | 顶部提示「登录已过期」 | 重新配对/暂用游客 |
| 后台被限制 | 设置页提示「后台播放可能被系统限制」 | 去设置/忽略 |
| 强制更新 | 全屏阻断页 | 下载更新/退出 |
| 服务端维护 | 首页公告条 + 重试 | 稍后再试 |

### 7.7 无障碍与国际化

- 所有图标按钮有 `contentDescription`；纯装饰图 `null`。
- 播放状态使用 `liveRegion` 播报「正在播放/已暂停」；进度使用 `ProgressBarRangeInfo`。
- 列表项合并语义，避免 TalkBack 逐个子元素朗读。
- 文稿支持系统字体缩放；图片有 `contentDescription` 或标注「装饰图」。
- 颜色不是唯一状态表达：已下载同时有图标 + 文案。
- V1 仅简体中文；所有文案放 `strings.xml`，不在代码硬编码；日期/时长使用 `Locale` 格式化。

### 7.8 从微信迁移的体验设计

**迁移说明页（可在首启/我的打开）**

| 你关心的 | 微信小程序 | Android App |
| --- | --- | --- |
| 收听 | 微信内打开 | 桌面图标，锁屏/通知控制 |
| 后台 | 受微信限制 | 原生前台服务，持续播放 |
| 离线 | 单集缓存，配额有限 | 下载中心，整课批量，断点续传 |
| 收藏/进度 | 微信账号 | 绑定后同步，双端一致 |
| 下载文件 | 无法迁移 | 需在 App 内重新下载（版权限制） |
| 通知 | 订阅消息 | 本地新节目提醒（可关） |

**绑定引导文案**

> 「用微信小程序扫码/输入配对码，收藏、进度、课程记录都会跟过来。下载文件受版权限制，需要在 App 里重新下载。」

**降低摩擦**

- 绑定可跳过，游客先听；在「我的」持续展示绑定入口，不反复弹窗。
- 绑定成功后一次性展示迁移结果（收藏/进度/课程条数），给确定性反馈。
- 小程序端新增「绑定 App」入口，文案与 App 内一致，避免用户找不到。

### 7.9 文案规范

- 称呼用户为「你」，不用「亲/您」混用；正式提示用「请」。
- 按钮用动词：播放、下载、继续收听、绑定账号、清除缓存。
- 错误文案 = 发生了什么 + 怎么办：如「音频暂不可用，已切换到备用源」。
- 不使用技术术语：`token` 显示为「登录状态」，`HLS` 不出现。
- 时间：今天/昨天/11月24日；时长 `mm:ss`，超过 1 小时 `h:mm:ss`。
- 数字与单位间不加空格：`18:00`、`2.4 MB`、`30 分钟`。

### 7.10 UI 验收清单

- [ ] 三 Tab 与小程序信息架构一致，老用户 1 分钟内能找到「今日/更新/我的」。
- [ ] 迷你播放器在所有列表页常驻，播放状态实时同步。
- [ ] 播放器上滑/下滑/返回手势不冲突，状态不丢。
- [ ] 深浅色对比度达标，动态取色不破坏品牌识别。
- [ ] 字体 200% 下无截断，播放按钮仍可点。
- [ ] 空态/错误态/离线态均有明确文案与动作。
- [ ] 下载/收藏/队列的左滑操作有替代按钮，TalkBack 可用。
- [ ] 通知栏、锁屏、耳机、蓝牙控制状态一致。
- [ ] 配对码页面大字号可读，倒计时与刷新逻辑正确。
- [ ] 所有 destructive 操作二次确认或可撤销。

---

## 8. 工程化方案（构建、发布、CI/CD）

### 8.1 工程骨架与 Gradle 配置

**仓库布局（建议）**

```text
apps/android/
├── app/                         # 壳工程：导航、DI、启动、更新
├── core/
│   ├── model/
│   ├── common/
│   ├── network/
│   ├── database/
│   ├── datastore/
│   ├── data/
│   ├── player/
│   └── designsystem/
├── feature/
│   ├── home/
│   ├── detail/
│   ├── player/
│   ├── library/
│   ├── course/
│   ├── search/
│   └── profile/
├── build-logic/                 # convention plugins
├── gradle/
│   └── libs.versions.toml       # 版本目录
├── scripts/android/
│   ├── build.ps1
│   ├── release.ps1
│   └── verify-apk.ps1
├── release/                     # 构建产物（gitignore）
├── .build-state/                # 版本序列（gitignore）
├── .github/workflows/android-ci.yml
└── README.md
```

**Gradle 关键配置**

```kotlin
android {
    namespace = "com.morningbrief.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.morningbrief.app"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeFromPatch ?: plainVersionCode
        versionName = if (versionPatch.isNullOrBlank()) "1.0.0" else "1.0.0-$versionPatch"
        resourceConfigurations += listOf("zh")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false   // 稳定后再开启，避免 aapt2 资源裁剪风险
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/DEPENDENCIES",
        )
    }
}
```

**依赖基线（版本以 `libs.versions.toml` 锁定）**

| 类别 | 选型 | 说明 |
| --- | --- | --- |
| Kotlin | 2.0.x | 与 AGP 8.7+ 兼容 |
| AGP | 8.7.x | 与 AirMirror 基线一致 |
| Compose | BOM 最新稳定 | Material 3 |
| Media3 | 1.5.x | ExoPlayer、MediaSession、CacheDataSource |
| Room | 2.6.x | KSP |
| WorkManager | 2.10.x | 下载/同步/提醒 |
| Retrofit / OkHttp | 2.11.x / 4.12.x | 网络 |
| Kotlinx Serialization | 1.7.x | JSON |
| Hilt | 2.52.x | DI；KSP |
| Coil | 2.7.x | 图片 |
| Paging | 3.3.x | 列表 |
| DataStore | 1.1.x | 设置/令牌 |
| 测试 | JUnit4、Robolectric、Compose UI Test、MockWebServer、Turbine | 单元/UI |

### 8.2 版本号与 Tag 规则

| 项 | 规则 | 示例 |
| --- | --- | --- |
| 基础版本 | `1.0.0` | 首次发布 |
| 补丁版本 | `YYYYMMDD-NNN`（当天序号，3 位） | `20261124-001` |
| versionName | `1.0.0-<patch>`（普通 debug 构建为 `1.0.0`） | `1.0.0-20261124-001` |
| versionCode | 日期后 6 位 × 1000 + 序号 | `261124001` |
| Git Tag | `v1.0.0-<patch>` | `v1.0.0-20261124-001` |
| 产物 | `MorningBrief-<versionName>-universal-<variant>.apk` | `MorningBrief-1.0.0-20261124-001-universal-release.apk` |

**单调递增**

- release 的 `versionCode` 必须大于线上所有已发布包；普通 debug 包取「本地 tag 最大版本码」与 `.build-state/patch.txt` 的最大值，避免覆盖安装被系统按降级拒绝。
- 每次 `-Patch` 构建成功后写回 `.build-state/patch-sequence.json` 与 `patch.txt`；清理 `release/` 不重置。
- 发布前用 `aapt dump badging` 复核 `versionName/versionCode` 与 tag 尾部一致；不一致直接失败。

### 8.3 `build.ps1` 逻辑（基于 AirMirror 改编）

**参数**

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `-Release` | switch | 否 | 构建 release；否则 debug |
| `-Flavor` | string | `prod` | `dev` / `prod`，注入不同 `API_BASE_URL` |
| `-SkipTests` | switch | 否 | 跳过 JVM 单测（仅限已单独跑过） |
| `-Patch` | switch | 否 | 自动生成当天 `YYYYMMDD-NNN` |
| `-VersionPatch` | string | 空 | 显式指定补丁号，必须匹配 `^\d{8}-\d{3}$` |
| `-Bundle` | switch | 否 | 额外构建 AAB（P1 商店用） |
| `-KeystoreFile` / `-KeystorePassword` / `-KeyAlias` / `-KeyPassword` | string | 空 | release 签名；未传时读 `.env`，再缺省为 unsigned |
| `-Online` | switch | 否 | 允许 Gradle 联网解析依赖；首次构建必须带 |

**步骤**

1. 校验工作目录、`gradlew.bat`、`JAVA_HOME`（JDK 17+，检查 `java.exe`）、`ANDROID_HOME`/`ANDROID_SDK_ROOT`/`local.properties`。
2. `-Patch` 与 `-VersionPatch` 互斥；校验补丁号格式；生成/同步 `.build-state`。
3. 执行 `gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`（release 对应 `testReleaseUnitTest lintRelease assembleRelease`），`--console=plain`；默认 `--offline`，带 `-Online` 时去掉。
4. 若 `-Bundle`，执行 `bundleRelease`。
5. 用 `aapt dump badging` 读取 `versionName/versionCode`，与预期比对。
6. 复制 APK 到 `release/debug` 或 `release/release`，按命名规范重命名；生成 `build-info.json`（版本、Git SHA、构建时间、SHA-256）。
7. 打印产物路径与校验结果；任一步失败立即退出，不留下半成品。

**退出码**：0 成功；1 前置检查失败；2 构建/测试失败；3 产物校验失败。

### 8.4 `release.ps1` 逻辑（基于 AirMirror 改编）

**参数**

| 参数 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `-DryRun` | switch | 否 | 只打印命令，不写远端；允许脏工作区 |
| `-Tag` | string | 空 | 显式 tag，如 `v1.0.0-20261124-001`；尾部补丁号用于构建 |
| `-SkipBuild` | switch | 否 | 复用已有产物；仍校验版本与构建时间 |
| `-SkipTests` | switch | 否 | 传给 build.ps1 |
| `-Notes` | string | 空 | Release 说明；缺省自动生成 |
| `-Channel` | string | `github` | `github` / `cos` / `both` |
| `-RolloutPercent` | int | 100 | 写入 `latest.json`，控制更新提示比例 |
| 签名参数 | string | 空 | 同 build.ps1 |

**前置检查（全部通过才写远端）**

- Git 工作区干净（`-DryRun` 除外）；当前分支 `main`；`HEAD` 与远端一致或已 fetch。
- tag 本地/远端不存在；tag 格式合法；补丁号未重复。
- 凭据：`gh auth status` 成功，或存在 `GITHUB_TOKEN`（REST 通道）。
- Android SDK、JDK、签名文件与口令齐全；`release` 构建不是 unsigned。
- 磁盘空间 ≥ 500MB。

**发布流程**

1. 确定 tag 与补丁号：`-Tag` 显式优先；否则读 `.build-state/patch.txt`；无则 `-Patch` 生成。
2. 调用 `build.ps1 -Release -VersionPatch <patch>`；失败即停。
3. 校验：`aapt dump badging` 的 `versionName` 与 tag 一致；`apksigner verify --verbose` 通过；计算 SHA-256；包名 `com.morningbrief.app`；minSdk/targetSdk 正确。
4. 生成 Release Notes：版本号、日期、变更摘要、安装包、SHA-256、已知问题、强制更新标记。
5. 生成 `latest.json`（供应用内更新与 COS 镜像）：`versionCode, versionName, url, sha256, notes, minVersionCode, rolloutPercent, publishedAt`。
6. 打 annotated tag 并推送（`git tag -a ... -m ...`；`git push origin <tag>`）。
7. 创建 GitHub Release：优先 `gh release create`；无 gh 时走 REST 草稿 → 上传资产 → 转正；上传 APK、`.sha256`、`latest.json`、`release-notes.md`。
8. `-Channel=cos|both` 时上传到 COS：`android/<tag>/...` 与 `android/latest.json`；设置 `Cache-Control: public,max-age=300`。
9. 输出发布摘要；任何一步失败按 §8.4.1 回滚。

#### 8.4.1 失败回滚

| 失败点 | 回滚动作 |
| --- | --- |
| 构建/校验失败 | 不创建 tag；保留本地日志与产物；退出码 2 |
| 已打 tag、Release 创建失败 | 删除远端 tag 与草稿 Release；本地 tag 保留供排查（下次发布前删除） |
| Release 已创建、资产上传失败 | 删除该 Release 与远端 tag；不保留半成品 |
| COS 上传失败 | 删除本次已上传对象；不修改 `latest.json` 的线上版本 |
| 发布后发现严重问题 | 将 Release 标记为 pre-release；`latest.json` 指回上一版本；必要时调高 `minVersionCode` 强制更新 |

### 8.5 CI/CD 流水线

**触发**

- PR / push 到 `main` 且变更 `apps/android/**`：跑 `android-ci`。
- push tag `v1.0.0-*`：跑 `android-release`（可选，需配置签名 secrets）。
- 手动 `workflow_dispatch`：可选跑 release dry-run。

**`android-ci.yml` 结构**

```yaml
name: Android CI
on:
  pull_request:
  push:
    branches: [main]
    paths:
      - "apps/android/**"
      - ".github/workflows/android-ci.yml"

jobs:
  build-test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: android-actions/setup-android@v3
      - uses: gradle/actions/setup-gradle@v3
        with:
          cache-read-only: false
      - name: Unit tests + Lint + Debug APK
        working-directory: apps/android
        run: ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --stacktrace
      - name: Verify APK
        working-directory: apps/android
        run: pwsh ./scripts/android/verify-apk.ps1 -Apk release/debug/*.apk
      - uses: actions/upload-artifact@v4
        with:
          name: morningbrief-debug-apk
          path: apps/android/release/debug/*.apk
```

**`android-release` 要点**

- `environment: production` + 人工审批（GitHub Environments）。
- secrets：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`；`GITHUB_TOKEN` 使用内置 `secrets.GITHUB_TOKEN`（需 `contents: write`）。
- 步骤：解码 keystore → `./gradlew assembleRelease` → `apksigner verify` → `aapt dump badging` → `gh release create` 上传 APK/SHA256/latest.json。
- 不在 CI 中保存明文密钥；keystore 文件用临时目录，任务结束删除。
- CI release 与本地 `release.ps1` 产物命名、版本校验、资产清单必须一致；以本地脚本为主通道，CI 为可复现备份。

**质量门禁 job**

- `ktlintCheck` / `detekt`（或 `spotlessCheck`）
- `koverXmlReport` / `koverVerify`（覆盖率阈值）
- `dependencyCheck`（OSV/漏洞扫描）
- `lintRelease`（0 error）

### 8.6 产物目录与命名

```text
release/
├── debug/
│   └── MorningBrief-1.0.0-universal-debug.apk
├── release/
│   ├── MorningBrief-1.0.0-20261124-001-universal-release.apk
│   ├── MorningBrief-1.0.0-20261124-001-universal-release.apk.sha256
│   └── latest.json
├── build/          # Gradle 中间产物
├── .gradle/        # 项目缓存
├── kotlin/         # Kotlin 持久化目录
└── scannerwork/    # 静态扫描工作目录
```

- 删除整个 `release/` 即可清理；`.build-state` 独立保留，避免版本号重置。
- `.gitignore`：`release/`、`.build-state/`、`local.properties`、`*.jks`、`.env`。
- 产物命名不得包含空格/中文；版本号与 tag 一致。

### 8.7 质量门禁与完成定义（DoD）

| 门禁 | 标准 | 工具 |
| --- | --- | --- |
| G1 编译与静态检查 | `assembleDebug` 成功；Lint 0 error；ktlint/detekt 通过 | Gradle |
| G2 单元测试 | `core:data`、`core:player` 行覆盖率 ≥ 60%；整体 ≥ 40% | Kover |
| G3 UI 测试 | 启动、播放、下载、队列、配对、搜索 6 条主链路通过 | Compose UI Test / Robolectric |
| G4 性能 | 冷启动/暖启动/列表滚动达标；基线 Profile 生效 | Macrobenchmark |
| G5 包体 | universal ≤ 35MB；R8 成功；16KB 对齐检查通过 | `verify-apk.ps1` |
| G6 安全 | 无明文密钥/日志 token；`usesCleartextTraffic=false`；签名 v2/v3 | 脚本 + 人工 |
| G7 合规 | 隐私政策/SDK 清单/权限说明齐全；AI 提示三处可见 | 人工检查 |
| G8 功能 | 18 页能力映射表全绿；P0 验收表全绿 | QA |

**完成定义**：代码合并 + 单测/CI 绿 + 真机验收 + Release 草稿可安装 + 回滚方案明确。仅「本地跑通」不算完成。

### 8.8 分发、更新与运营

**分发渠道**

| 渠道 | V1 | 说明 |
| --- | --- | --- |
| GitHub Release | ✅ 主通道 | 与 AirMirror 一致；含 APK、SHA256、latest.json |
| COS 镜像 | ✅ 兜底 | 国内网络友好；`https://download.<domain>/android/...` |
| 国内应用商店 | P1 | 华为/小米/OPPO/vivo/应用宝；需软著、App 备案、隐私检测 |
| Google Play | 不计划 | 内容以中文为主，无 GMS 依赖，暂不投入 |

**应用内更新**

1. 冷启动后每 24 小时检查一次；设置页可手动检查。
2. 读取 `/app/config` 的 `latest_version_code`/`update_url`/`sha256`/`force_update`/`rollout_percent`；按 `device_id` 哈希决定是否提示。
3. 下载 APK 到应用私有目录；校验 SHA-256；用 `PackageManager` 校验包名、versionCode、签名证书与当前包一致。
4. 通过 `FileProvider` + `ACTION_INSTALL_PACKAGE` 拉起系统安装；用户可拒绝。
5. 强制更新：`min_version_code` 以下展示阻断页，只保留「下载更新/退出」。
6. 失败：保留旧版本可用；提示手动下载镜像链接。

**运营**

- 版本采纳率：`app/config` 请求按 `version_code` 聚合（匿名）。
- 崩溃/错误：本地日志 + 用户反馈；P1 接自建崩溃平台。
- 发布节奏：双周一个补丁；紧急修复 24–48 小时。
- 回滚：`latest.json` 指回上一版本 + Release 标记 pre-release；必要时服务端 `min_version_code` 强制回退不可逆？强制更新只能前进，不能降级；降级需重新安装旧包（提示用户）。

### 8.9 工作量与排期建议

| 阶段 | 内容 | 人日（建议） |
| --- | --- | --- |
| M0 | 工程骨架、Gradle 配置、build/release 脚本、CI、API 契约 | 8 |
| M1 | 首页、详情、播放器、队列、下载、配对登录 | 15 |
| M2 | 更新、收藏、最近、课程、搜索、我的、设置、评论、反馈 | 15 |
| M3 | 自动下载、睡眠增强、文稿同步、Android Auto、深色、更新、无障碍、修复 | 12 |
| QA | 真机矩阵、弱网、耗电、无障碍、发布验收 | 8 |
| 合计 | 2 名 Android + 1 名后端 + 1 名测试，约 6–8 周 | 58 |

> 估算不含应用商店上架、软著/备案办理时间；这两项需并行提前启动。

### 8.10 发布检查清单

- [ ] 版本号/tag/产物名一致，`versionCode` 大于线上。
- [ ] `aapt dump badging` 与 `apksigner verify` 通过。
- [ ] APK 为签名包，非 unsigned；debug 标记未混入 release。
- [ ] 包名 `com.morningbrief.app`，minSdk 26，targetSdk 35。
- [ ] `usesCleartextTraffic=false`，无开发域名/测试密钥。
- [ ] 隐私政策、用户协议、SDK 清单、权限说明更新。
- [ ] AI 提示、来源、版权文案在详情/文稿/分享可见。
- [ ] P0 验收表全绿；6 条 UI 主链路通过。
- [ ] 代表机型（华为/小米/OPPO/vivo/三星 + Android 8/12/15）安装/播放/下载通过。
- [ ] 后台播放 1 小时、锁屏、蓝牙、通知控制通过。
- [ ] 弱网/断网/离线播放/下载断点通过。
- [ ] 配对码绑定/解绑/过期/重复使用通过。
- [ ] 应用内更新从旧版本覆盖安装通过。
- [ ] Release Notes、SHA-256、latest.json 已生成。
- [ ] 回滚方案与值班人确认。

---

## 9. 验收标准与测试计划

### 9.1 P0 验收表

| 模块 | 验收标准 | 证据 |
| --- | --- | --- |
| 启动 | 首次启动隐私同意 → 游客可用；二次启动 2s 内首屏；配置失败不阻塞 | 录屏/启动耗时报告 |
| 今日 | 三种视图（全部/频道/偏爱）正确；缓存优先；无节目空态；切换不串数据 | 测试用例 + 录屏 |
| 详情 | 元数据/文稿/来源/收藏/下载/评论完整；AI 提示可见；离线兜底 | 页面截图 + 用例 |
| 播放器 | 播放/暂停/seek/倍速/上下首/睡眠定时正确；HLS→MP3 兜底 | 真机录屏 + 日志 |
| 后台播放 | 锁屏 30 分钟不断；通知/锁屏/耳机控制同步；来电暂停恢复 | 真机 1 小时测试 |
| 下载 | 单集/批量/暂停/继续/取消/断点/仅 Wi-Fi/空间上限 | 弱网 + 断网用例 |
| 离线 | 飞行模式下可播已下载；未下载给出明确提示；不 ANR | 飞行模式录屏 |
| 队列 | 排序/删除/清空/跳播/自动连播/重启恢复 | 用例 + 录屏 |
| 更新 | 分页/筛选/刷新/已播放标记/队列角标 | 用例 |
| 收藏 | 乐观更新/失败回滚/多端一致/取消收藏 | 双端对比 |
| 最近 | 倒序/进度/续播/清空 | 用例 |
| 课程 | 章节/完成度/订阅/整课下载/学完判定 | 课程账号用例 |
| 搜索 | 防抖/类型过滤/历史/空态/离线搜索（P1） | 用例 |
| 我的 | 统计准确/课程卡/入口完整/退出清理 | 用例 |
| 设置 | 所有开关即时生效/持久化/清缓存不误删 | 用例 |
| 评论 | 列表/发布/点赞/分页/失败保留草稿 | 用例 |
| 反馈 | 校验/提交/回执/失败重试 | 用例 |
| 配对登录 | 6 位码/120s/一次性/错误码/绑定合并/刷新令牌 | 接口 + 真机 |
| 多端同步 | 收藏/进度/课程 1 分钟内一致；离线补传；冲突合并 | 双端对比 |
| 应用内更新 | 检查/下载/校验/安装/强制更新/签名不一致拒绝 | 旧版本覆盖安装 |
| 无障碍 | TalkBack 完成播放/暂停/切集/下载；200% 字体不破版 | 无障碍扫描 + 人工 |
| 工程化 | build.ps1 出包；release.ps1 -DryRun 通过；CI 绿；aapt/apksigner 校验 | 流水线日志 |

### 9.2 测试矩阵

| 类型 | 范围 | 工具/方法 | 频率 |
| --- | --- | --- | --- |
| 单元测试 | Repository、同步策略、播放器状态机、时间格式化、配对码逻辑 | JUnit4 + MockWebServer + Turbine | 每次提交 |
| 集成测试 | Room 迁移、WorkManager、Retrofit 契约、Token 刷新 | Robolectric / 真机 | 每日 |
| UI 测试 | 启动、播放、下载、队列、配对、搜索 6 条主链路 | Compose UI Test | 每次发布 |
| 兼容测试 | 华为/小米/OPPO/vivo/三星 + Android 8/12/15/16 | 真机矩阵 | 每个里程碑 |
| 弱网测试 | 2G/3G/弱 Wi-Fi/断网/丢包 30%/高延迟 500ms | Network Link Conditioner / 代理 | 每个里程碑 |
| 耗电测试 | 1 小时后台播放、8 小时待机、批量下载 | Battery Historian | 发布前 |
| 性能测试 | 启动、列表、搜索、下载吞吐、内存 | Macrobenchmark + Profiler | 发布前 |
| 安全测试 | 明文传输、Token 泄漏、日志脱敏、签名、依赖漏洞 | MobSF/OSV/人工 | 发布前 |
| 无障碍测试 | TalkBack、字体缩放、对比度、触控目标 | Accessibility Scanner | 发布前 |
| 稳定性 |  Monkey 8 小时 / 播放 4 小时 / 下载 2 小时 | Monkey + 长稳脚本 | 发布前 |

### 9.3 代表机型

| 级别 | 机型/系统 | 用途 |
| --- | --- | --- |
| A（主力） | 小米 14 / HyperOS（Android 14） | 性能、通知、后台、下载 |
| A（主力） | 华为 Mate 60 / HarmonyOS 4（Android 兼容层） | 无 GMS、厂商后台策略 |
| B（覆盖） | OPPO Find X7 / ColorOS 14 | 厂商 ROM、通知权限 |
| B（覆盖） | vivo X100 / OriginOS 4 | 厂商 ROM、后台限制 |
| C（底线） | Android 8.0 模拟器/低端真机 | minSdk 兼容、内存 |
| C（新系统） | Android 15/16 模拟器 | targetSdk、edge-to-edge、16KB |
| 折叠屏 | 小米 MIX Fold / 三星 Fold | P2 展开态不破版 |

### 9.4 发布门槛

- P0 验收表全绿；无 blocker/critical 缺陷；major 缺陷有明确规避方案。
- 崩溃自由用户 ≥ 99.5%（灰度 3 天）；ANR ≤ 0.3%。
- 启动/起播/耗电达标；下载成功率 ≥ 98%。
- 签名、版本、包名、权限、隐私清单全部通过自动校验。
- 回滚包可用；线上 `latest.json` 与 Release 资产一致。
- 法务/合规确认 AI 提示、版权、隐私政策、App 备案信息。

### 9.5 缺陷分级

| 级别 | 定义 | 处理时限 |
| --- | --- | --- |
| Blocker | 无法启动/无法播放/数据丢失/安全问题 | 立即修复，阻塞发布 |
| Critical | 核心链路不可用（下载全失败、配对不可用） | 24 小时内 |
| Major | 功能异常但有规避路径 | 当前版本修复或排期 |
| Minor | 视觉/文案/低频问题 | 下个版本 |

---

## 10. 附录

### 附录 A：GitHub 竞品调研

> 调研时间：2026-11-24。Star 数为当时近似值，会随时间变化；仅用于选型参考，不构成代码许可授权。表中 AntennaPod（8.3k）、Audiobookshelf（移动端 2.8k / 服务端 14.5k）、Voice（3.0k）为三个主流项目；Tsacdop、Podcini 为同品类小样本，用于补齐 Flutter / Compose 技术栈对照，不作为「高星」数量凑数。

| 项目 | 定位 | Star（约） | 语言/架构 | 许可证 | 关键能力 | 社区反馈/边界 | 对本项目的结论 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| [AntennaPod](https://github.com/AntennaPod/AntennaPod) | 开源播客管理器/播放器 | 8.3k | Java 97.7%；模块化 Gradle（app/core/net/parser/storage/playback/ui）；Media3/ExoPlayer；SQLite | GPL-3.0 | 订阅/RSS、下载/自动下载、队列、倍速、章节、睡眠定时、文稿、gPodder 同步、Android Auto/Cast、桌面小组件 | 代码量大、Java 旧栈、UI 偏传统；跨端同步依赖外部 gPodder 服务；设置项多 | **借鉴**离线优先、队列、自动下载、媒体会话；**不复制代码**（GPL） |
| [Podcini](https://github.com/XilinJia/Podcini) | AntennaPod 的 Compose 现代化分支 | 约 230（原项目已停更，后继 Podcini.X） | Kotlin、Jetpack Compose、Media3、Realm、Coil | GPL-3.0 | 播客播放、变速、文稿/TTS、转录、搜索、队列、睡眠定时 | 功能多、设置复杂；原项目 2025-01 停止维护；项目年轻、文档相对少 | **借鉴** Compose + Media3 组合、文稿同步；**避免**设置过载 |
| [Audiobookshelf App](https://github.com/advplyr/audiobookshelf-app) | 自建有声书/播客服务端官方移动端 | 2.8k（服务端 14.5k） | Vue/Nuxt + Capacitor（Android/iOS 共用 Web 层） | GPL-3.0 | 多用户进度同步、离线下载、后台下载恢复、Android Auto、电子书 | WebView 混合架构性能受限；Beta 阶段下载/连接问题较多（Release Notes 有修复记录）；必须自建服务端 | **借鉴**账号-服务端同步模型、下载中心交互；**不采用** WebView 壳 |
| [Voice](https://github.com/PaulWoitaschek/Voice) | 极简本地有声书播放器 | 3.0k | Kotlin 96%、Jetpack Compose、Media3 | GPL-3.0 | 本地文件夹扫描、章节、睡眠定时淡出、书签、倍速、跳过静音、自动回退、Android Auto | 仅本地文件、无云端账号/流媒体；库扫描与文件命名依赖用户习惯 | **借鉴**睡眠定时、书签、章节、极简播放器；**不采用**纯本地模型 |
| [Tsacdop](https://github.com/tsacdop/tsacdop) | Flutter 播客播放器 | 531 | Flutter/Dart；audio_service + just_audio + sqflite + workmanager | GPL-3.0 | RSS 播客、播放、倍速、睡眠定时、下载、搜索 | 插件生态与后台可靠性依赖原生桥；社区规模较小；跨平台引擎带来包体 | **不采用** Flutter 作为核心；仅参考交互 |

**调研结论**

1. **离线优先是音频产品的共同底座**：AntennaPod / Audiobookshelf / Voice 都把「下载 + 本地库 + 断点续播」当第一能力，而不是附属功能。
2. **现代栈收敛为 Kotlin + Compose + Media3**：Podcini / Voice 证明该组合可做出高质量播放器；AntennaPod 的 Java 栈虽成熟但历史包袱重。
3. **账号同步是分水岭**：Audiobookshelf 用服务端账号实现多端；AntennaPod 依赖外部 gPodder；MorningBrief 已有后端账号体系，应直接做「账号 + 服务端进度」而不是本地孤岛。
4. **不要做成「设置迷宫」**：竞品的共同痛点是功能堆叠导致设置复杂；本产品应把 P0 设置控制在 1 屏内，进阶项放二级。
5. **UI 不是越像原生越好**：保留品牌识别（商务蓝、浅白、卡片）比套用 Material 默认色更重要。

### 附录 B：借鉴 / 不借鉴清单

| 竞品能力 | 是否借鉴 | 说明 |
| --- | --- | --- |
| 离线下载、批量、断点、自动清理 | ✅ | 直接解决小程序短板；作为 P0/P1 |
| 后台播放 + 媒体通知 + 锁屏/耳机 | ✅ | 原生核心价值；P0 |
| 睡眠定时淡出、章节结束 | ✅ | 提升睡前场景；P1 |
| 文稿同步高亮、章节导航 | ✅ | 已有文稿数据，成本可控；P1 |
| 书签/时间戳笔记 | ✅（P2） | 学习场景增值；先保证基础体验 |
| 自动下载新节目 | ✅（P1） | 通勤「打开就有」；需空间策略 |
| Android Auto | ✅（P1） | 驾驶人群 20%；先做基础浏览/播放 |
| 桌面小组件 | ✅（P2） | 提升桌面触达；非首发必需 |
| 本地文件导入 / OPML / RSS 订阅 | ❌ | 破坏内容审核与版权边界；产品是封闭内容平台 |
| 自建服务器/多服务端 | ❌ | 只有一套官方后端，避免用户配置 |
| Chromecast / DLNA | ❌（P2 评估） | 国内使用率低，与车机场景重叠 |
| 复杂 DSP/均衡器 | ❌ | 语音内容不需要；增加包体与耗电 |
| 社交/评论信息流 | ❌ | 保留单集评论即可，不做社区 |
| GPL 代码直接复用 | ❌ | 许可污染；只参考架构与交互 |

### 附录 C：小程序 18 页 → App 承载映射

| 小程序页面 | App 路由 | 迁移方式 | 备注 |
| --- | --- | --- | --- |
| `index` | `home/today` | 重构为 Compose 首页 + 迷你播放器 | 保留频道胶囊与续播 |
| `history` | `home/updates` | 列表 + 筛选 + 分页 | 队列角标迁移到 Tab |
| `profile` | `profile` | 重构 | 统计/课程/入口 |
| `detail` | `episode/{id}` | 重构 | 文稿/评论/来源 |
| `search` | `search` | 重构 | 搜索历史本地 |
| `channels` | `channels` | 重构 | 订阅 |
| `course` | `course/{channelId}` | 重构 | 章节/批量下载 |
| `download` | `library/downloads` | 合并到资料库 | 增加管理/空间 |
| `favorites` | `library/favorites` | 合并到资料库 | 类型筛选 |
| `recent` | `library/recent` | 合并到资料库 | 清空/续播 |
| `queue` | `queue` | 重构 + 播放器弹层 | 拖拽排序 |
| `settings` | `settings` | 重构 | 增加下载/通知/外观 |
| `preferred-settings` | `onboarding` + `settings` | 合并 | 首启引导 |
| `feedback` | `feedback` | 重构 | 可附日志（P1） |
| `about` | `about` | 重构 | 版本/许可 |
| `agreement` | `about/agreement` | 静态页 |  |
| `privacy` | `about/privacy` | 静态页 | 权限说明 |
| `webview` | 系统浏览器/内置 WebView | 替代 | 来源原文 |

### 附录 D：接口清单（复用/新增）

**复用（现有 `/api/v1`）**：`episodes/today`、`episodes/history`、`episodes/search`、`episodes/{id}`、`episodes/{id}/script`、`playlogs/progress`、`playlogs/progress/{id}`、`playlogs/recent`、`favorites`、`favorites/check/{id}`、`channels`、`subscriptions/channels`、`courses/{channel_id}/progress`、`comments`、`users/stats`、`users/profile`、`users/avatar`、`feedbacks`、`account/data`、`client/report`、`cos/presign-upload`、`auth/logout`。

**新增（P0）**：`app/config`、`auth/app/pair/create`、`auth/app/pair/confirm`、`auth/app/pair/poll`、`auth/app/refresh`。

**新增（P1）**：`auth/app/unbind`、`users/preferences`（偏爱频道跨端同步）、`playlogs/progress/batch`（离线批量补传）、`feedbacks` 附件字段、`episodes/{id}` 的 `audio_sha256`。

**兼容约定**：响应保持 `{code,message,data}`；新增字段可选；旧 App 不因新增字段崩溃；`code=0` 成功；401 走刷新/重新配对。

### 附录 E：AirMirror 复用资产索引

| 文件/目录 | 复用内容 | 注意 |
| --- | --- | --- |
| `scripts/build.ps1` | 参数集、JDK/SDK 检查、版本补丁生成、测试/打包、产物复制 | 移除 PC 相关；新增 Flavor/Bundle |
| `scripts/release.ps1` | `-DryRun/-Tag/-SkipBuild/-SkipTests/-Notes`、前置检查、aapt 复核、GitHub 双通道、失败回滚 | 移除 `-SkipPc`；新增 COS/rollout |
| `app/build.gradle.kts` | `versionPatch`、`versionCode` 派生、签名配置、APK 重命名 | 包名/版本前缀改为 MorningBrief |
| `.build-state/` | `patch-sequence.json`、`patch.txt` | 加入 `.gitignore`，不随 `release/` 清理 |
| `release/` 布局 | debug/release/build/.gradle/kotlin/scannerwork | 保持产物可清理、可重建 |
| `README.md` 构建/发布章节 | 命令示例、凭据通道、版本约定 | 改为 MorningBrief 仓库地址 |
| `LICENSE` / `NOTICE` | Apache-2.0 许可与第三方声明 | 复制脚本需保留版权说明 |

**复用边界**：不复制 AirMirror 的业务源码、UI、协议实现、测试资产；仅复用构建/发布脚本与版本约定。AirMirror 许可证为 Apache-2.0，允许衍生使用，但需保留 `NOTICE` 与版权声明。

### 附录 F：参考资料

**Android 官方**

- Media3 / ExoPlayer：<https://developer.android.com/media/media3>
- MediaSession 与后台播放：<https://developer.android.com/media/media3/session>
- Jetpack Compose：<https://developer.android.com/compose>
- Material 3：<https://m3.material.io/>
- WorkManager：<https://developer.android.com/topic/libraries/architecture/workmanager>
- Baseline Profiles：<https://developer.android.com/topic/performance/baselineprofiles>
- Android Auto：<https://developer.android.com/training/cars>
- 16 KB page size：<https://developer.android.com/guide/practices/page-sizes>
- 应用内更新：<https://developer.android.com/guide/playcore/in-app-updates>（非 Play 分发时使用 `PackageInstaller`/FileProvider）

**项目内部**

- 《需求规格说明书》V1.2
- 《概要设计说明书》V1.6
- 《需求规格说明书-小程序功能补充》
- 《需求规格说明书-小程序多频道适配》
- `apps/miniprogram/app.json`、`services/api.js`、`services/audio.js`、`services/download.js`
- `backend/app/routers/api/*.py`、`backend/app/core/response.py`、`backend/app/core/auth.py`
- `D:\code\otherProjects\AirMirror\scripts\build.ps1`、`release.ps1`、`app/build.gradle.kts`、`README.md`

**竞品**

- AntennaPod：<https://github.com/AntennaPod/AntennaPod>
- Podcini：<https://github.com/XilinJia/Podcini>
- Audiobookshelf App：<https://github.com/advplyr/audiobookshelf-app>
- Voice：<https://github.com/PaulWoitaschek/Voice>
- Tsacdop：<https://github.com/tsacdop/tsacdop>

### 附录 G：待确认问题

| 编号 | 问题 | 影响 | 建议 |
| --- | --- | --- | --- |
| O-01 | 生产 API 正式域名与证书 | 无法公开分发/更新 | 尽快确定独立域名，禁止使用开发隧道 |
| O-02 | App 备案/软著/隐私检测进度 | 影响国内商店上架 | 与开发并行启动 |
| O-03 | 小程序「绑定 App」入口排期 | 影响老用户迁移 | 与 App P0 同期上线 |
| O-04 | 音频源是否稳定提供 MP3 + HLS 双格式 | 影响下载/兜底 | 生产端确认；下载优先 MP3 |
| O-05 | `audio_sha256` 是否可由生产端写入元数据 | 影响下载校验 | P1；没有则用大小校验 |
| O-06 | 是否接入厂商推送 | 影响新节目提醒覆盖率 | V1 本地提醒；P1 评估 |
| O-07 | 国内商店首发还是 GitHub 先行 | 影响发布节奏 | GitHub 先行，商店 P1 |
| O-08 | 评论内容审核责任与举报入口 | 合规风险 | 上线前法务确认；必要时 V1 只读评论 |
| O-09 | 下载版权边界（整课离线） | 版权风险 | 仅 App 私有目录；不导出；内容方确认 |
| O-10 | 是否保留小程序订阅消息 | 双端触达策略 | 保留；App 本地提醒为主 |

### 附录 H：术语表

| 术语 | 说明 |
| --- | --- |
| P0/P1/P2 | 必须/建议/可选优先级 |
| Media3 | AndroidX 媒体库，含 ExoPlayer、MediaSession、缓存与离线下载 |
| MediaSessionService | 承载后台播放与系统媒体控制的 Service |
| HLS | HTTP Live Streaming，分片流媒体协议 |
| SimpleCache | Media3 的磁盘缓存实现 |
| WorkManager | Android 后台任务调度库，适合下载/同步/提醒 |
| Pairing Code | 6 位一次性配对码，用于 App 绑定小程序账号 |
| Tombstone | 收藏删除的本地标记，防止多端同步复活 |
| DoD | Definition of Done，完成定义 |
| aapt / apksigner | Android SDK 的包信息与签名校验工具 |
| 16KB page size | Android 15+ 对 native 库内存页大小的兼容要求 |

### 附录 I：调研方法与声明

- **调研方法**：GitHub 仓库主页/README/Release Notes/架构文档 + 公开趋势页面；星数为 2026-11-24 近似值；功能与痛点以仓库公开说明与版本记录为依据，不评价未公开的内部实现。
- **许可声明**：AntennaPod、Podcini、Audiobookshelf、Voice、Tsacdop 均为 GPL-3.0；本项目仅参考架构与交互，不复制其代码、资源或文案。AirMirror 为 Apache-2.0，复用脚本需保留 `NOTICE` 与版权声明。
- **数据声明**：本 PRD 中的小程序页面数、频道类型、接口路径、判定阈值均来自当前仓库代码与文档；竞品星数来自公开页面，可能随时间变化。
- **文档维护**：需求变更需更新本文件版本号与变更记录；实现完成后在 MTask 回写验证结论与 commit。

---

## 变更记录

| 版本 | 日期 | 变更人 | 说明 |
| --- | --- | --- | --- |
| V1.0 | 2026-11-24 | MorningBrief 产品组 | 首版：小程序基线、竞品调研、原生架构、UI/UX、工程化与验收标准 |



