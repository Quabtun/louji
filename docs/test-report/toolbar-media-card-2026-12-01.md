# 表单工具条瘦身 + 台账图片缩略图 · 调试报告（2026-12-01）

## 范围

- 建单页「10 秒填单」由厚卡片改为单行双胶囊工具条。
- 删除建单页「熟客：已送 X 次 · 会下楼 Y 次」横幅与编辑页对该状态的无意义订阅。
- 台账卡片改为左右分栏：左侧信息，右侧用户添加的图片/视频封面缩略图，支持数量角标与点击放大。

## 实现

### 建单页（`RecordEditScreen.kt`）

- 删除外层边框卡片、「10 秒填单」标题、「剪贴板 / OCR + 挂图」副标题。
- `ToolTile` 重写为横向胶囊：`heightIn(min = 40.dp)`、10dp 圆角、`surface` + `outlineVariant` 1dp 边框、16dp 图标、`labelLarge` Medium 单行省略。
- 保留 `paste_order` / `ocr_order` 标签与原有粘贴/识图动作。
- 工具条与下一张卡片间距收敛为 12dp。
- 删除 `customerMatch` 收集与「熟客」`InfoBanner`；ViewModel 的 `customerMatch` 因 `WhileSubscribed` 无订阅者，不再触发表查询。
- 坐标提示 `InfoBanner` 保留（与熟客无关）。

### 台账卡片（`RecordListScreen.kt`）

- 新增 `RecordCardMediaPreview(thumbPath, fullPath, totalCount, isVideo)` 与 `cardMediaPreview()`：
  - 订单截图 → 任意图片 → 带有效封面的视频；
  - 物理文件/缩略图都存在性检查；
  - 图片缩略优先 `thumbPath`，否则原图；全屏路径优先原图。
- `RecordCard` 改为 `Row` 左右分栏：
  - 左列：选择框 + 状态/名单徽章、位置、尾号、楼层房号、状态胶囊、单行摘要；
  - 右列：84×104dp、12dp 圆角缩略图，保留 `order_thumb_${id}` 标签；
  - 底部全宽：附件数、友好时间、右箭头。
- 缩略图：
  - Coil `AsyncImage` + Crop + crossfade；`placeholder/error` 用 `surfaceVariant` `ColorPainter`，加载失败不会出现破图；
  - 视频中央半透明黑圆 + 白色 PlayArrow；
  - 多附件右下角 `1/N` 黑色半透明胶囊 + 白色等宽数字；
  - 图片点击放大原图，视频封面点击直接进入记录详情。
- 除图片角标允许的半透明黑色外，所有表面/边框/文字均使用 `MaterialTheme.colorScheme` / `LouJiStatusColors`。

## 验证

```
:app:assembleDebug
BUILD SUCCESSFUL

:app:compileDebugAndroidTestKotlin
BUILD SUCCESSFUL
```

- 未运行 `connectedAndroidTest`。
- `impeccable detect` 无输出（0 命中）。
- 保留测试锚点：`paste_order`、`ocr_order`、`order_thumb_${record.id}`。

## 实机证据

- [1.0× 单行工具条](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-05-edit-toolbar-1x.png)
- [2.0× 单行工具条不裁切](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-06-edit-toolbar-2x.png)
- [白名单：视频封面 + 播放徽章](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-01-white-video.png)
- [黑名单：图片右侧分栏 + 1/2 数量角标](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-10-multi-badge-clear.png)
- [点击图片缩略图全屏原图](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-03-image-zoom.png)
- [视频封面点击进入详情](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-04-video-opens-detail.png)
- [2.0× 台账图片分栏](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-07-list-2x.png)
- [2.0× 多选态图片分栏](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-08-selection-2x.png)
- [深色主题图片缩略图](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/card-v4-09-dark-card.png)

## 说明

- 缩略图使用固定 84×104dp，长文本在大字号下由左侧列自然增高，右侧不参与拉伸。
- 多附件角标显示总附件数（含视频/其他附件），符合本轮“该条目附带多张图片”的提示目标；若未来需要“仅图片数”，可单独拆分计数。
- 验证数据中的图片/视频附件为模拟器测试数据，仅用于界面核对，不进入仓库。
