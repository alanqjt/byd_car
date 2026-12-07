#!/bin/sh
# 验证 GpsBias 的配置值是否真的作用于地图收到的位置。
#
# 用法：  ./check.sh          # 看最近 10 条
#         ./check.sh 30       # 看最近 30 条
#
# 判读标准：
#   1) 配置段 lat= 的值 与 apply 行里的 lat= 一致 → 值已生效
#   2) 反算出的位移距离 ≈ |lat|，相对车头 ≈ -90°（负值左移 / 正值右移）→ 数学正确
#   3) apply 条数随行驶持续增长 → 连续生效（非偶发）

set -e
SERIAL="${SERIAL:-88fd396a}"
N="${1:-10}"

echo "===== 1. 车机上的权威配置 /data/local/tmp/gpsbias.conf ====="
adb -s "$SERIAL" shell "su -c 'ls -l /data/local/tmp/gpsbias.conf; cat /data/local/tmp/gpsbias.conf'"

echo
echo "===== 2. 模块是否注入地图进程 ====="
adb -s "$SERIAL" shell "pidof com.byd.launchermap" | sed 's/^/launchermap pid: /'

LOG=$(adb -s "$SERIAL" shell "su -c 'ls -t /data/adb/lspd/log/modules_*.log | head -1'" | tr -d '\r')
echo "log: $LOG"

echo
echo "===== 3. 最近 $N 条 apply 记录 ====="
adb -s "$SERIAL" shell "su -c 'grep \"GpsBias: apply\" $LOG | tail -n $N'" | sed 's/.*GpsBias: //'

echo
echo "===== 4. 反算最后一条的位移距离与方向 ====="
adb -s "$SERIAL" shell "su -c 'grep \"GpsBias: apply\" $LOG | tail -1'" \
  | python3 -c '
import sys, math, re
line = sys.stdin.read()
m = re.search(r"apply lat=(-?[\d.]+) fwd=(-?[\d.]+) brg=([\d.]+) prov=\S+ ([\d.-]+),([\d.-]+) -> ([\d.-]+),([\d.-]+)", line)
if not m:
    print("没有解析到 apply 记录：说明当前没有任何一帧被纠偏（车没动过 / 航向还没学到 / enabled=0）")
    raise SystemExit
lat, fwd, brg, a, b, c, d = (float(x) for x in m.groups())
M = 111320.0
dn = (c - a) * M
de = (d - b) * M * math.cos(math.radians(a))
dist = math.hypot(de, dn)
az = (math.degrees(math.atan2(de, dn)) + 360) % 360
r = math.radians(brg)
right = de * math.cos(r) - dn * math.sin(r)
fwd_m = de * math.sin(r) + dn * math.cos(r)
rel = ((az - brg + 540) % 360) - 180
print(f"配置值      : lat={lat:+.1f}m  fwd={fwd:+.1f}m   (航向 {brg:.2f}° 取自首帧)")
print(f"实际位移    : {dist:.2f} m  方位 {az:.1f}°  相对车头 {rel:+.1f}°")
print(f"分解到车体  : 右向 {right:+.2f} m / 前向 {fwd_m:+.2f} m")
ok = abs(dist - abs(lat)) < 0.3 and abs(rel + (90 if lat < 0 else -90)) < 3
print("结论        : " + ("✅ 值已生效且方向正确" if ok else "❌ 与配置不符，需排查"))
'
