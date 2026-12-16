# MorningBrief 二期待办与未验证任务复核（2026-12-16）

> 范围：MTask 项目「MorningBrief二期」（`3c5b7f96-7ac3-46ec-b4db-9a5908bde9d3`）当前清单 23 条 = 7 条 `todo` + 16 条 `done + verified=false`。
> 口径：只把本轮真实执行、可复现的证据写进结论；没有新增证据的条目沿用 2026-12-15 复核结论，不重复造证据、不伪标 `verified`。
> 上轮报告：`docs/reviews/MorningBrief二期-未验证任务复核-20261215.md`。基线：`HEAD 4d46fe67`。

## 一、本轮实际执行的门禁

| # | 门禁 | 命令 | 结果 |
|---|---|---|---|
| 1 | Python 语法 | `python -m py_compile check_ota.py render_privacy.py`（`apps/android/scripts/android/`） | 退出码 0 |
| 2 | Kotlin 编译 | `:core:designsystem:compileDebugKotlin :feature:home:compileDebugKotlin :app:compileDebugAndroidTestKotlin`（`--offline`，JAVA_HOME=zulu17.52.17-ca-jdk17.0.12，ANDROID_HOME=Android SDK） | 退出码 0 |
| 3 | 单测 | `:core:designsystem:testDebugUnitTest :feature:home:testDebugUnitTest`（同上一次构建） | 退出码 0 |

第 2、3 项为同一次 Gradle 调用：`BUILD SUCCESSFUL in 5m 40s`，退出码 0（本轮未改代码，属既定门禁复跑）。

## 二、011 → 261214001 应用内升级实测（Android 14 模拟器）

| 项 | 结果 |
|---|---|
| 设备 | AVD `mb_clean_34`（`emulator-5554`，1080×1920，density 420，无窗口运行） |
| 被测包 | release `com.morningbrief.app` `1.0.0-20261211-001` / `261211001` |
| 候选清单 | 本机临时 OTA 桩（`127.0.0.1:8000`）经 Tailscale Funnel 暴露 `https://desktop-g10o4nl.tailbca47.ts.net/news/ota/update-manifest.json`：`latestVersionCode=261214001`，`downloadUrl=…/news/ota/MorningBrief-1.0.0-20261214-001-universal-release.apk`，`sha256=783ab15d…e733`，`expectedSignatureSha256=ef50fb32…e221d` |
| 网络前置 | 模拟器默认网络为 partial connectivity（缺 `NET_CAPABILITY_VALIDATED`）→ App `NetworkState.available=false`，设置页「检查更新」置灰并显示「离线不可用」；将 captive portal 探测指向本机 `/generate_204` 后网络转 VALIDATED，App 进入在线态 |
| 清单拉取 + 版本比较 | **PASS**：更新页刷新远程清单成功，文案「发现新版本 261214001，当前版本 261211001。」 |
| 下载 | **未完成**：服务端日志 `GET /ota/MorningBrief-1.0.0-20261214-001-universal-release.apk 200`，进度 2%→4%→26%→36%→51% 后页面报「更新失败：timeout」（`UpdateManager` `readTimeout=20_000`） |
| 重试 | 重置模拟器网络（飞行模式开关 + `adb emu network speed full`）后再试两次：分别停在 59–61% 与 12% 后停滞，最终模拟器进程中途退出 |
| 链路实测 | 模拟器→Funnel 约 10–25 KB/s（11.2 MB 包需约 8–18 分钟）；宿主机经 Tailscale 直连拉同一 APK 约 0.1 s |
| hosts 加速尝试 | `adb root` 可用；`adb remount` 被锁 bootloader 拒绝；`mount --bind` 只在 adb shell 挂载命名空间可见；toybox 0.8.9 的 `nsenter -t 1 -m` 解析为 `/proc/0/ns/mnt` 无法进入 init 命名空间 → 应用进程看不到 hosts 改动，未生效 |
| 签名校验 / 拉起系统安装器 | 未到达（下载未完成） |
| 生产 OTA 清单 | 未改动：`backend/data/ota/update-manifest.json` 仍为 `261210006` |

证据截图（`docs/verification/T06375/ota-20261216/`，按 `.gitignore` 不入库）：

- `ota-01-settings.png`：设置页「检查更新 · 当前版本 1.0.0-20261211-001」
- `ota-02-check.png`：更新页「发现新版本 261214001，当前版本 261211001。」
- `ota-03-downloading.png`：下载中进度态

结论：011 生产包上的「拉清单 → 版本比较 → 更新页渲染 → 发起下载」链路已在模拟器实测通过；「完整下载 → SHA-256 与签名指纹校验 → 拉起系统安装器 → 覆盖安装」这一段受测试链路带宽限制本轮仍未走通。

## 三、23 条任务逐项结论

