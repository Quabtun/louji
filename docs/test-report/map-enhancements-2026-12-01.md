# 地图增强 · 聚合 / 迷你点 / 搜索 / 图层 / 距离 · 调试报告（2026-12-01）

## 范围

- 地图点位缩小为 6dp / 选中 8.5dp 的迷你点，黑名单记录加红环。
- 30m 内点位聚合成叠层数字徽章；点聚合徽章展开列表，点行看完整预览，可返回聚合列表。
- `LocationHelper` 改为高德优先（`setNeedAddress(true)`、8s、poiName/aoiName/地址命名），失败回退系统 `LocationManager + Geocoder`。
- 高德 Inputtips 关键词联想（300ms 防抖 + 取消）、POI 点按卡片、路况开关、标准/卫星/夜间图层、比例尺/指南针、自定义缩放按钮、距离当前位置。
- 核查 `MapScreen`、`RecordDetailScreen`、`RecordListScreen` 无「再记一单 / 再来一单」。

## 验证环境

- AVD `LouJiAudit`（API 35，x86_64 + ARM 翻译），`emulator-5558`
- 安装 `app-arm64-v8a-debug.apk`（`versionName=2.3.0-debug`，`primaryCpuAbi=arm64-v8a`）
- 真实高德 Key 只放在 `local.properties`（已 gitignore），未写入源码/日志
- 模拟器 GPS `121.4737, 31.2304`；为覆盖聚合与距离，向 debug 包数据库注入了 5 条测试记录（4 条同址 + 1 条约 200m 外），仅存在于模拟器
- 浅色 / 深色、1.0× / 2.0× 字体各验证；结束后已恢复 `cmd uimode night no`、`font_scale 1.0`
- 未运行 `connectedAndroidTest`

## 用例与结果

| # | 用例 | 结果 | 证据 |
|---|---|---|---|
| 1 | 三个页面无「再记一单 / 再来一单」 | 通过 | 受版本控制源码 grep 无命中；`MapScreen` 空态已改为「在此新建记录」 |
| 2 | 普通点位为 6dp 迷你点，选中 8.5dp，黑名单红环 | 通过 | `map-v25-04-mini-pin.png`、`map-v25-12-search-local.png`、`map-v25-32-search-select.png` |
| 3 | 30m 内 4 条记录聚合成叠层数字徽章 `4` | 通过 | `map-v25-06-cluster.png`、`map-v25-45-final-light.png` |
| 4 | 点聚合徽章 → 展开列表（条数、楼层/房号、距离、白/黑名单、状态） | 通过 | `map-v25-07-cluster-card.png`、`map-v25-11-near-distances.png`、`map-v25-45-final-light.png` |
| 5 | 点列表某行 → 完整预览（含「返回聚合列表」） | 通过 | `map-v25-08-cluster-detail.png` |
| 6 | 预览返回聚合列表 | 通过 | `map-v25-09-back-cluster.png` |
| 7 | 点单点 → 完整预览，且不出现返回聚合列表 | 通过 | `map-v25-26-single-pin-click.png`、`map-v25-32-search-select.png` |
| 8 | 距离当前位置：远距 `164.9 公里` → 近距 `不到 10 米`；单点 `200 米` | 通过 | `map-v25-11-near-distances.png`、`map-v25-26-single-pin-click.png`、`map-v25-30-final-distances.png` |
| 9 | 长按地图 → 带距离的建单卡片；地址解析失败可手填 | 通过 | `map-v25-27-longpress.png`、`map-v25-28-longpress-resolved.png` |
| 10 | POI 点按 → 带地点名与距离的建单卡片 | 通过 | `map-v25-13-search-inputtips.png`（点到「浦惠南东公寓」，724 米） |
| 11 | 路况开关（选中态 + 绿/黄/红路况线） | 通过 | `map-v25-15-traffic.png`、`map-v25-20-traffic-lines.png` |
| 12 | 标准 / 卫星 / 夜间图层循环，路况保持 | 通过 | `map-v25-20-traffic-lines.png`、`map-v25-21-satellite.png`、`map-v25-22-night.png` |
| 13 | 比例尺、指南针开启 | 通过 | `map-v25-20-traffic-lines.png`（200m 比例尺、左上罗盘） |
| 14 | 自定义放大 / 缩小按钮 | 通过 | `map-v25-04-mini-pin.png`（放大）、`map-v25-19-zoom-minus-correct.png`（5m→10m） |
| 15 | 本地记录搜索面板；选中后收起面板、隐藏键盘 | 通过 | `map-v25-12-search-local.png`、`map-v25-32-search-select.png` |
| 16 | 2.0× 字体：地图控件、聚合列表、预览卡不裁剪 | 通过（修复后） | `map-v25-34-2x-traffic-icon.png`、`map-v25-38-2x-distance-final.png`、`map-v25-40-2x-selected-final.png` |
| 17 | 深色模式：聚合卡/预览卡文字对比度 | 通过（修复后） | `map-v25-43-dark-cluster-contrast.png`、`map-v25-44-dark-selected-contrast.png`；标题像素 `#F1F5F9` on `#141923` |
| 18 | 目标单测 + `assembleDebug` | 通过 | 见下 |

