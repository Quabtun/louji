# 地图阶段 · 模拟器调试报告（2026-12-01）

## 环境
- AVD：`LouJiAudit`（API 35，google_apis，x86_64），端口 `emulator-5558`
- 构建：`app-universal-debug.apk`（含 MLKit x86 库；高德仅 arm64-v8a/armeabi-v7a）
- 构建开关：默认 `AMAP_API_KEY` 未配置（`BuildConfig.HAS_AMAP_KEY=false`）；另用 `AMAP_API_KEY=TEST_KEY_DEBUG` 构建验证“有 Key 分支”

## 用例与结果

| # | 用例 | 结果 | 说明 |
|---|---|---|---|
| 1 | 首次启动 / Onboarding | 通过 | 「开始使用」进入台账 |
| 2 | 底栏顺序 | 通过 | 台账 / 地图 / 我的（洞察开关关闭） |
| 3 | 地图 Tab 无 Key 引导态 | 通过 | 展示 Key 配置与 SHA1 绑定步骤、已定位记录列表 |
| 4 | 无 Key 时外部导航 | 通过 | 依次尝试 `amapuri://` → `baidumap://` → `geo:`；最终由系统 Google Maps 接收 `geo:`（logcat 可见 amapuri 先行） |
| 5 | 新建表单自动定位 | 通过 | 授予定位权限 + `emu geo fix 121.4737 31.2304` 后显示「已记录坐标」与坐标提示（31.23040, 121.47370） |
| 6 | 房号 → 楼层 | 通过 | 输入 `1804` 自动填 `1`，并显示「已按房号首字自动填入，可直接修改」 |
| 7 | 保存记录 / 详情 | 通过 | 详情显示 `TestGarden3`、`1F · 1804`、尾号 4821 |
| 8 | 地图页已定位记录 | 通过 | 「已定位记录（1）」展示位置、楼层房号、时间、查看详情/导航 |
| 9 | 隐私说明文案 | 通过 | 明确「地图页与使用当前位置定位由高德地图服务提供」 |
| 10 | 有 Key 但 native 不可加载 | 通过 | 修复后展示「当前设备架构暂不支持地图」降级卡，不创建 MapView、不再刷 UnsatisfiedLinkError |
| 11 | 地图 Tab 图标 | 修复后通过 | 原 `ic_pin` 实为星形，已替换为定位 pin 矢量 |

## 发现并修复的问题

1. **`ic_pin` 是星形图标**
   - 现象：底栏「地图」和降级卡显示星形。
   - 修复：`res/drawable/ic_pin.xml` 换成定位 pin 矢量（描边风格与项目一致）。

2. **ABI 判断在带 ARM 翻译的 x86 模拟器上误判**
   - 现象：`Build.SUPPORTED_ABIS` 含 `arm64-v8a`，但应用 `primaryCpuAbi=x86_64`，高德 `.so` 未被安装；MapView 黑屏，AMap 反复抛 `UnsatisfiedLinkError: GLMapEngine.nativeMainThreadTrigger`，手势/标点全部失效。
   - 修复：
     - `app/build.gradle.kts` 根据版本目录生成 `BuildConfig.AMAP_NATIVE_LIB`（`AMapSDK_MAP_v10_1_700`）。
     - `MapScreen` 改用 `System.loadLibrary(BuildConfig.AMAP_NATIVE_LIB)` 实际探测；仅 Key 已配置时才探测；失败走「当前设备架构暂不支持地图」降级卡。
   - 结果：x86 + 测试 Key 下稳定进入降级态；无 Key 时仍走 `map_no_key` 引导态。

## 未覆盖 / 限制（如实说明）

- **真实地图渲染未验证**：需要 ARM 真机 + 高德开放平台有效 Key（绑定包名 `com.quabtun.louji` 与签名 SHA1）。当前 x86 模拟器无法加载高德 native，使用测试 Key 时底图为黑（修复后不再进入 MapCanvas）。
- 因此 **Marker 绘制/点击、地图长按选点、底部选中/选点卡、筛选搜索、蓝点、夜/卫星切换** 等 MapCanvas 交互尚未在真实渲染下验证；相关逻辑仅有编译与 JVM 单测覆盖。
- 未运行 `connectedAndroidTest`（按任务约束）。

## 证据
- 截图目录：`docs/test-report/screens/`
  - `map-debug-01-launch.png` 启动/引导
  - `map-debug-02-ledger.png` 台账与底栏
  - `map-debug-03-map-no-key.png` 无 Key 引导态
  - `map-debug-04-ledger-icon.png` 修复后的地图 Tab 图标
  - `map-debug-05-form-autolocate.png` / `map-debug-06-form-location.png` 自动定位与坐标记录
  - `map-debug-07-form-floor-autofill.png` 房号 1804 → 楼层 1
  - `map-debug-08-saved-detail.png` 保存后的详情
  - `map-debug-09-map-record-list.png` 地图页已定位记录
  - `map-debug-11-settings.png` / `map-debug-12-privacy.png` 隐私说明
  - `map-debug-13-abi-unsupported.png` 修复前黑屏证据（测试 Key）
  - `map-debug-16-abi-fallback.png` 修复后的架构降级卡（测试 Key）
  - `map-debug-17-final-no-key.png` 最终无 Key 构建
