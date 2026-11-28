# AC-14 设置持久化验收

- 验收环境：qsui AVD，Android 34，720×1280，包 `com.morningbrief.app.debug`。
- 前置：旧 UI「我的」页 `动态取色（Android 12+）` 开关初始为开。
- 步骤：关闭动态取色 → `am force-stop` → 重新启动 App → 进入「我的」并滚动到外观分组。
- 结果：开关仍为关闭，`uiautomator` 节点 `checkable=true checked=false`；重新打开后恢复为 `checked=true`，未出现回弹。
- 实现链：`SettingsDataStore` 使用 `preferencesDataStore(name="settings")`；`ProfileScreen` 读取 `SettingsRepository.settings` 集合并写入 `setDynamicColor`，无内存单例兜底，重启后由 DataStore 恢复。

## 证据

- `evidence/ac14-before-toggle.png`：关闭前，动态取色开关为开（蓝色）。
- `evidence/ac14-after-restart.png`：强制停止并重启后，开关仍为关闭。

## 结论

AC-14 通过；本项无需改代码，补齐验收证据与回归口径即可。