## 修复项（验证中发现）

1. **深色模式卡片主文字发黑**：`Surface(color = surface.copy(alpha=…))` 让 `contentColorFor` 失配，默认内容色回落到黑色。给所有半透明 Surface（搜索框、计数、搜索面板、筛选条、聚合卡、预览卡、建单卡、空态卡）显式设置 `contentColor = onSurface`；像素核对标题为 `#F1F5F9`。
2. **2.0× 字体下路况按钮文字被裁**：`48dp` 方块放不下「路况」二字，改为矢量红绿灯图标 `ic_traffic.xml`，无障碍标签仍为「路况开关」。
3. **聚合列表距离被截断**：列表行改为两行布局（状态 + 地点；楼层/房号 + 距离 + 名单徽章），距离不再被名单徽章挤掉；页面级距离仍写明「距你」。
4. **聚合中心变化后 marker 不移动**：新增/删除记录导致聚类质心变化时，同步 `Marker.setPosition`。
5. **聚类 id 不稳定**：由「最新记录 id」改为「最小记录 id」，新增更新记录不会重命名既有聚合；测试同步更新。
6. **选中搜索结果后键盘/面板残留**：地图点按、marker 点按、搜索结果点按时清焦点并隐藏键盘/面板。
7. **2.0× 下预览卡头部距离换行**：距离与「该位置共 N 条」移到徽章下方独立两行，避免挤在右侧小列里逐字换行。
8. **高德定位客户端未释放**：`LocationHelper` 的 AMapLocationClient 改为在 `finally` 中切回主线程 `stopLocation + onDestroy`，超时/取消/成功都不再遗留客户端；最终冒烟见 `map-v25-46-smoke-final.png`。

## 验证命令（真实输出）

```
.\gradlew.bat :app:testDebugUnitTest --tests "com.quabtun.louji.ui.map.*"
BUILD SUCCESSFUL
MapPinClusteringTest  tests=8  failures=0 errors=0
MapPinFilterTest      tests=6  failures=0 errors=0

.\gradlew.bat :app:assembleDebug
BUILD SUCCESSFUL
```

环境备注：因仓库路径含中文，实际通过 ASCII junction 执行 `-p D:/louji-build`，命令语义与上述一致。未运行 connectedAndroidTest。

## 如实说明的缺口

- **Inputtips 联想未能真机验证成功**：debug 包请求返回 `用户MD5安全码未通过`。地图瓦片/路况可用，但搜索、逆地理、地址定位被高德服务拒绝；代码已实现 300ms 防抖、取消、错误静默回退，但需要通过控制台为 `com.quabtun.louji.debug` + SHA1 `68:E8:19:82:AA:8D:01:FD:70:03:76:33:E2:27:5D:25:D8:D8:BD:EA` 绑定 Key，或改用已绑定的签名包复测。
- **高德地址命名（poiName/aoiName）未在真机看到结果**：同一 Key 校验问题导致高德定位/逆地理失败，本次距离来自系统定位回退；`currentPlaceName` 为空，所以「当前位置：…」芯片未出现。回退链路本身正常（能拿到坐标、算距离）。
- 长按逆地理地址解析在当前模拟器失败（高德 MD5 + 模拟器无可用系统 Geocoder），卡片按设计进入「未能解析地名，可直接手动填写」。
- 仅在单个 API 35 x86_64 + ARM 翻译模拟器验证；真实 ARM 设备上的手势、定位精度与性能未覆盖。
- 聚合采用「与组锚点距离 ≤30m」的贪心分组，不做传递闭包；相邻链式点位可能拆成两组，这是刻意的稳定分组策略。
