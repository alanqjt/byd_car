# 910 双视图导航（`:dual-view-nav`）

BYD DiLink 5.0 车机 910 高德地图 LSPosed 模块，实现类似高德折叠屏（iPhone Duo）「左看车道，右览前路」的中控同屏双视图导航。

- **包名**：`com.qjt.dualviewnav`
- **作用域**：`com.byd.launchermap`
- **作者**：`by-可达鸭`

## 实现方案（方案 A：同屏双 `MapSurfaceView`，对标高德 iPhone Duo 2026-12-07 官方分屏导航）

- **地图内嵌调试设置（`com.byd.lane.DebugSettingsPage`）**：
  - 安装并激活模块后，自动在 910 地图「设置 → Debug」调试面板顶部注入原生皮肤风格的「中控双视图导航（by-可达鸭）」卡片，支持实时开关总控、导航自动分屏、首页手动、悬浮开关、圆角双卡、右屏工具栏、右屏模式（2D前路/全览/北上）、分屏比例（50:50 / 56:44 / 62:38）、右屏缩放与帧率上限，修改即生效且自动持久化。
- **视觉与布局（对标官方双视野实拍）**：
  - 默认 **50:50 对称双分屏**，通过 `DualCardMaskView`（位于双 `MapSurfaceView` 与 `amap_fragment_container` 之间）实现**左右独立圆角卡片（16dp 内/外圆角）+ 4dp 黑色中缝**，原生 TBT 卡片、底部 ETA 栏与最右侧路况光柱图（`tbv_traffic_bar`）完整浮于地图卡片之上。
  - 双视图激活时自动隐藏原版右下角多余小鹰眼（`siv_eagle_eye_map`），收起单屏时自动恢复。
  - 默认采用**官方极简无遮挡右屏**（不常驻 `+`/`−` 按钮栏与中缝抓手）：双击右屏直接切换「2D前路 ↔ 全览」，拖图查看路况时自动浮出磨砂「回位」胶囊，按住中央黑缝仍可隐藏拖动调节比例（42%~68%），长按顶部「单屏」胶囊循环切换右屏模式；也可在设置页开启完整右屏工具栏。
- **左屏（`MAIN` 引擎，`surfaceViewId = 1`）**：
  - 复用原版 `glMapSurface`，在 `MainActivity` 内部调整宽度而不触发系统分屏（`isInMultiWindowMode() == false`），完整保留 3D 车道级导航、路口放大图和原版卡片 UI。
  - 同步按左屏实际宽度修正 `LaneRenderService.setLaneLogicViewRect(...)` 与左屏自车投影中心 `projectionX`（`0.55f`），避开左上 TBT 卡片并居中显示车道引导。
- **右屏（空闲扩展引擎 `EX_2`，`surfaceViewId = 3 / deviceId = 2 / engineId = 5`）**：
  - 独立创建第二个 `MapSurfaceView`，与仪表盘 `EX_1`（`surfaceViewId = 2`）完全隔离，不触碰 `MeterMapView` 静态字段，并保护 `RenderHub.sMeterEngine`。
  - 默认 2D 俯视车头朝上（`zoom = 13.8`，约 3~5km 前方走廊），开启测速电子眼/交通设施与红绿灯图层；修复 910 `PrepareLayerStyleMapImpl.getRouteStyleJsonPrimary` 遗漏 `surfaceViewId == 3` 的路由样式分支，绘制彩色 TMC 路线与转向箭头。
  - 昼夜配色完全跟随车机系统（`NightModeGlobal.isNightMode()`），左右两屏与圆角卡片外框同步日间/夜间切换。
  - 关闭右屏 3D 建筑并限帧（默认 `12 fps`），后台自动 `renderPause()`；若车辆带原厂 PHUD 且 `PhudMapActivity` 占用 `EX_2`，自动退避恢复单屏。

## 构建与产物

```bash
./gradlew :dual-view-nav:testDebugUnitTest :dual-view-nav:assembleRelease
```

Release APK 自动输出至 `build/apks/dual-view-nav-v1.0.apk`。
