# T06382 真机启动性能基线（Samsung SM-G9980）

日期：2026-11-29
构建：`7c65a28`（`docs(android): 回写应用级删除与 48dp 滚动扫描闭环`）
包：`com.morningbrief.app` / `1.0.0` / `261126001`

## 结论

- **AC-08 包体合规已通过**：新构建的 release APK 为 3.24 MiB，低于 35 MiB；16KB 对齐、v2 签名、包名/版本/minSdk/targetSdk 均通过；APK 内未发现 `.jks/.keystore/.pem/.p12` 密钥或证书文件条目。
- **AC-11 仅完成“启动”维度，不能标全绿**：Samsung SM-G9980（Android 15）冷启动 P95 195ms、温启动 P95 105ms、热启动 P95 81ms；但该机是旗舰机，不是 PRD 要求的“中端机”，且起播延迟、1 小时后台播放耗电、8 小时待机耗电均未测。
- **T06382 继续保持 `todo / verified=false`**：当前数据只能证明该旗舰机上的启动性能余量充足，不能替代代表中端机 P90、起播和功耗验收。

## 1. 发布产物

| 产物 | 大小 | SHA-256 |
| --- | ---: | --- |
| `app-release.apk` | 3,393,889 B / 3.237 MiB | `32DFEBAF4FC3C2C1A0BC815D61D3388821DAD74E8FCDBA23EA6B64E22CB38CE1` |
| `app-release.aab` | 6,887,897 B / 6.569 MiB | `79506979193F53075B5C51B28058266FF0AF336E0E2330B75A49C1FECB7EEF56` |

- 构建：`:app:assembleRelease :app:bundleRelease`，`BUILD SUCCESSFUL in 9m 42s`，588 tasks；日志 `E:\t06382-build-20261129.log`。
- 签名：APK Signature Scheme v2 通过；证书 SHA-256 `d2ce0dc265c284ca1cd5b394c05dca6070eaa57c16c6b55136eed3f862e6b271`，与既有 release keystore 一致。
- 包信息：`versionCode=261126001`、`versionName=1.0.0`、`minSdk=26`、`targetSdk=35`。
- 对齐：`zipalign -c -P 16 -v 4` 退出码 0，输出 `Verification succesful`。
- 合规脚本：`verify-apk.ps1` 输出 `OK package=com.morningbrief.app versionName=1.0.0 versionCode=261126001 size=3.24 MiB align=16KB signature=verified`。

## 2. 设备

| 项 | 值 |
| --- | --- |
| 型号 | Samsung SM-G9980（Galaxy S21 Ultra 5G 国行） |
| 系统 | Android 15 / API 35 |
| ABI | arm64-v8a |
| 屏幕 | 1440×3200，物理密度 450，Overlay 560 |
| 动画缩放 | window/transition/animator 均为 0（测试机原有设置） |
| 电池 | 100%，状态 5（充满/充电） |
| 安装 | `adb install -r` 成功；`lastUpdateTime=2026-11-29 18:59:32` |

该机属于 2021 年旗舰档位，**不是 PRD 所述中端机**；下列数据只代表该机型。

## 3. 方法

1. 用当前 HEAD 重建并签名 release APK，`adb install -r` 覆盖安装；安装后确认版本号和更新时间。
2. 设备保持亮屏、解锁、充电，动画缩放为测试机既有 0；不修改 CPU/GPU 调度或刷新率。
3. 每类先跑 3 次预热，不计入统计；正式样本 20 次。
4. 冷启动：`am force-stop com.morningbrief.app` 后等待 1s，再 `am start -W -n com.morningbrief.app/.MainActivity`。
5. 温启动：按 `BACK` 结束 Activity、保留进程，等待 2s 后启动；全部样本 `LaunchState=WARM`。
6. 热启动：按 `HOME` 退到桌面，等待 3s 后启动；全部样本 `LaunchState=HOT`。
7. 读取 `am start -W` 的 `TotalTime`（ActivityManager 报告的启动到首帧耗时），按最近秩计算 P50/P90/P95。

## 4. 结果

| 场景 | 样本 | 最小 | P50 | P90 | P95 | 最大 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 冷启动 | 20 | 165ms | 183ms | 191ms | 195ms | 199ms |
| 温启动 | 20 | 68ms | 87ms | 102ms | 105ms | 119ms |
| 热启动 | 20 | 54ms | 62ms | 70ms | 81ms | 82ms |

