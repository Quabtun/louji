# 主页精简 / 左滑露删除 / 导航与设置清理 · 调试报告（2026-12-02）

## 范围

本轮完成 7 项改造：

1. 卡片左滑 1/4 宽度露出「删除」按钮，松手不删除，只有主动点击「删除」才移入回收站。
2. 移除「洞察」页面功能：底部 Tab 与 `ROUTE_INSIGHTS` 路由注册均删除。
3. 底部「台账」改为「主页」，冷启动默认进入主页。
4. 移除主页顶栏「多选」与「回收站」图标，以及多选顶栏/底栏 UI。
5. 主页搜索栏默认隐藏，顶栏右侧只保留一个搜索展开/收起图标。
6. 移除设置页「功能定制（简化与高级功能）」整块卡片。
7. 移除设置页「高级工具与数据维护（默认折叠）」整块卡片及 CSV、重复合并、清库弹窗。

未修改数据库 Schema、Room Migration、地图、编辑表单、AI 后端与更新模块。

## 实际修改文件

- `app/src/main/java/com/quabtun/louji/ui/list/RecordListScreen.kt`
- `app/src/main/java/com/quabtun/louji/MainActivity.kt`
- `app/src/main/res/values/strings.xml`
- `app/src/main/java/com/quabtun/louji/ui/settings/SettingsScreen.kt`
- `app/src/androidTest/java/com/quabtun/louji/AccessibilitySemanticsTest.kt`
- `app/src/androidTest/java/com/quabtun/louji/RecordFlowTest.kt`

## 实现

### 主页头部与搜索（`RecordListScreen.kt`）

- 新增 `searchVisible`（`rememberSaveable`，默认 `false`）与 `startSearchAndFocus()` 逻辑。
- 搜索栏从名单头部拆出，独立 `AnimatedVisibility`：
  - 默认不渲染。
  - 点击 `toggle_search` 后展开并延迟 80ms 请求焦点。
  - 收起时 `clearFocus()`、清空 query（避免隐藏过滤条件），再关闭。
  - 进入回收站自动隐藏并清空 query。
- 顶栏正常态只保留品牌组合 + `toggle_search` 图标（Search / Close）。
- 删除 `selectionMode` 顶栏分支、`selection_mode` 多选按钮、`open_trash` 图标与角标。
- `headerCollapsed = !showTrash && (headerManuallyCollapsed || scrolledDown)`。
- 「会下楼」筛选 chip 改为始终展示，不再受功能开关门控。
- 空状态「清除搜索和筛选」同步收起搜索与已滑开卡片。
- `focusSearchTick` / `openTrashTick` 增加消费回调，处理后归零；修复返回主页时残留信号导致搜索或回收站被重新打开的问题。

### 左滑 1/4 露删除（`RecordListScreen.kt`）

- `swipeEnabled = !showTrash`，非回收站卡片默认支持左滑。
- 列表级 `openSwipeRecordId` 保证同时只展开一张：
  - 列表滚动、切换名单、打开回收站、搜索词变化时自动收起。
- `SwipeableRecordCard` 重写：
  - `BoxWithConstraints` 计算 `(maxWidth * 0.25f).coerceIn(78.dp, 112.dp)`。
  - `dragOffsetPx` 严格钳制在 `-revealWidthPx..0f`。
  - `animateFloatAsState`：拖拽中 `snap()` 跟手，松手用 spring 吸附。
  - 松手阈值 `42%`：达到则吸附展开，否则回弹关闭；**任何松手都不会自动删除**。
  - 底层红色删除面板仅在 `animatedOffsetPx < -4f` 时渲染，使用 `colorScheme.error` / `onError`，18dp 删除图标 + `labelLarge` 半粗文字，`testTag("swipe_delete_${id}")`。
  - 点击删除：先收起，再 `viewModel.trashOne(id)`，沿用「已移入回收站 · 撤销」Snackbar。
  - 展开态点击卡片主体或缩略图只收起，不进入详情。
  - 点击其他地方由列表级状态收起，展开卡片数量始终为 0 或 1。

### 导航（`MainActivity.kt`）

- 删除 `StatsScreen` / `StatsViewModel` 导入、`ROUTE_INSIGHTS` 常量、路由注册、`showBottomBar` 成员与洞察 Tab。
- 底部导航固定 3 项：`主页 / 地图 / 我的`。
- `NavHost` 仍以 `ROUTE_LEDGER` 为 `startDestination`，冷启动默认主页。
- 移除 `RecordListScreen` 的 `batchAndArchiveEnabled` 传参。
- 消费 `openTrashTick` / `searchFocusTick` 后归零，避免导航重建时重复触发。

