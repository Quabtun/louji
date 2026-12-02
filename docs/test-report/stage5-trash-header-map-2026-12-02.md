# 回收站 / 折叠头部 / 应用锁移除 / 地图名单筛选 · 调试报告（2026-12-02）

## 范围

- 回收站端到端修复：实时数量角标、入口/退出、单条恢复、单条彻底删除、清空回收站。
- 台账头部可折叠：展开态完整搜索 + 名单切换 + 筛选；折叠态 42dp 紧凑名单胶囊；支持手动与滚动自动折叠。
- 移除首页「截屏秒存 / 粘贴秒存」快捷条与设置页「首页秒存条」开关。
- 彻底移除应用锁：设置项、启动拦截、锁屏页、控制器、生命周期监听及残留配置字段。
- 筛选面板始终显示「视图 / 排序 / 日期范围」，不再依赖「多选 / 归档」开关。
- 地图新增「全部名单 / 白名单 / 黑名单」筛选胶囊，并与爬楼筛选、搜索叠加。

## 实现

### 回收站（`RecordDao.kt` / `RecordRepository.kt` / `RecordListViewModel.kt` / `SettingsViewModel.kt`）

- DAO 新增：
  - `observeTrashedCount(): Flow<Int>`：实时统计 `deletedAt > 0`。
  - `getTrashedOnce(): List<RecordWithAttachments>`：一次性取出回收站记录及附件。
- Repository 新增：
  - `observeTrashedCount()`。
  - `emptyTrash(): Int`：事务内按记录删除行（附件行由外键 CASCADE 清理），事务提交后再删除附件物理文件/缩略图，返回清理条数；空回收站返回 0。
- `RecordListViewModel` 增加 `trashedCount`、`restoreOne`、`purgeOne`、`emptyTrash(onDone)`。
- `SettingsViewModel` 增加 `trashedCount`，设置页回收站行实时显示条数与 7 天保留说明。

### 台账入口与回收站页面（`RecordListScreen.kt`）

- 顶栏常驻回收站图标（`open_trash`），不受「多选 / 归档」开关影响；数量大于 0 时显示 error 色圆形角标。
- 回收站模式顶栏：
  - 返回箭头（`exit_trash`）；
  - 标题 `回收站（N）`；
  - 红色「清空」（`empty_trash`），点击弹 `ConfirmDialog`，确认后调用 `emptyTrash` 并提示 `已清空 N 条记录` / `回收站已为空`。
- 回收站卡片底部操作行：
  - 「恢复」（`restore_record_${id}`）：立即恢复；
  - 「彻底删除」（`purge_record_${id}`）：二次确认后删除，标题 `彻底删除这条记录？`。
- 回收站模式隐藏新增 FAB，避免误建单；进入回收站自动退出多选。
- 设置页「回收站」行（`settings_open_trash`）点击后切回台账并打开回收站（`openTrashTick` 信号）。

### 折叠头部（`RecordListScreen.kt`）

- 展开态：搜索框、白/黑名单切换、折叠按钮（`collapse_trust_header`）、爬楼/筛选 ChipRow。
- 折叠态：42dp 紧凑 Surface，仅保留名单胶囊（点击切换白/黑）与「展开」按钮（`expand_trust_header`）。
- 使用 `AnimatedVisibility(expandVertically() + fadeIn() / shrinkVertically() + fadeOut())`。
- 手动折叠后滚动不强制展开；列表向下滚动超过阈值自动折叠，回到顶部自动展开；展开按钮滚回列表第 0 项。
- 全部颜色取自 `MaterialTheme.colorScheme` / 状态色，无硬编码主题外颜色。

### 首页秒存移除

- 台账页删除快捷保存状态、剪贴板/OCR 启动器、快捷条 UI、快捷 Snackbar/Overlay，以及 `quickSaveBarVisible` / `onQuickEdit` 参数。
- 搜索框剪贴板按钮保留（用于粘贴搜索）。
- 设置页删除「首页秒存条」开关；`OrderAutoSaver` 保留给系统分享 / AI 链路。
- 删除已失效的仪器化用例 `quickPasteSavesRecordAndUndoRemovesIt`。

### 应用锁彻底移除

- 删除 `AppLockController.kt`、`AppLockScreen.kt`、`AppLockControllerTest.kt`。
- `MainActivity` 移除锁状态、启动加载门与锁屏分支。
- `AppContainer` 移除控制器与相关协程作用域；`LouJiApp` 移除 `ProcessLifecycleOwner` 锁监听。
- 设置页移除「隐私安全 / 应用锁」整块 UI。
- 本轮进一步删除残留配置：`AppSettings.appLockEnabled`、`APP_LOCK_ENABLED` DataStore key、`SettingsStore.setAppLockEnabled`、`SettingsViewModel.setAppLockEnabled`。全仓库已无 `appLock/AppLock/APP_LOCK` 引用。

### 筛选面板（`RecordListScreen.kt`）

- `FilterSheet` 不再接收 `batchAndArchiveEnabled`。
- 「视图」（活跃 / 已归档 / 回收站）、「排序」、「日期范围」始终显示，不再因功能开关隐藏。
- 已实机确认在 `enableBatchAndArchive = false` 默认配置下三组筛选均可见。

