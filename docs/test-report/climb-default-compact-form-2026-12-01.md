# 默认要爬楼 + 紧凑属性控件 · 调试报告（2026-12-01）

## 范围

- 新建记录、自动保存推理、编辑表单、主页筛选、地图筛选、列表/详情/统计/分享全部去掉「待确认」。
- 历史 `noStairs = UNKNOWN` 记录按「要爬（NO）」展示与筛选；底层 `TriState.UNKNOWN` 保留给门状态、上面开门、会下楼与旧备份。
- 建单页「爬楼决策」改为 2 选 1，门状态/上面开门收进紧凑子面板；性别/会下楼改为紧凑属性行。

## 实现要点

- `RecordDraft.noStairs` 默认值 `UNKNOWN → NO`；`hasMeaningfulContent()` 改为 `noStairs != NO`，空白表单不再误判未保存。
- `OrderInference`：免爬线索 / 客户下楼 / 直达电梯 → `YES`；其余（含无证据、预警楼栋）→ `NO`，不再返回 `UNKNOWN`。
- `OrderAutoSaver.UNKNOWN_LOCATION` 改为 `未知位置`。
- `RecordDao.FILTER_WHERE`：`STAIRS` 改为 `noStairs != 'YES'`，旧 UNKNOWN 自动进入「要爬楼」；移除 `PENDING` 分支。
- `Formatters.climbLabel()`：`NO/UNKNOWN → 要爬楼`；分享文案对 UNKNOWN 输出「不用爬楼：否」。
- `StatusStamp` / `HighlightedFloorRoomRow`：`NO/UNKNOWN` 统一橙色爬楼语义。
- `MapPinFilter` 仅剩 `ALL / NO_STAIRS / STAIRS`；`STAIRS` 使用 `!= YES`；地图单点颜色 `YES → 绿，其余 → 橙`。
- 主页 `ChipRow` 删除「待确认」及 pending 计数；统计页环形图把 UNKNOWN 合并进「要爬楼」。
- 编辑已有记录时 `initialize()` 将 UNKNOWN 规范化为 NO，`initialDraft` 同步，避免一打开就提示未保存。

## 紧凑控件

新增 `CompactSegmentedRow`（`Common.kt`）：

- 1.0×/1.3×：左侧 `widthIn(min = 68.dp)` 标签 + 右侧 `surfaceVariant` 胶囊，子项 `heightIn(min = 34.dp)`、圆角、1dp 语义描边、`maxLines = 1` + 省略。
- 2.0×：自动改为标签在上、胶囊占满宽度，避免「有问题 / 不能开」被省略成「有… / 不…」；已实机截图确认无裁切。
- 触觉反馈、`testTag("${prefix}_$index")` 兼容旧测试标签。

建单页：

- Card1：`要爬 / 免爬` 2 选 1，选中色随决策切橙/绿；门状态+上面开门在同一子容器内，用 `HorizontalDivider` 分隔；选「有问题」红、选「能开」绿、选「不能开」橙。
- 快捷原因仅按 YES/NO 切换；爬楼说明 `minLines = 1, maxLines = 3`，UNKNOWN 兜底走「要爬」文案。
- Card3：名单分类/性别/会下楼改为三行紧凑属性行，1dp 分隔线；备注 `minLines = 1, maxLines = 3`，整卡显著变矮。

## 定向验证输出

```
:app:testDebugUnitTest --tests RecordValidatorTest --tests FormattersTest --tests MapPinFilterTest
BUILD SUCCESSFUL
RecordValidatorTest  tests=5  failures=0 errors=0
FormattersTest       tests=6  failures=0 errors=0
MapPinFilterTest      tests=6  failures=0 errors=0

:app:assembleDebug
BUILD SUCCESSFUL

:app:compileDebugAndroidTestKotlin
BUILD SUCCESSFUL
```

环境备注：中文路径通过 ASCII junction 执行 `-p D:/louji-build`；未运行 `connectedAndroidTest`。

静态审计：

```
grep -rn "待确认|PENDING|uncertain|先去楼下看看" app/src/main app/src/test app/src/androidTest
→ 0 命中
```

`TriState.UNKNOWN` 仍保留；仅 `noStairs` 业务流与展示合并为 NO。

## 实机证据

- [1.0× 新建表单默认要爬](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-01-default-1x.png)
- [1.0× 客户与备注紧凑卡](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-02-card3-1x.png)
- [1.3× 表单](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-03-1_3x.png)
- [2.0× 爬楼决策自适应布局](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-05-card1-2x-adaptive.png)
- [2.0× 客户与备注自适应布局](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-06-card3-2x-adaptive.png)
- [深色主题紧凑控件](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-07-dark-1x.png)
- [主页筛选已无「待确认」](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-08-list-no-pending.png)
- [历史 UNKNOWN 记录详情显示要爬楼/否](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-10-detail-unknown-as-stairs.png)
- [「要爬楼」筛选包含历史 UNKNOWN](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/form-v3-11-stairs-filter-legacy.png)

## 缺口与说明

- 只在 API 35 x86_64（ARM 翻译）模拟器验证；未跑全量仪器化/真机。
- 统计页逻辑已把 UNKNOWN 合并进要爬楼，未单独截图（本轮不重测洞察页）。
- 旧库中的 UNKNOWN 不做破坏性迁移，只在展示/筛选时按 NO 处理；用户编辑保存后自然写回 NO。
- `RecordFilter.PENDING` 与 DAO 的 PENDING 分支已移除；属于内存枚举/查询分支，不涉及备份协议或数据库 schema。
