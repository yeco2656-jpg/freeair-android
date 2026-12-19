# FreeAir 手机版（Android）

自研 Android VPN 客户端：`VpnService` 壳（纯 Java，无 AndroidX/Kotlin）+ [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) + [mihomo](https://github.com/MetaCubeX/mihomo) v1.19.35 官方 Android 内核。

## 下载

- 最新版：[Releases](../../releases/latest) → `FreeAir-1.6.0-arm64.apk`
- 直链：`https://github.com/yeco2656-jpg/freeair-android/releases/latest/download/FreeAir-1.6.0-arm64.apk`

装法：传到手机 → 点 APK → 允许「安装未知应用」→ 打开 → 点「启动」→ 系统弹「连接请求」时点**确定**。

## 特性（v1.6.0）

- 整机 VPN 接管：`VpnService` 建 TUN → `hev-socks5-tunnel 2.21.0` 转 SOCKS5 → mihomo `10808` 端口 → 规则分流
- 内置 **71 个节点**：Free Air（hysteria ×7、hysteria2 ×4）+ v2rayfree.cc 每日订阅（trojan/ss/vmess 60 个）
- url-test 每 180 秒自动选最快节点
- **国内直连**（`GEOSITE,cn` + `GEOIP,CN`），其余走节点
- DNS 1.1.1.1 / 8.8.8.8 走隧道
- 界面：状态卡 + 启动/停止 + 重新测速 + 导入新节点 + **阶段日志**（① 准备配置 → ② 启动内核 → ③ 建隧道 → ④ 启动 hev → 已连接 / ✗ 原因）
- 常驻通知每个阶段更新；失败另留一条「连接失败 + 原因」通知
- 权限只要 INTERNET / FOREGROUND_SERVICE(+SPECIAL_USE) / POST_NOTIFICATIONS
- 体积 24.9 MB（内核 64 MB 以 `libmihomo.so` 压进 APK；dex 约 20 KB）
- minSdk 26（Android 8），targetSdk 34，仅 arm64-v8a

## 架构

```
MainActivity.java    界面：状态、节点/延迟、启动/停止、重新测速、导入新节点、阶段日志
AirVpnService.java   VpnService：TUN 198.18.0.1/30 + fc00::1/126，路由 0.0.0.0/0、::/0
                     → 起 mihomo（nativeLibraryDir/libmihomo.so -d files/mihomo）
                     → 等 10808/9097 → 写 hev.yaml → TProxyService.TProxyStartService(cfg, fd)
Core.java            资源释放、端口等待、httpGet、日志
assets/              config.yaml（mixed-port 10808、11 节点 + v2rayfree provider + 直连规则）
                     providers/v2rayfree.yaml（60 节点）、geosite.dat、country.mmdb
```

## 构建（不用 Gradle / Android Studio）

需要：Android SDK build-tools 34.0.0、platforms/android-34、JDK 17–21。

```
# 目录（aapt2 在 Windows 下不认中文路径，所以放纯英文路径）
D:\_apkbuild\src  ← 本仓库内容
D:\_apkbuild\dl   ← mihomo-android-arm64-v8 (解压 mihomo-android-arm64-v8-v1.19.35.gz，64,060,568 B)
D:\_apkbuild\hov  ← 解压 hev-socks5-tunnel.aar（含 classes.jar 与 jni/）
pwsh -NoProfile -File D:\_apkbuild\src\build-apk.ps1 -Root D:\_apkbuild
```

组件来源：
- mihomo: <https://github.com/MetaCubeX/mihomo/releases/tag/v1.19.35> → `mihomo-android-arm64-v8-v1.19.35.gz`
- hev-socks5-tunnel: <https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.21.0> → `hev-socks5-tunnel.aar`

构建里绕过的两个坑：
1. JDK 21 的 javac 编匿名内部类，build-tools 34 的 d8 会 NPE → 回调全部改 lambda，并把 `core-lambda-stubs.jar` 加进 `-bootclasspath`。
2. aapt2 在 Windows 会把子目录 asset 写成反斜杠路径（`assets\providers\...`）→ 打包脚本里自动改成 `/`。

## 已知限制

- 仅 arm64-v8a（2017 年后的手机基本都是）。
- 「导入新节点」是手工选一个 mihomo 的 `config.yaml`（会自动改 `mixed-port: 10808`），没有做在线自动更新。
- 公开免费节点会波动，失效时在电脑上 refresh 后重新导入，或换内置配置（卸载重装）。
- 状态栏「钥匙」图标：Android 只在 VPN 隧道真正建立后显示；没出现说明没建起来——看界面底部阶段日志。

## 签名

Android debug 证书（SHA-256 `6f27f525eb026205a7a7914b576c609ac200ed7c2c103a1caf2e33f66ec8a911`）。后续版本必须同签名才能覆盖安装，或者先卸载旧版。
## 更新记录

- **1.8.0**（2026-12-20）：与电脑端同步的三大升级 ——
  ① **修 url-test timeout 单位 bug**（	imeout: 3000 毫秒；1.7.1 是 	imeout: 5 毫秒，健康检查全超时，节点卡了也不会换）；
  ② **守卫（Guard.java）**：VPN 运行期间每 30 秒检查当前节点，延迟 > 800 ms 或超时就自动换最快（固定了国家只在同国里换），每 10 分钟触发一次全量健康检查测速；
  ③ **选国家 / 地区按钮**：输入国家（中文/代码/英文，如 日本 / JP / 英国 / GB）→ 列该国节点按延迟排序 → 点一条固定切换，第一项「★ 自动（全局最快）」恢复自动；国家识别表 assets/countries.json（85 个国家和地区，与电脑端共用）；
  ④ 修 1.7.1 漏拷贝：Core.ensureAssets 补上 proxypool / xfxssr / zhuhai 三个 provider 与 countries.json（否则升级安装只释放 4 个源）。
- **1.6.0**（2026-12-19）：配置性能优化（与电脑版同步）—— unified-delay / tcp-concurrent / sniffer / find-process-mode off；provider health-check 关（避免双份探测）；url-test interval 300、tolerance 80、lazy true。
- **1.5.0**（2026-12-19）：多源节点池 —— 新增 nodetoolbox / leidahub(节点雷达) / clashnodefree 三个 provider（加上 v2rayfree 共 4 源，TPC 预筛后 ~200 条）；升级安装时按 versionCode 强制重刷 assets。
- **1.4.0**（2026-12-19）：界面加「更新节点」按钮 —— 直接拉 https://v2rayfree.cc/sub/clash.yaml（每日更新），抽出 proxies 写到 providers/v2rayfree.yaml，停止再启动即生效。`n- **1.3.1**（2026-12-19）：+ TProxyIsRunning 看门狗（native 隧道线程退出会报错，不再假装已连接）。
- **1.3.0**（2026-12-19）：修「日志走到 已连接 又立刻变回未连接」—— TProxyStartService 是立即返回的（隧道在 native 线程跑），1.2.0 误以为阻塞，返回后把 state 置 STOPPED 并 cleanup 杀掉内核/TUN。现改为启动成功后 state=RUNNING 并守住等 stop。
- **1.2.0**（2026-12-19）：修致命启动失败 —— 1.0/1.1 把 `v2rayfree.yaml` 放在 assets 子目录，aapt2 在 Windows 上会把子目录资源写成反斜杠（`assets\providers\...`），手机上 `AssetManager.open("providers/v2rayfree.yaml")` 抛 FileNotFoundException，卡死在「① 准备配置文件」。现把节点池资源平铺到 assets 根（`assets/v2rayfree.yaml`），代码里再写到 `files/mihomo/providers/v2rayfree.yaml`（与 config.yaml 的 path 对应）。同时校验 APK zip 里 local/central 名字一致、无反斜杠。
- **1.1.0**：界面底部阶段日志 + 阶段通知。
- **1.0.0**：首个版本。
## v1.7.0（2026-12-19 深夜）
- 修正提示文案：不再说「钥匙形状图标」，改为「连上后状态栏会出现「VPN」标识」。
- 状态卡片新增实时网速（↑ 上行 / ↓ 下行）。
- 新增「模式」按钮：规则（国内直连、国外走节点） ↔ 全局（所有流量走节点），通过 mihomo API PATCH /configs 切换。
- 新增开机自启：上次是开着的话，重启手机后自动拉起 VPN（BootReceiver + RECEIVE_BOOT_COMPLETED）。
- 节点池刷新为当日最新（4 源：v2rayfree / nodetoolbox / leidahub / clashnodefree）。

## v1.7.1（2026-12-19 23:55）
- 撤销开机自启（用户要求：必须手动点才启动；删 BootReceiver 与 RECEIVE_BOOT_COMPLETED）。
- url-test 测速频率加快：interval 300→90 秒、tolerance 80→50（更快切到更快的节点）。
- 节点源扩到 7 个：v2rayfree / nodetoolbox / leidahub / clashnodefree / xfxssr / zhuhai / proxypool（后两个走本机代理抓 github raw）。