### 地图名单筛选（`MapModels.kt` / `MapViewModel.kt` / `MapScreen.kt`）

- 新增 `MapTrustFilter { ALL, WHITELIST, BLACKLIST }`。
- `MapUiState.trustFilter`，`MapViewModel.setTrustFilter()`。
- `MapPinFiltering.matchesTrustFilter`，`apply()` 同时叠加爬楼筛选、搜索、名单筛选。
- 地图页新增名单胶囊（`map_trust_*`）：再次点击已选名单回到「全部名单」。
- JVM 测试新增 `trustFilterSeparatesWhiteAndBlackLedgers`。

## 验证

### 定向构建与单测（全部退出码 0）

```text
> .\gradlew.bat :app:compileDebugKotlin
BUILD SUCCESSFUL in 8s

> .\gradlew.bat :app:assembleDebug
BUILD SUCCESSFUL in 4s

> .\gradlew.bat :app:compileDebugAndroidTestKotlin
BUILD SUCCESSFUL in 4s

> .\gradlew.bat :app:testDebugUnitTest --tests "com.quabtun.louji.ui.map.*"
BUILD SUCCESSFUL in 3s
```

单测结果 XML：

| 测试类 | 用例数 | 跳过 | 失败 | 错误 |
| --- | ---: | ---: | ---: | ---: |
| `MapPinFilterTest` | 7 | 0 | 0 | 0 |
| `MapPinClusteringTest` | 8 | 0 | 0 | 0 |

说明：按本轮要求未运行 `connectedAndroidTest` 与全量仪器化套件；`compileDebugAndroidTestKotlin` 仅验证测试源码可编译。

### 模拟器实机核对（`emulator-5558`，API 35，debug arm64）

| # | 用例 | 结果 | 证据 |
| --- | --- | --- | --- |
| 1 | 首页顶栏常驻回收站图标，无快捷秒存条 | 通过 | `stage5-01-home-expanded.png` |
| 2 | 手动折叠头部，紧凑名单胶囊出现 | 通过 | `stage5-04-collapsed-manual.png` |
| 3 | 折叠后再次展开，恢复完整头部 | 通过 | `stage5-05-expanded-again.png` |
| 4 | 滚动列表自动折叠 | 通过 | `stage5-06-auto-collapsed-scroll.png` |
| 5 | 2.0× 字号滚动自动折叠不裁切 | 通过 | `stage5-13-auto-collapse-2x.png` |
| 6 | 回收站顶栏：返回、标题计数、清空 | 通过 | `stage5-07-trash-list.png` |
| 7 | 单条恢复后移出回收站并提示「已恢复」 | 通过 | `stage5-08-restore-one.png` |
| 8 | 单条彻底删除二次确认 | 通过 | `stage5-09-purge-confirm.png` |
| 9 | 清空回收站二次确认 | 通过 | `stage5-10-empty-trash-confirm.png` |
| 10 | 清空后空态与数量归零 | 通过 | `stage5-11-trash-empty.png` |
| 11 | 返回退出回收站，恢复普通台账 | 通过 | `stage5-12-exit-trash.png` |
| 12 | 设置页无应用锁、无首页秒存条开关，含回收站行 | 通过 | `stage5-22-settings-final.png` |
| 13 | 设置页回收站行跳转回收站 | 通过 | `stage5-15-settings-trash-jump.png` |
| 14 | 筛选面板始终显示视图/排序/日期范围（多选归档关闭） | 通过 | `stage5-21-filter-sheet.png` |
| 15 | 地图名单胶囊：全部/白/黑 | 通过 | `stage5-16-map-trust-chips.png` |
| 16 | 白名单仅显示白名单点位（2 条） | 通过 | `stage5-17-map-whitelist.png` |
| 17 | 黑名单仅显示黑名单点位（2 条） | 通过 | `stage5-18-map-blacklist.png` |

## 关键测试锚点

`open_trash`、`exit_trash`、`empty_trash`、`restore_record_${id}`、`purge_record_${id}`、`collapse_trust_header`、`expand_trust_header`、`settings_open_trash`、`map_trust_*`。

## 缺口与说明

- 未运行 `connectedAndroidTest` / 全量仪器化套件，也未重跑 API 24/26 数据层仪器化测试；本轮回收站恢复/彻底删除/清空由模拟器手工操作覆盖。
- 重建了 `RecordFlowTest`、`AccessibilitySemanticsTest` 的测试源码适配（移除快捷保存用例、搜索语义、设置页锚点），仅完成编译验证，未执行。
- 折叠头部自动折叠阈值在高字号 2.0× 下已验证；1.0× 下验证的是手动折叠与展开。
- 地图名单筛选以 JVM 过滤测试 + 模拟器 2/2/2 点位数据核对；未新增地图仪器化测试。
- 未修改 Room 版本/表结构、地图 Key 配置、相机/OCR、备份加密、更新下载与 AI 配置。
- 截图内测试记录/附件为模拟器调试数据，不进入仓库。
