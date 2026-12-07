# GpsBias —— 外置 GNSS 车道横向纠偏模块

把进入地图的位置按车头方向横移指定米数，用来抵消「车标整体偏向一侧」（本车实测约 7.5m）。

- 包名：`com.qjt.gpsbias`
- 作用域：**只勾「地图 / com.byd.launchermap」**
- 当前版本：v1.10
- 需要给本应用授予 root（读写生效配置文件）

## 为什么作用域是地图，不是系统框架

原本设计是挂在 `system_server` 的 `LocationManagerService.handleLocationChangedLocked`
（GPSBridge 的绕行链路与原生链路的唯一汇聚点），一次修全车。

实测发现：这台车机的 LSPosed 2.1.1 只把 **libxposed 新 API** 模块注入 system_server
（GPSBridge、SmartWmHook、SigDroid 都是新 API），旧版 `assets/xposed_init` 模块在
system_server 里始终静默不加载 —— 日志里连一行都没有，而同样的旧版模块在地图这类
应用进程里加载正常（VidSpoof 就是）。

所以改为在地图进程内拦截位置投递：

```
地图 requestLocationUpdates(String, long, float, LocationListener, Looper)
        └─ 注册时拿到监听器实现类（k.e.d.k0.f / k.e.d.k0.f$a）
                └─ hook 其 onLocationChanged(Location)，替换成平移后的副本
```

副作用：只影响地图，其他应用（含仪表、ADAS）不受影响；好处是不需要重启车机。

## 偏移怎么算

车体坐标系跟车头转，所以必须先取航向 `b`（真北顺时针），再分解到经纬度：

```
右向量(东,北) = (cos b, -sin b)
前向量(东,北) = (sin b,  cos b)

dEast  = sin b · F + cos b · R
dNorth = cos b · F − sin b · R

Δlat = dNorth / 111320
Δlon = dEast  / (111320 · cos lat)
```

- `lat`：正数 = 向车身**右**侧平移，负数 = 向**左**
- `fwd`：正数 = 向车头方向，一般保持 0

例：航向 322.7°、`lat=-7.5`，实测位移 `Δ=7.42m / 方位 233.2°`，
等于「车头方向 −90°」，即正左侧 ✓。

## 航向从哪来

优先用位置自带的对地航向（GPSBridge 解析 GNRMC 后 `setBearing`）。但静止时这个值
可能是上一段的残留，所以：

- **速度 ≥ 1 m/s** 才学习并使用
- 学到之后，停车（等红灯）沿用上一次的值，车标不会因为停车而弹回去
- 从没学到过时，用相邻两帧位移推算；位移不足 2m 就返回 NaN，这一帧不纠偏

因此**刚开机就静止时不会纠偏**，车动起来一两秒后才开始生效。

## 配置

**唯一权威源：`/data/local/tmp/gpsbias.conf`**

这是地图进程（`u0_a49`）唯一有权限读到的位置。App 的私有目录（`/data/data/com.qjt.gpsbias/`）
权限是 700，别的应用进不去，所以不能作为跨进程配置。

界面通过 root 读写这同一个文件，因此**界面显示的值 = 实际生效的值**。
（v1.9 之前界面只读 SharedPreferences，曾出现「界面 0.0 / 实际 −7.5」的错位。）

| 位置 | 角色 |
|---|---|
| MMKV（`gpsbias`） | 应用端持久化存储，替代原 `SharedPreferences` 与私有 `bias.conf` 缓存，首次启动自动迁移旧值 |
| `/data/local/tmp/gpsbias.conf` | 跨进程权威生效源，界面经 root 原子同步写入，地图进程内 Hook（不加载 `libmmkv.so`）只读此文件 |

文件格式：

```
lat=-7.5
fwd=0
enabled=1
fused=0
fix_time=1
still=0
```

- `lat`：正 = 车身右侧，负 = 左侧，单位米
- `fused=1` 时对 `fused` provider 也纠偏（默认只处理 `gps`）
- `fix_time`：修补 GPSBridge 的 `time=0` 崩溃（仅 system_server 路径有效）
- `still=1`：静止也按上次航向纠偏。**只用于停车时验证方向**，日常保持 0
  （倒车入库后航向可能反向，静止纠偏会把车标推到另一侧）

命令行改值（1.5 秒生效，无需重启地图）：

```
adb shell "su -c 'sed -i s/^lat=.*/lat=-10.5/ /data/local/tmp/gpsbias.conf'"
```

## 构建

在 [byd_car](../README.md) 项目根目录运行：

```bash
bash ./gradlew :gps-bias:assembleDebug :gps-bias:assembleRelease
```

本地存在根目录 `signing/` 配置时，`assembleDebug` 与 `assembleRelease` 均自动使用同一把统一证书签名（输出 `gps-bias-debug.apk` / `gps-bias-release.apk`，调试版与正式版可直接互相覆盖安装）。原 v1.9 历史密钥备份保留在 `gps-bias/signing/module.keystore`（已加入 `.gitignore`）。

## 部署

1. 安装 APK
2. LSPosed → 模块 → 「GPS 车道纠偏」→ 启用
3. 作用域只勾「地图 / com.byd.launchermap」
4. 强制停止地图并重新打开（`am force-stop com.byd.launchermap`）
5. 不需要重启车机

## 验证

```
adb shell su -c 'grep -a GpsBias $(ls -t /data/adb/lspd/log/modules_*.log | head -1)'
```

正常应看到：

```
GpsBias: loaded in com.byd.launchermap
GpsBias: map hook listener-args ok
GpsBias: listener k.e.d.k0.f onLocationChanged x1
GpsBias: frame #1 prov=gps brg=322.68(has=true) spd=0.0(has=true) acc=4.72
GpsBias: apply lat=-7.5 fwd=0.0 brg=322.679993 prov=gps 23.007205,113.384823 -> 23.007165,113.384765 (#1)
```

- 只有 `frame` 没有 `apply` → 车没动过（航向未学习），或配置值为 0
- 没有 `loaded` → 作用域没勾上，或没强制停止地图

## 标定

一条车道 3.5m。车标偏右就往左加，每次调 0.5~1m，在同一段直路上复测：

```
adb shell "su -c 'sed -i s/^lat=.*/lat=-10.5/ /data/local/tmp/gpsbias.conf'"
```

（1.5 秒生效，不用重启地图）

## 已知限制

- 只作用于地图进程，仪表/ADAS 不受影响
- 若地图引擎把位置吸附到车道中心线的力度很强，横移可能被部分吃掉；
  那种情况需要改在地图引擎侧（`LocGnss` / `setGnssInfo`）再补一层
- 地图升级若换了监听器类名也能适配（按实例类型动态 hook），但 `LocationManager`
  方法签名大改会失效
