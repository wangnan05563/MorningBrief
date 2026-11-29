# T06572 REQ-011 隐私政策排版统一验收

- 任务：T06572 `[PRD] 实现：隐私政策排版统一`
- 需求：REQ-011（矩阵编号 REQ-127）
- 日期：2026-11-28
- 设备：emulator-5590 / hud1080_small / API 34 / 1080x2340 480dpi
- 范围：隐私政策与用户协议的 Markdown 解析、页面头部、章节/列表排版；合规文案不变

## 1. 实现落点

| 文件 | 改动 |
| --- | --- |
| `apps/android/app/src/main/kotlin/com/morningbrief/app/LegalScreen.kt` | 解析模型改为 `LegalDocument(title, effectiveDate, sections)`，`LegalBlock` 区分 `Paragraph/Ordered/Bullet`；保留 H1 标题与生效日期，按空行拆段，编号项和 `-` 项独立成行；仅剥离 Markdown 的 `**` 与反引号。 |
| 同上 | 页面头部改为 `MBCapsuleNav` + `MBIconButton(MBIcon.Back)`，与设置页一致；底色 `colors.page`，卡片 `colors.card` + `cornerLarge` + 16dp 内边距。 |
| 同上 | 章节标题 `titleLarge`（20sp），正文 `bodyLarge`（16sp/26sp）；编号列 30dp 右对齐 + 4dp 间距，列表续行与正文左缘对齐；无序项使用品牌色圆点。 |
| 同上 | 文档标题和“生效日期：2026-11-26”置顶；隐私页三张补充卡、删除本地数据按钮、公开 GitHub 地址、用户协议页均保留；删除确认逻辑未改。 |
| `apps/android/app/src/androidTest/kotlin/com/morningbrief/app/LegalScreenUiTest.kt` | 新增单用例 `privacyAndTermsShareUnifiedLegalLayout`，同一测试内通过 `key(kind)` 从隐私页切到协议页，断言标题、日期、首节、编号条目、补充卡、公开地址、协议第六节及“协议页无删除入口”，并留存六张页面截图。 |

合规资产 `apps/android/app/src/main/assets/legal/privacy_policy.md`（9 节）与 `terms.md`（6 节）保持原样，`git diff --stat` 为空。

## 2. 验收证据

| 证据 | 内容 |
| --- | --- |
| `evidence/t06572-privacy-before.png` | 改造前：H1 与生效日期缺失，编号列表挤成整段，返回为文字按钮 |
| `evidence/t06572-privacy-top.png` | 改造后：文档标题、生效日期、章节标题、编号列表层级清晰 |
| `evidence/t06572-privacy-rights.png` | “五、你的权利”长编号列表，续行与正文左缘对齐 |
| `evidence/t06572-privacy-supplements.png` | 第八/九节与“权限说明”补充卡采用统一卡片 |
| `evidence/t06572-privacy-tail.png` | AI 内容标识、数据删除说明、删除按钮、公开地址完整保留 |
| `evidence/t06572-terms-top.png` | 用户协议顶部复用同一布局 |
| `evidence/t06572-terms-tail.png` | 协议第六节与公开地址，未出现隐私页删除入口 |
| `evidence/t06572-unit-tests.txt` | 全模块 Debug 单元测试 `suites=15 tests=46 failures=0 errors=0 skipped=0` |
| `evidence/t06572-connected-tests.txt` | `LegalScreenUiTest` 仪器测试通过日志，`BUILD SUCCESSFUL in 1m 4s` |
| `evidence/t06572-test-legal-screen.xml` | 仪器测试 `tests=1 failures=0 errors=0 skipped=0 time=23.303` |

### 验证命令

```powershell
cd apps/android
$env:GRADLE_USER_HOME='F:\Android\gradle_cache'
$env:JAVA_HOME='E:\Android\jdk17\jdk-17.0.20.1+1'
$env:ANDROID_SERIAL='emulator-5590'
.\gradlew.bat testDebugUnitTest --console=plain
.\gradlew.bat :app:connectedDebugAndroidTest --console=plain `
  '-Pandroid.testInstrumentationRunnerArguments.class=com.morningbrief.app.LegalScreenUiTest'
```

结果：单元测试 `BUILD SUCCESSFUL in 16s`，46/46；仪器测试 `BUILD SUCCESSFUL in 1m 4s`，1/1。

## 3. 测试排障记录

- `assertExists` 无顶层 import，删除 import 后编译通过。
- 测试拆分两个方法时第二个方法等待超时；改为单测试内切换 `kind`。
- 普通 App `com.morningbrief.app` 在前台会遮挡测试宿主，`captureToImage` 的 `forceRedraw` 超时；运行前 `force-stop` 普通 App 并回桌面后稳定通过。
- 旧截图 `rm` 只删文件会留下 MediaStore 脏行，同名插入触发 `files._data UNIQUE`；按 `_display_name LIKE 't06572-%'` 删除媒体行后恢复。
- 首版编号与正文过紧，编号列由 24dp 调至 30dp 并增加 4dp 尾部间距，最终截图已复核。

## 4. 边界与缺口

- 本单仅调整排版与解析，不改变隐私政策/用户协议的合规措辞，不扩展 P2/P3。
- 隐私页保留既有的“权限说明 / AI 内容标识 / 数据删除”补充卡；其内容与 Markdown 部分章节语义重叠，属现有产品文案，本单不做删改。
- 未覆盖真机字体缩放与无障碍读屏；相关能力由 T06567（系统字体 200%）与后续需求追溯单覆盖。
