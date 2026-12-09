# 楼记 v2.7.2 发布验证报告

日期：2026-12-09
版本：2.7.2（versionCode 42）
设备：Android Emulator `LouJiAudit`，API 35，arm64-v8a 主 ABI（ARM 转译），1080×2400 / 420dpi

## 1. 结果摘要

| 门禁 | 结果 | 证据 |
| --- | --- | --- |
| JVM 单元测试 | **232 / 232 通过**（32 个测试类） | `app/build/test-results/testDebugUnitTest/` |
| 仪器化测试（API 35） | **82 / 82 通过** | `app/build/outputs/androidTest-results/connected/debug/` |
| Android Lint | **0 error，23 warning** | `app/build/reports/lint-results-debug.html` |
| Mimosa 深度安全扫描 | 0 findings，72 packages（静态扫描，不代表运行时绝对安全） | `scan-2026-12-09T06-13-20.264Z-f015eede9204` |
| 签名校验 | `apksigner verify` 通过；SHA-256 `48d7799e…25bd`，与历届版本同证书 | 三份 release APK |
| GitHub Release | v2.7.2 已发布并标记 Latest，6 个资产 | https://github.com/Quabtun/louji/releases/tag/v2.7.2 |
| 应用内更新 / 覆盖安装 | 2.7.1（code 41）→ 2.7.2（code 42）覆盖安装成功，白名单 2 条记录完整保留 | `screens/release-2.7.2-01-home.png` |

## 2. 本轮修复的测试回归

首次跑仪器化 82 项时 `RecordFlowTest` 5 项失败：
`performScrollTo() failed. Expected exactly '1' node ... (TestTag = 'door_0')`。

根因：`createRecord()` 里 `decision_tile_0`（要爬）直接 `performClick()` 而未先滚动到可见，
Compose 的 `performClick` 是把触摸注入到节点中心，节点在屏幕外时点击落空，`noStairs`
仍是「免爬」，随之门状态区块按新规则隐藏，`door_0` 节点不存在。

修复：`decision_tile_0.performScrollTo().performClick()`。重跑 8 项 → 82/82 全绿。

## 3. 真机渲染核验（详见 `v2.7.2-stage2-render-audit.md`）

| 项 | 实测 |
| --- | --- |
| 针尖像素对齐（展开态） | 锚点 924px / 最低纯蓝像素 924px，偏差 **0** |
| 针尖像素对齐（缩小态） | 锚点 1129px / 最低纯蓝像素 1129px，偏差 **0** |
| 底部卡片高度 | 展开 516px ≈ 196dp；缩小 106px ≈ 40dp |
| 设置页工作区域入口 | 「工作区域（市 / 区）」显示「未限制（按当前定位自动识别）· 设置后可防止重名地址漂移」 |

走查中修掉 4 个真实缺陷：折叠分支 `return@Column` 崩溃、弹窗准星 `fillMaxWidth` 贴顶、
准星下方刻度越过针尖（+28px 假象）、针尖短线 Round 线帽外溢 1px。

## 4. 已知缺口（P1/P2）

- **P1｜高德搜索/逆地理服务未授权**：`AMapException: 用户MD5安全码未通过`。
  已实测确认该 Key 的**地图**服务正常（瓦片渲染、MD5 错误为 0），但**搜索/逆地理**服务
  被拒；debug 与 release 同签名包表现一致，说明不是签名问题而是控制台「服务类型」未开通。
  影响：拖动实时改名、多候选芯片、逆地理精确门牌在真机上都只能显示「未识别到具体门牌」。
  需在高德控制台为该 Key 勾选搜索服务并绑定包名 `com.quabtun.louji` +
  SHA1 `6C:5E:DC:27:02:8A:8E:6D:B0:FA:E9:DF:E5:51:1C:49:0F:6F:36:1A`。
- **P2｜模拟器无 Google 地理编码后端**：`Geocoder.isPresent()` 为真但返回空，
  系统兜底路径无法给出候选。
- **P2｜未做真机（非模拟器）走查**；API 24/26 的 DAO/迁移子集本轮未复跑。
