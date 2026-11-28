# T06560 我的页内容白卡操作行

## 目标与验收

- 关联验收：AC-09（我的页结构完整包含内容白卡）。
- 范围：听书分类下的四张白卡——“前往收听记录”“未订阅提示”“退出登录”“编辑个人资料”，操作行右侧箭头；不改变业务逻辑。

## 实现

1. 听书面板由单一弱化提示扩展为四张白卡：
   - `前往收听记录，找找听过的节目`：可点击，右侧 Chevron，跳转 `library/recent`。
   - `尚未订阅听书类频道，去首页发现喜欢的书吧`：弱化白卡。
   - `退出登录`：52dp 白卡行，右侧 Chevron，点击 Toast「演示环境：退出登录」。
   - `编辑个人资料`：52dp 白卡行，右侧 Chevron，点击 Toast「演示环境：编辑个人资料」。
2. `ProfilePanelNote` 增加 `showChevron` 与外部 `modifier`，clickable / 非 clickable 分开构建，避免 disabled 态文字变淡。
3. 新增 `ProfileActionRow`，复用页面底、卡片、分隔线语义色。
4. 新增测试标签：`profile-action-recent`、`profile-note-unsubscribed`、`profile-action-logout`、`profile-action-edit`。

## 验证

### 构建

`:app:assembleDebug :app:compileDebugAndroidTestKotlin`：`BUILD SUCCESSFUL in 34s`（`E:/t06560-build1.log`）。

### 仪器测试

`ProfileScreenTest`：4 tests、0 skipped、0 failed，`BUILD SUCCESSFUL in 55s`（`E:/t06560-test1.log`）。
`listenPanelShowsWhiteCardActions` 依次滚动到四张白卡并断言显示。

### Android 14 模拟器实测

- `emulator-5554`、Android 14、包 `com.morningbrief.app.debug`。
- 听书 Tab 下依次显示：前往收听记录（带箭头）、未订阅弱化卡、退出登录（右侧箭头）、编辑个人资料（右侧箭头）。
- 点击“前往收听记录”进入 `最近收听`。
- 点击“退出登录”出现 Toast `演示环境：退出登录`，页面不跳转、不改变登录态。
- 证据：
  - `docs/design/android-ui-v2/evidence/t06560-listen-white-cards.png`
  - `docs/design/android-ui-v2/evidence/t06560-logout-toast.png`
  - `docs/design/android-ui-v2/evidence/t06560-listen-hierarchy.xml`

## 边界

- 退出登录/编辑资料只给演示 Toast，不接真实账号逻辑；本单明确“不改变业务逻辑”。
- 未新增登录、资料编辑或网络接口。
- 其余资讯/课程/统计面板保持 T06558 状态。

## 本次回写

- 独立 commit：见本次提交记录（MTask git link 回写）。
- 未新建派生子任务。