与阈值的对照：

| 指标 | 阈值 | 本次结果 | 判定 |
| --- | --- | --- | --- |
| 冷启动（任务描述） | ≤2s，P50/P95 | P50 183ms / P95 195ms | 本机通过 |
| 冷启动（PRD 6.5） | ≤1.5s，中端机 P90 | 本机 P90 191ms | 本机通过，**不能替代中端机结论** |
| 首页缓存首帧 | ≤0.5s，不因 UI 升级回退 >10% | 温启动 P95 105ms、热启动 P95 81ms（`TotalTime` 代理值） | 仅供参考；未做 Macrobenchmark 首帧指标 |
| APK 体积 | ≤35 MiB | 3.237 MiB | 通过 |
| 16KB 对齐 | 必须 | `zipalign -c -P 16` 通过 | 通过 |
| 签名 | release 证书 | v2 通过，证书指纹一致 | 通过 |

启动结果全部为 ActivityManager `TotalTime`，未接入 Macrobenchmark/FrameTimingMetric，因此不能把 P90/P95 当作帧级 `frameDurationCpuMs` 或 Jank 统计。

## 5. 未完成项

- 代表机型覆盖：本机只有 Samsung SM-G9980 / Android 15；PRD/T06382 要求的 Android 8/12/15 多厂商代表机未齐。
- 中端机口径：本机为旗舰，不能给出“中端机 P90 ≤1.5s”的达标结论。
- 起播延迟：release 包当前无节目内容，未测本地起播 ≤300ms / 任务描述起播 ≤1.5s。
- 后台功耗：未测 1 小时后台播放 ≤4%、8 小时待机耗电；本轮只完成启动和包体。
- 列表掉帧、点击反馈：无 Macrobenchmark/JankStats 采样，未测 PRD 的掉帧 <1%、点击 ≤100ms。
- 明文密钥：`verify-apk.ps1` 只检查 APK 条目扩展名，未做全量二进制 secret 扫描。

## 6. 证据

- `evidence/t06382-coldstarts.csv`：20 次冷启动明细。
- `evidence/t06382-warmstarts.csv`：20 次温启动明细。
- `evidence/t06382-hotstarts.csv`：20 次热启动明细。
- `evidence/t06382-startup-summary.json`：汇总统计、包体、哈希与设备口径。
- `evidence/t06382-device-env.json`：设备、屏幕、动画缩放、电池、安装版本。
- `evidence/t06382-release-verify.txt`：`verify-apk.ps1` 输出。
- `evidence/t06382-release-signature.txt`、`evidence/t06382-release-zipalign.txt`、`evidence/t06382-release-badging.txt`：签名、对齐、清单原始输出。

## 7. 复现

构建需在仓库外读取 release keystore 属性，命令中不保存密码：

```powershell
$props = @{}
Get-Content 'E:\Android\keys\morningbrief-release.properties' | ForEach-Object {
  $kv = $_ -split '=', 2
  if ($kv.Count -eq 2) { $props[$kv[0].Trim()] = $kv[1].Trim() }
}
$gradleArgs = @(
  '--no-daemon','--console=plain','--offline','--no-build-cache',
  ("-PkeystoreFile={0}" -f $props['storeFile']),
  ("-PkeystorePassword={0}" -f $props['storePassword']),
  ("-PkeyAlias={0}" -f $props['keyAlias']),
  ("-PkeyPassword={0}" -f $props['keyPassword']),
  ':app:assembleRelease',':app:bundleRelease'
)
& .\gradlew.bat @gradleArgs
```

启动采样命令：

```powershell
$adb = 'E:\Android\sdk\platform-tools\adb.exe'
$pkg = 'com.morningbrief.app'
$act = 'com.morningbrief.app/.MainActivity'
& $adb -s R5CR716VVEM shell am force-stop $pkg
Start-Sleep -Milliseconds 1000
& $adb -s R5CR716VVEM shell am start -W -n $act
```

温启动需先 `input keyevent KEYCODE_BACK` 结束 Activity 并保留进程；热启动用 `KEYCODE_HOME` 退到桌面后启动。完整明细见上述 CSV。