### 设置页（`SettingsScreen.kt`）

- 删除「功能定制（简化与高级功能）」整块卡片及 4 个开关。
- 删除「高级工具与数据维护（默认折叠）」整块卡片。
- 删除仅服务该区块的状态/Launcher/弹窗：
  - `duplicates`、`showAdvancedTools`、`showClearDialog`、`showCsvDialog`、`csvDesensitised`；
  - `diagnosticsLauncher`、`csvLauncher`；
  - CSV 弹窗、重复合并弹窗、清库确认弹窗；
  - `ConfirmDialog` 与未使用的 `Refresh` 导入。
- 保留：外观主题、数据备份与恢复（含回收站）、AI 大模型与快速入库、效率工具、版本更新与关于。
- 底部文案改为「为骑手做的私人用户记录表。」。

### 字符串与测试

- `shortcut_search_long` 改为「打开主页并聚焦搜索」。
- `AccessibilitySemanticsTest`：
  - 改为断言 `toggle_search`，点击后等待 `search_field` 出现，再断言搜索框语义。
  - 设置页断言 `settings_open_trash`、`导出备份`、`settings_ai_config`。
- `RecordFlowTest`：
  - 删除依赖 `selection_mode` / `batch_archive` 的多选用例。
  - 删除依赖 `advanced_tools_toggle` / `settings_merge` 的合并重复用例。
- 未运行 `connectedAndroidTest`，仅编译仪器测试源码。

## 定向验收（真实输出）

```text
> .\gradlew.bat :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin :app:assembleDebug

BUILD SUCCESSFUL in 1s
49 actionable tasks: 1 executed, 48 up-to-date
GRADLE_EXIT_CODE=0
```

`impeccable detect` 无输出，退出码 0。

## 模拟器实机验证（API 35，`emulator-5558`，debug arm64）

| # | 用例 | 结果 | 证据 |
| --- | --- | --- | --- |
| 1 | 冷启动默认主页；底部仅主页/地图/我的 3 项 | 通过 | `home-clean-18-default-home.png` |
| 2 | 搜索栏默认隐藏，顶栏仅 1 个搜索图标；无多选/回收站图标 | 通过 | `home-clean-02.png` |
| 3 | 点击搜索图标展开并自动聚焦，图标变 X | 通过 | `home-clean-03-search-open.png` |
| 4 | 点击 X 收起搜索 | 通过 | `home-clean-04-search-closed.png` |
| 5 | 快捷方式「秒查」打开搜索并聚焦，不再误入回收站 | 通过 | `home-clean-14-shortcut-search-fixed.png` |
| 6 | 搜索/回收站信号不残留，切换设置再回主页保持干净 | 通过 | `home-clean-15-no-residual-signal.png` |
| 7 | 左滑露出约 1/4 宽红色「删除」按钮 | 通过 | `home-clean-05-swipe-open.png` |
| 8 | 展开态点击卡片主体只收起，不跳详情 | 通过 | `home-clean-06-tap-close.png` |
| 9 | 松手未自动删除；点击「删除」才移入回收站，数量 3→2 并弹撤销 Snackbar | 通过 | `home-clean-08-deleted-snackbar.png` |
| 10 | 设置 → 回收站可查看并恢复刚删除记录 | 通过 | `home-clean-09-settings-trash.png`、`home-clean-10-restored.png` |
| 11 | FilterSheet 仍保留「回收站」视图入口 | 通过 | `home-clean-19-filter-sheet.png` |
| 12 | 设置页无「功能定制」与「高级工具」区块，保留主题/备份/回收站/AI/效率/关于 | 通过 | `home-clean-11-settings-top.png`、`home-clean-12-settings-bottom.png` |
| 13 | 深色 + 1.3× 字号下左滑删除按钮文字/图标对比清晰 | 通过 | `home-clean-17-dark-swipe.png` |

## 说明与缺口

- 未运行全量 `connectedAndroidTest`，按要求仅做仪器测试源码编译；左滑手势、搜索、删除、回收站为 API 35 模拟器手工验证。
- 未编写新的自动化滑动用例；现有仪器测试已移除失效的多选/高级工具断言。
- `StatsScreen.kt` / `StatsViewModel.kt` 文件仍保留在代码库，但已不再注册路由、无底部入口；未删除以避免超出本轮「移除功能」范围。
- `SettingsViewModel` 中合并重复、CSV、诊断日志、清库等后端方法仍保留，但设置页已无入口；未改动其数据逻辑。
- 左滑删除按钮使用 `MaterialTheme.colorScheme.error` / `onError`，浅色与深色均由主题令牌解析，无硬编码颜色。