- 关键 logcat：`AndroidRuntime` 无崩溃；x86 上 `UnsatisfiedLinkError` 证据见调试期间日志。

## 首轮收尾（后续已被下方「真实 Key 联调」覆盖）
- 首轮最终安装包为**无 Key** 构建，模拟器保留测试记录 `TestGarden3`（1F · 1804）。
- 后续接入真实 Key 后改为带 Key 的 arm64 debug 包，详见下一节。

---

# 追加：真实 Key + ARM 翻译联调（2026-12-01 下午）

## 关键发现：x86 模拟器如何跑高德
- 直接在 x86_64 上安装 **universal APK** 时，`primaryCpuAbi=x86_64`，高德 arm `.so` 不会被安装，MapView 黑屏并刷 `UnsatisfiedLinkError`。
- 改为安装 **`app-arm64-v8a-debug.apk`** 后，`primaryCpuAbi=arm64-v8a`，借助该镜像的 `libndk_translation` 成功执行 ARM `.so`，**真实底图与 Marker 均可渲染**。
- 对应代码防线：`System.loadLibrary(BuildConfig.AMAP_NATIVE_LIB)` 探测失败时进入「当前设备架构暂不支持地图」降级卡，绝不黑屏崩溃。

## 本轮用例
| # | 用例 | 结果 |
|---|---|---|
| 1 | 真实高德底图渲染（debug 包 + 提供 Key） | ✅ 瓦片/POI/logo 正常 |
| 2 | 地图首次打开自动贴合已有标点 | ✅ 直接定位到人民广场的测试记录 |
| 3 | Marker 点击 → 选中预览卡 | ✅ 状态/位置/楼层房号/胶囊/更新时间/三按钮 |
| 4 | 总览全部点位 | ✅ 相机适配 bounds |
| 5 | 搜索无结果空态 + 清除筛选 | ✅ 「没有匹配的点位」→ 恢复 1 个点位 |
| 6 | 深色系统主题 → 高德夜间样式 | ✅ 底图与浮层同步变暗 |
| 7 | 标准 / 卫星图层切换 | ✅ 卫星影像正常，再切回标准 |
| 8 | 定位按钮 | ✅ 相机移动到注入的 GPS 坐标（AMap 定位鉴权失败时系统定位兜底） |
| 9 | 无定位权限提示条 | ✅「开启定位后可查看当前位置」+「开启」，不阻塞地图 |
| 10 | 长按选点 → 解析中 / 失败兜底 | ✅ 保留坐标，提示「未能解析地名，可直接手动填写」 |
| 11 | 选点「在此位置新建记录」 | ✅ 表单预填坐标（已记录坐标）、位置留空、未触发自动定位覆盖 |

## 本轮发现并修复
1. **筛选胶囊在真实底图上底色透明、可读性差** → 胶囊行包进不透明圆角浮层 Surface（深色模式同步）。
2. **地图首次打开停在 AMap 默认全国视野，标点可能在屏外** → 等待 `setOnMapLoadedListener`（3s 超时兜底）后 auto-fit 到 `filteredMarkers`。

## Key 控制台待办（当前 Key 的真实鉴权日志）
- 日志：`SHA1Package:68:E8:19:82:AA:8D:01:FD:70:03:76:33:E2:27:5D:25:D8:D8:BD:EA:com.quabtun.louji.debug`
- `INVALID_USER_SCODE`：该 Key 未绑定当前调试签名 SHA1 → 在控制台该 Key 的「调试版安全码SHA1」填入上面的值（若 Key 绑定的包名是 `com.quabtun.louji.debug`）。
- `SERVICE_NOT_EXIST`：该 Key 未开通「Android 定位 SDK」→ 勾选后重新生成/保存 Key；逆地理编码同样需要对应服务。
- 地图瓦片/Marker 在鉴权告警下仍可渲染，但定位与高德逆地理编码不可用；App 已按设计降级（系统定位兜底、手填地名）。
- x86 模拟器本身没有 Google Geocoder 后端，Android Geocoder 兜底也会失败，这属于模拟器限制。

## 追加截图
- `map-key-01-real-map.png` 首次进入真实底图
- `map-key-02-overview-pin.png` 总览到测试标点
- `map-key-03-marker-selected.png` Marker 选中卡
- `map-key-04-picked.png` 长按选点（解析中）
- `map-key-05-picked-resolved.png` 解析失败兜底
- `map-key-07-create-coords.png` 选点新建预填坐标
- `map-key-08-autofit-filterbar.png` 筛选浮层修复（自动贴合尚未生效）
- `map-key-09-autofit.png` 自动贴合修复后
- `map-key-10b-typed.png` 搜索无结果空态
- `map-key-12-night.png` 夜间模式
- `map-key-13-satellite.png` 卫星图层
- `map-key-15-located.png` 定位移动（该帧瓦片短暂空白）
- `map-key-19-permission-banner.png` 权限提示条
- `map-key-20-final-map.png` 最终正常地图态