| 任务 | 状态 | 本轮结论 | 未闭环缺口 |
|---|---|---|---|
| T08746 Logo 与毛发 3D 渲染 | done | 无新增证据，沿用 12-15 结论 | 品牌方最终视觉签字 |
| T08732 全按钮图标化与点击动画 | done | 无新增证据 | 按压动效录屏、深浅色/多分辨率矩阵 |
| T07185 迷你播放器全屏过渡 | done | 无新增证据 | 低端机掉帧复测、过渡录屏 |
| T07184 首页到详情共享过渡 | done | 无新增证据 | 同上 |
| T06568 全量 AC 验收（续1） | done | 无新增证据 | NFR-01 掉帧 4.20%/2.22% > 1% |
| T06566 Android Auto 回归 | done | 无新增证据 | 无真实 DHU/车机 |
| T06565 晨间离线包 | done | 无新增证据 | 未等真实 06:30 触发、未压磁盘 <500MB |
| T06384 无障碍与合规守卫 | done | 编译与单测门禁复跑绿（本轮门禁 1–3），无设备侧新增 | 播放/暂停/切集 TalkBack 路径、Scanner 清零（T07169） |
| T06381 全量 AC 验收 | done | 无新增证据 | AC-04 真实小程序/后端 |
| T06380 发布签名与商店材料 | done | 无新增证据 | AAB、审核视频、证书登记（T08633）、keystore 备份（T08634） |
| T06378 Android Auto 支持 | done | 无新增证据 | 无真实车机 |
| T06377 播放增强 | done | 无新增证据 | 听感增益无法量化 |
| T06376 自动下载新节目 | done | 无新增证据 | 未等 24h 真实时间窗 |
| T06375 应用内更新与崩溃收集 | done | **本轮新证据**：011 生产包模拟器拉取候选清单成功并显示「发现新版本 261214001，当前版本 261211001」；下载因链路带宽超时未走完 | 完整下载/校验/安装器唤起未走通；OTA 未切 261214001；脱敏无敏感样本实测；反馈附件上传未实现（P1） |
| T06373 课程与有声书 | done | 无新增证据 | 章节状态需真实后端 |
| T06370 配对码登录与多端同步 | done | 无新增证据 | 缺真实后端与真实小程序 |
| T08634 keystore 离线备份 | todo | 无新增证据 | 密码管理器与离线介质需人工 |
| T08633 上传密钥重置 | todo | 无新增证据 | 商店开发者后台权限 |
| T07191 8–12 人可用性测试 | todo | 无新增证据 | 用户、主试、场地、知情同意 |
| T07169 Accessibility Scanner 清零 | todo | 无新增证据 | 可安装 Scanner 的设备 |
| T06385 发布检查单与回滚方案 | todo | 无新增证据 | 公网隐私页、AAB、261214002 回滚包、`check_ota` PASS、值班签字 |
| T06383 7 天稳定性 | todo | 无新增证据 | 独立测试机与 7×24 时间窗 |
| T06382 性能与功耗 | todo | 无新增证据 | 多厂商真机 + 功耗仪 |

**本轮没有任何任务满足 `verified=true` 的条件**：16 条 `done` 任务的缺口仍落在外部资源（真机、车机、真实后端/小程序、商店后台、品牌签字）、未实现功能（反馈附件上传）或测试链路条件（模拟器→Funnel 带宽）上；7 条 `todo` 任务的阻塞条件无变化。

## 四、Git 与忽略规则

- 本轮变更：仅新增本报文（`docs/reviews/MorningBrief二期-未验证任务复核-20261216.md`），无业务代码改动。
- `.gitignore` 复核：`docs/verification/` 已忽略（本轮模拟器截图不入库）；临时 OTA 桩、manifest 与 APK 副本、门禁日志均在仓库外（`%TEMP%`），未进工作区。

## 五、MTask 回写状态

| 任务 | 回写动作 |
|---|---|
| T06375 | 「处理结果」追加 `2026-12-16 复核（本轮新增）` 节（模拟器 011 → 候选清单拉取/版本比较 PASS、下载超时与链路数据、hosts 加速未生效原因、生产清单未动） |
| 其余 22 条 | 无新增证据，记录不改，结论以本报第三节为准 |

状态均未改动：16 条 done 维持 `done + verified=false`，7 条 todo 维持原状。

## 六、下一步建议

1. **T06375**：在带宽正常的网络（或把候选 APK 放到 App 可直接以正常速度拉取的 HTTPS 站点）下重做 011 → 261214001 的完整下载/校验/安装器唤起实测；补崩溃脱敏的敏感样本运行时断言。
2. **T06385**：补 AAB、上传公网隐私页、在可访问 GitHub 资产的网络重跑 `check_ota.py` 拿 PASS、重建 `261214002` 回滚包，最后走值班签字。
3. **T06384 / T07169**：在可联网设备补三条 TalkBack 人工路径并安装 Scanner 完成五页清零。
4. **T06382 / T06383 / T07191**：需要多厂商真机、独立测试机与真实用户，属采购/排期事项，不由代码侧推进。