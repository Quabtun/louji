# v2.7.6 发布验证报告（2026-12-14）

主题：地图校验按名称搜索解耦、折行/嵌套括号房号提取、双地址清洗、图片小地图交叉校验。

## 版本信息

| 项 | 值 |
|---|---|
| versionName | 2.7.5 → **2.7.6** |
| versionCode | 45 → **46** |
| 提交 | `e452b06` feat: v2.7.6 地图校验搜索解耦/折行括号房号/双地址清洗/图片小地图交叉校验 |
| Tag | `v2.7.6` |
| Release | https://github.com/Quabtun/louji/releases/tag/v2.7.6 （Latest） |

## 发布资产（6 个）

| 资产 | 字节 | SHA-256 |
|---|---|---|
| louji-v2.7.6.apk | 106,379,858 | `3cb6219bbf415a270f73b1ef2045140765e3c58c52ca85c91f691ff9fa666679` |
| louji-v2.7.6-arm64-v8a.apk | 53,085,486 | `164156c377135190c2b925419bed7ea690e9e17ccc345003323036d95fee99de` |
| louji-v2.7.6-armeabi-v7a.apk | 40,971,338 | `b3cd145f704a0b11d9c295a6f9bb7e6000c20b3dcaff1c3494d3006bb1ed3d95` |

签名：SHA-256 `48d7799eeff1bba3c3da9f63102365431ca6272042343ac9d8197113276525bd`，
SHA-1 `6c5edc27028a8e6db0fae9dfe5511c490f6f361a`，与 v2.7.0–v2.7.5 完全一致。
另用 `aapt2 dump badging` 核对 `versionCode=46 / versionName=2.7.6`。

## 测试门禁

| 门禁 | 结果 |
|---|---|
| 定向验证命令 1（7 类） | **97 条，0 失败**，exit=0（ClipboardOrderParser 37 / OcrLayoutAnalyzer 11 / OrderScreenshotCleaner 13 / CoordinateConverter 8 / AddressRegionCheck 6 / AiJsonParser 18 / OcrLineComposer 4） |
| 定向验证命令 2（编译） | BUILD SUCCESSFUL，exit=0 |
| `:app:testDebugUnitTest`（全量） | **260 条 / 32 类，0 失败** |
| `:app:lintDebug` | BUILD SUCCESSFUL，**0 error**（23 warning，与基线一致） |
| `:app:connectedDebugAndroidTest`（API 35） | **85 条，0 失败**，BUILD SUCCESSFUL 2m31s |
| Mimosa deep scan | **0 findings**，seal `sha256:c7222bc7…3619` |

## 覆盖安装验证（2.7.5 → 2.7.6）

- 基线：2.7.5（versionCode 45），白名单 1 条（`Yangguanghuayuan3`）
- `adb install -r louji-v2.7.6-arm64-v8a.apk` → Success，versionCode **46** / 2.7.6
- 冷启动后白名单仍 **1** 条、黑名单 **0**，记录名称完整保留；Room 仍为 v8，无迁移

## 四项修复对照

1. **搜索与实时定位解耦**：`searchByText` 先取消 init/locate/reverse 三个在途协程，全程不请求 GPS；初始定位四级优先（坐标→地址→图片地标→缓存锚点），实时定位仅由定位按钮触发。
2. **折行/嵌套括号房号**：双侧折行合并、括号深度平衡扫描、嵌套描述括号转备注、裸房号只切数字保留量词并排除年份、重复前缀去重。6 组规格样例全过。
3. **双地址/商家清洗**：已完成订单锚点、评价卡与路线示意噪点剔除；品类括号/无后缀箭头品牌店/`…号商铺` 行判定为商家且不再串位进核心区。
4. **图片小地图交叉校验**：`送` 图标楼层参考提取 + `[小地图送达点标注]`；地标按距离排序且过隐私门禁；`resolveByLandmarks` + `按图校位`；地标定位支持系统 Geocoder 回退；楼层提示贯通 AI 与三条入库路径。

## 说明（如实）

- 全量 JVM 首轮再次遇到 Gradle test worker 崩溃（0 失败但 XML 不完整），`gradlew --stop` + 清结果 + `--max-workers=1` 重跑后 32 类 260 条全部写出 0 失败。
- 开发中发现并修正 2 个自引入缺陷（均在 1 轮内回归通过）：`BARE_TRAILING_ROOM` 切除时误删前缀量词（`12号一单元`→`12号一单`）；`merchantSeen` 抑制误伤商家行之后的顾客大字地址标注。
- 测试样例全部使用虚构地名（清风雅居 / 南山社区 / 松林东村 / 新安东街 / 某甜品 / 某饮品），零真实用户数据。
- 两次 commit/push 时 Mimosa hook 报告扫描结论不完整，已发布后补跑 deep 扫描（0 findings）。
