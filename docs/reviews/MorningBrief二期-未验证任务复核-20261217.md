# MorningBrief 二期未验证任务复核（2026-12-17）

> 范围：MTask 项目「MorningBrief二期」（`3c5b7f96-7ac3-46ec-b4db-9a5908bde9d3`）当前清单 23 条 = 7 条 `todo` + 16 条 `done + verified=false`。
> 口径：只把本轮真实执行、可复现的证据写进结论；其余条目沿用 2026-12-16 复核结论，不重复造证据、不伪标 `verified`。
> 上轮报告：`docs/reviews/MorningBrief二期-未验证任务复核-20261216.md`。基线：`HEAD 8cde5e9`。本轮聚焦 `T06385`（发布检查单与回滚方案）的剩余缺口。

## 一、本轮新增证据（全部落在 T06385）

| # | 缺口 | 动作 | 结果 |
|---|---|---|---|
| 1 | `check_ota` PASS 未取 | 清理 G10 hosts 残留（12-16 临时 `github.com → 140.82.114.3`）后重跑 `python apps/android/scripts/android/check_ota.py --json` | **PASS**：生产清单（指向 011）真实 GET `10,690,308` B，SHA-256 `93f9a161…1813` 与清单一致，`ok=true`、`evidence=download` |
| 2 | 同上（候选 261214001） | `check_ota.py --manifest https://github.com/wangnan05563/MorningBrief/releases/download/v1.0.0-20261214-001/latest.json --expect-sha256 783ab15d…e733 --json` | **PASS**：真实 GET `11,195,384` B，SHA-256 `783ab15d…e733` 与清单一致，`ok=true`、`evidence=download` |
| 3 | 本候选未产出 AAB | 定位签名材料 `D:\tools\keys\morningbrief-release.jks`（+`.properties`），在 `49777a91` 独立工作树（`core.autocrlf=false`，LF）执行 `build.ps1 -Release -Bundle -VersionPatch 20261214-001 -Online -SkipTests …` | **DONE**：`BUILD SUCCESSFUL in 1m 15s`；AAB 归档 `apps/android/release/release/MorningBrief-1.0.0-20261214-001-universal-release.aab`，`12,196,299` B，SHA-256 `55f775a454cb3acf7fd203558a07d1ab599147232b1bbdc57cb6fb7d52ec30ea`；`jarsigner -verify` 退出码 0；证书 SHA-256 `ef50fb32…e221d`；内置 `privacy_policy.md` 4,149 B / `9690198b1990` 与已发布 APK 一致 |
| 4 | 本候选专用回滚包缺失 | 同工作树 `build.ps1 -Release -Bundle -VersionPatch 20261214-002 -Online -SkipTests …` | **DONE**：APK `11,195,376` B / `3a25c7bc…970f`、AAB `12,196,316` B / `b2ff0553…10a2`，versionName `1.0.0-20261214-002` / versionCode `261214002`，同证书；归档 `E:\morningbrief-rollback\MorningBrief-Android-v1.0.20261214.002-rollback.apk/.aab` |
| 5 | 回滚包覆盖安装演练 | AVD `mb_clean_34`（Android 14，无窗口）：`adb install -r` 候选 `261214001` → `Success`；`adb install -r` 回滚包 `261214002` → `Success`；`am start -W -n com.morningbrief.app/.MainActivity` | **PASS**：`versionCode=261214002` / `versionName=1.0.0-20261214-002`；`Status: ok`、`topResumedActivity=…/.MainActivity`；crash buffer 无记录；截图 `E:\morningbrief-rollback\rollback-261214002-home.png` |

证据与明细已同步写入 `docs/store/android/release-checklist-261214001.md`（第一、四、五、六、七、八节 + 新增第九节）。

## 二、T06385 状态判定

- 已闭环：OTA 真实下载校验（生产清单 + 候选清单双 PASS）、AAB 归档、`261214002` 回滚包重建与模拟器覆盖安装。
- 仍阻断：公网隐私页仍旧版（本机无 COS 写权限，实测 403）、值班人签字、多厂商真机 / 商店后台 / 审核视频。
- 结论：**T06385 保持 `todo + verified=false`**（检查单仍不全绿），本轮把新增证据追加回写 `handle_result`。

## 三、其余 22 条任务

本轮无新增证据，全部沿用 2026-12-16 报告第二节缺口表与结论，不改变状态。

## 四、环境备注

- 签名材料位于 `D:\tools\keys\morningbrief-release.jks`（4,436 B）与 `morningbrief-release.properties`（167 B），仓库外保存；12-16 复核时未检索到该路径，本轮已确认可用并完成带签名构建。
- 工作树首次检出时受 Git 全局 `core.autocrlf=true` 影响，文本资源变为 CRLF（内置 `privacy_policy.md` 4,210 B / `b2c95edb`，与已发布 APK 的 4,149 B / `9690198b1990` 不一致）；已改为 `core.autocrlf=false` 重新检出后重建，AAB 内置文案哈希与已发布 APK 一致。
- 候选 APK 在 LF 工作树重建后 SHA-256 为 `1c01655a…225`（与已发布 `783ab15d…e733` 不同，属 zip 时间戳/签名块差异），未覆盖已发布 APK 与 GitHub Release 资产。
- 本轮临时文件（hosts 备份、check_ota / 构建 / 模拟器日志、独立工作树 `D:\mb_wt_49777a91`）已清理。