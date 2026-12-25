# FreeAir 手机版（Android）

自研 Android VPN 客户端：`VpnService` 壳（纯 Java，无 AndroidX/Kotlin）+ [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) + [mihomo](https://github.com/MetaCubeX/mihomo) v1.19.35 官方 Android 内核。

## 下载

- 最新版：[Releases](../../releases/latest) → `FreeAir-1.17.0-arm64.apk`
- 直链：`https://github.com/yeco2656-jpg/freeair-android/releases/latest/download/FreeAir-1.17.0-arm64.apk`

装法：传到手机 → 点 APK → 允许「安装未知应用」→ 打开 → 点「启动」→ 系统弹「连接请求」时点**确定**。

> **v1.12.0 换正式签名了：1.11.x 及更早版本不能覆盖安装** → 先在手机上卸载旧版，再手动装一次 `FreeAir-1.12.0-arm64.apk`（旧版里的固定节点/设置会清空，重新选即可）；从 1.12.0 起后续版本应用内更新可正常覆盖。

## 特性（v1.17.0）

- **节点源扩容到 18 个正常池源（v1.17.0，与电脑端 12-26 同一套）**：电脑端换搜索通道（GitHub Search API + 节点雷达 38 源表 + 余下引擎实测）后新增 9 个实测存活源（barryfar / mfuuv2 / multiproxy / openproxylist / ruk1ng / solispirit_ss / solispirit_vmess / subcrawler / tgparse），去掉 0 活的 ripaojiedian；正常池 18 源 190 条、次等池 2 源 8 条（official 4 + zhuhai 4）。`update-providers.py` / `subconvert.py` 同步修复：vmess http-opts.path 列表化、SS 乱码口令丢弃、C0/C1 控制字符清理。versionCode 24→25、versionName 1.16.0→1.17.0。

- **Zhuhai 源整源划入次等池**（v1.16.0，与电脑端 12-24 夜同一套）：源标记为 Zhuhai（`Zhuhai|...`，GitHub zhuhaiuk/free-nodes）的 7 个节点从正常池全部挪进次等池 `providers_secondary/zhuhai.yaml`，正常池（10 源 119 条）不含任何 Zhuhai 节点，只有点「次等池:开」才会用到（次等池 10 源 34 条）。电脑端 `update-providers.py` 加源级规则 `SECONDARY_SOURCES={'zhuhai'}`、`revive-providers.py` 复活也只写次等池。versionCode 23→24、versionName 1.15.0→1.16.0。

- **被 Google 判错地区的节点降级进次等池**（v1.15.0，与电脑端 12-24 晚同一套）：电脑端实测全池节点（`curl google.com` 被 302 到 `google.com.hk` = Google 把该 IP 认成香港/中国大陆），把 5 个误判节点挪进次等池 `providers_secondary/`；手机端 assets 同步同一批数据（正常池 126 条 / 次等池 27 条）。次等池源 7→10 个（新增 `sec_alvinwiki` / `sec_official` / `sec_pawdroid`），`Core.ensureAssets` 与 `MainActivity.SECONDARY_NAMES` 清单、`更新节点` 拉取范围同步扩到 10 个 `sec_*` 源。versionCode 22→23、versionName 1.14.0→1.15.0。

- **次等池（港澳台节点）**（v1.14.0，与电脑端 12-24 晚同一套）：台湾/香港/澳门节点不再丢弃，单独放 `providers_secondary/`（`sec_*` 源）+ 组 `FreeAirSecondary`；新增外层 `FreeAirOut`（select：`FreeAir` 正常池 → `FreeAirSecondary` 次等池，`MATCH,FreeAirOut`）。主界面新增按钮 **「次等池:关 / 次等池:开」**：点一下切到港澳台节点并测一轮速（`PUT /proxies/FreeAirOut`），再点切回正常池；状态卡显示「次等池(港澳台)」。「更新节点」现在把正常池 10 源 + 次等池 7 源一起从 GitHub assets 同步。url-test 参数与电脑端对齐：`expected-status: 204`、`tolerance: 80`、`timeout: 8000`。versionCode 21→22、versionName 1.13.1→1.14.0。
- **修「全新安装缺资源」**（v1.14.0）：`Core.ensureAssets` 里写死的 `xyfqzy.yaml` 在 assets 里已不存在（PC 端该源已进冷宫）→ 全新安装会在 `copyAsset` 抛错；现在资源清单与实际 assets 一致（10 正常 + 7 次等池），且缺失资源改为跳过记日志不中断。
- **健康检查地址修正**（v1.13.0）：url-test / 守卫 / 重测速 / 延迟探测的测试地址由 `www.gstatic.com/generate_204` 改为 `https://www.google.com/generate_204`（与电脑端 12-23 修复同步）。旧地址国内可直连，国内落地节点也能通过检查并以「最快」被选中 → 外网全挂；新地址国内节点必超时被淘汰。同时节点池刷新（11 源 / 163 节点）。
- **独立 release 签名 + 离线验签**（v1.12.0）：APK 改用本地独立 RSA-4096 release 密钥签名（不再是 debug 证书）；App 内置 ECDSA P-256 公钥，下载后对 APK 全文件做 `SHA256withECDSA` 离线验签（签名来自 Release 正文 `apkSig=...`，私钥只在电脑本地、不进仓库）。这样即便 GitHub 发布内容被改，没有私钥也换不了 APK
- **系统设置引导**（v1.12.0）：主界面新增「系统设置：始终开启 VPN · 电池优化」→ 一键打开系统 VPN 设置（开「始终开启的 VPN」+「屏蔽未使用 VPN 的连接/锁定」）和电池优化白名单
- **全部节点空态**（v1.12.0）：节点池为空时不再弹空列表，直接提示先去「更新节点」或「导入新节点」

- 整机 VPN 接管：`VpnService` 建 TUN → `hev-socks5-tunnel 2.21.0` 转 SOCKS5 → mihomo `10808` 端口 → 规则分流
- **「更新节点」按钮修复**（v1.11.2）：旧版点它仍去拉已停用的 `v2rayfree.cc`（写进不再被引用的 `providers/v2rayfree.yaml`，等于没更新）。现在改成从 GitHub 仓库最新 `assets/` 同步 10 个 provider（先走 `gh-proxy.org` 镜像，再直连），**手机端不用等新 APK 也能拿到电脑端最新节点池**；同步完点「停止」再「启动」生效
- 内置 **10 家健康节点源**（`official` 官方包 10 类工具 × ip/ipp 两套全槽位 + legacy singbox 共 26 条，健康修剪后 20 条；另有 `alvinwiki` + 8 家实测存活第三方，共 **75 节点**，2026-12-22 深夜全池健康检查后修剪，与电脑端同一批 provider）；url-test 自动选最快
- **修复应用内更新校验失败**（v1.11.1）：1.10.0/1.11.0 里读签名只传了 `GET_SIGNING_CERTIFICATES`（且读本机包传了 0），Android 系统的 `getPackageArchiveInfo` 只在 flags 含 `GET_SIGNATURES` 时才去收集证书 → 拿到的签名永远为空 → 下载完 1.11.0 就报「安装包校验不通过（包名/签名/版本）」。现改为 `GET_SIGNATURES | GET_SIGNING_CERTIFICATES` 双 flag + 多路兜底，失败会写明具体原因（包名不符/版本号未升/签名证书不一致/安装包签名读不到…）。**注意：1.10.0/1.11.0 的旧版校验本身有 bug，请手动装一次 1.11.1；之后应用内更新就能用了**
- **全部节点**（v1.11.0）：主界面「全部节点」→ 弹窗列出节点池里每一个节点（`延迟 ms · 显示名`，有响应按延迟排前、超时排后），带搜索筛选框；点一条即固定，点「★ 自动（全局最快）」恢复自动
- **可读节点名**（v1.11.0）：节点名一律 `来源 · 国家/地区 · 协议 · 端口`（如 `官方 · 🇺🇸 美国 圣何塞 · Hysteria · 35678 · 24.21`、`官方 · 🇺🇸 美国 圣何塞 · ShadowQUIC · 25443 · 0.165`、`ClashSubURL · 美国_加州_01`），不再出现看不懂的原始 ID
- **规则模式**（`GEOSITE,cn` + `GEOIP,CN` 国内直连，其余走节点；私网 / IPv6 私网 / 组播 / `.local` 直连）与**全局模式**一键切换
- 守卫（Guard.java）：每 30 秒看当前节点，延迟 > 800 ms 或超时就换最快；每 10 分钟一次全量测速；可按国家/地区或单个节点固定
- **应用内自动更新**（v1.10.0）：启动时静默检查 GitHub Releases，有新版本时右下角「检查更新」小胶囊亮**红点** → 点开看更新说明 →「立即更新 / 暂不更新」→ 下载 → 校验 → 调系统安装器
- 下拉通知栏**快捷设置磁贴**（v1.8.2）
- 界面：状态卡 + 启动/停止 + 重新测速 + 更新节点 + 模式 + 导入新节点 + 选国家/地区 + 全部节点 + 阶段日志
- 权限只要 INTERNET / FOREGROUND_SERVICE(+SPECIAL_USE) / POST_NOTIFICATIONS / REQUEST_INSTALL_PACKAGES
- 体积 23.8 MB（内核以 `libmihomo.so` 压进 APK）；minSdk 26（Android 8），targetSdk 34，仅 arm64-v8a

## 自动更新怎么工作

```
App 启动 / 回到前台（最多每 6 小时一次，只在前台，无常驻、无定时器）
   └─ GET api.github.com/repos/yeco2656-jpg/freeair-android/releases/latest
        网络三路回退：VPN 开着 → 本机 mihomo SOCKS5 127.0.0.1:10808 → 直连 GitHub → gh-proxy.org 镜像
   └─ 版本比较：release 正文里的 versionCode 优先；没写就比 tag 的 semver（v1.10.0 > v1.9.0）
        有新版本 → 右下角小胶囊变「发现新版本 x.y.z」+ 右上角红点亮起（状态缓存在 SharedPreferences，重启仍在）
        点小胶囊 → 弹窗：更新说明（release 正文）+ 安装包大小 → [立即更新] [暂不更新]
          [暂不更新] 只关弹窗，红点保留；之后随时可再点
          [立即更新] 后台下载到 files/update/（断点续传，进度弹窗可取消）
              → 校验：文件大小 + GitHub 资产自带的 sha256 digest
              → 校验 APK：包名 com.yeco.freeair、签名证书与本机一致、versionCode 比当前大
              → 离线验签：APK 全文件 SHA256withECDSA 对上内置公钥（apkSig=...）
              → 调系统安装器（content:// 经自写 UpdateProvider 只读授权）→ 覆盖安装，数据不丢
```

- 没更新时点小胶囊 = 立即手动检查一次（不受 6 小时限制）；「已是最新 / 检查更新」。
- 第一次更新需要用户在系统页里允许一次「FreeAir 安装未知应用」（Android 8+ 限制，任何侧载自更新都要）。
- 发新版只要：改 `AndroidManifest.xml` 的 `versionCode`/`versionName` → `build-apk.ps1`（读本地 `D:\Tools\FreeAir\keys\freeair-release.p12` 正式签名）→ 用 `ReleaseSigTool sign` 对 APK 生成离线签名 → `git commit/tag` → `gh release create vX.Y.Z FreeAir-X.Y.Z-arm64.apk`，正文写 `versionCode NN / X.Y.Z` 和 `apkSig=<base64>`。已装用户下次打开 App 就会亮红点。

## 架构

```
src/com/yeco/freeair/
  MainActivity.java    界面：状态、节点/延迟、启动/停止、重新测速、导入新节点、阶段日志、更新胶囊/对话框
  AirVpnService.java   VpnService：TUN 198.18.0.1/30 + fc00::1/126，路由 0.0.0.0/0、::/0
                       → 起 mihomo（nativeLibraryDir/libmihomo.so -d files/mihomo）
                       → 等 10808/9097 → 写 hev.yaml → TProxyService.TProxyStartService(cfg, fd)
  Core.java            资源释放（versionCode 变化时重刷 assets）、端口等待、httpGet/Patch/Put/Delete、日志滚动
  Guard.java           守卫：慢/超时自动换节点、定时全量测速、固定国家/节点
  Country.java         国家/地区识别（assets/countries.json，与电脑端同表）
  FreeAirTile.java     通知栏快捷设置磁贴
  Updater.java         自动更新状态机：查 GitHub Releases、下载（断点续传）、sha256/包名/签名校验 + 离线验签（ECDSA P-256）、调安装器
  UpdateProvider.java  content:// 只读共享安装包给系统安装器（替代 AndroidX FileProvider）
assets/              config.yaml（mixed-port 10808、10 provider、直连规则）、10 个 provider（official/alvinwiki/clashsuburl/ermaozi/nodetoolbox/nomorewalls/proxypool/ripaojiedian/xyfqzy/zhuhai）、countries.json、geosite.dat、country.mmdb（共 14 个文件）
res/xml/             network_security_config.xml（默认禁明文，只放行 127.0.0.1/localhost）、backup_rules.xml、data_extraction_rules.xml
res/layout/          activity_main.xml（含右下角更新胶囊 + 红点，纯 XML，无 AndroidX）
```

## 构建（不用 Gradle / Android Studio）

需要：Android SDK build-tools 34.0.0、platforms/android-34、JDK 17–21。

```
# 目录（aapt2 在 Windows 下不认中文路径，所以放纯英文路径）
D:\_apkbuild\src  ← 本仓库内容
D:\_apkbuild\dl   ← mihomo-android-arm64-v8 (解压 mihomo-android-arm64-v8-v1.19.35.gz，64,060,568 B)
D:\_apkbuild\hov  ← 解压 hev-socks5-tunnel.aar（含 classes.jar 与 jni/）
$env:JAVA_HOME='C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot'
pwsh -NoProfile -File D:\_apkbuild\src\build-apk.ps1 -Root D:\_apkbuild
# 产物：D:\_apkbuild\build\FreeAir-<versionName>-arm64.apk（版本号从 AndroidManifest.xml 读，并打印 SHA256）
```

组件来源：
- mihomo: <https://github.com/MetaCubeX/mihomo/releases/tag/v1.19.35> → `mihomo-android-arm64-v8-v1.19.35.gz`
- hev-socks5-tunnel: <https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.21.0> → `hev-socks5-tunnel.aar`

构建里绕过的两个坑：
1. JDK 21 的 javac 编匿名内部类，build-tools 34 的 d8 会 NPE → 回调全部改 lambda，并把 `core-lambda-stubs.jar` 加进 `-bootclasspath`。
2. aapt2 在 Windows 会把子目录 asset 写成反斜杠路径（`assets\providers\...`）→ 打包脚本里自动改成 `/`。

## 隐私与合规

- 不收集、不上传统计/崩溃/设备标识；没有第三方 SDK、没有广告。
- `allowBackup=false` + `dataExtractionRules`/`fullBackupContent` 全排除：`files/mihomo`（节点配置）、`shared_prefs` 不会被云备份或换机迁移带走。
- 默认禁止明文 HTTP，只对 `127.0.0.1` / `localhost`（mihomo 本机 API 与 SOCKS）放行；更新与订阅全部走 HTTPS。
- 更新包必须通过 SHA-256 + 包名 + APK 签名证书 + versionCode + 离线签名（内置 EC 公钥）五重校验才会交给系统安装器，且只从本仓库 Releases（或 gh-proxy 镜像）获取。
- 内置节点均为公开免费订阅源，不保证可用性与安全性；请遵守当地法律法规，仅用于合法用途。免费节点会波动，失效时点「更新节点」或到电脑端 refresh。

## 常见问题

- **状态栏/设置里显示「网络连接受限」或 Wi-Fi 带感叹号？** 这是 Android 的 Captive Portal 检测（系统去访问 Google 的 generate_204 地址）在国内本来就不通，与 VPN 无关；可用 adb 改成国内 204 地址：`adb shell settings put global captive_portal_http_url http://connect.rom.miui.com/generate_204`（https_url 同理）。
- **怎么知道有新版本？** 打开 App 时自动查（6 小时一次）；有新版右下角小胶囊亮红点，写「发现新版本 x.y.z」。也可以随时点「检查更新」手动查。
- **不想更新行不行？** 行。点「暂不更新」只是关掉弹窗，不影响使用；红点会留着提醒。
- **更新失败？** 先看 Toast 提示（会写明原因：签名证书不一致 / 离线签名不符 / 版本号未升 / 缺 apkSig 等）；VPN 开着时更新走隧道，没开时直连 GitHub，都不通会自动试 gh-proxy 镜像。仍失败可在电脑上下载 Release 的 APK 传手机手动装（同签名可直接覆盖）。
- **v1.11.x → v1.12.0 提示签名证书不一致？** 这是预期的：v1.12.0 起改用独立 release 签名，先卸载旧版再手动装一次 v1.12.0（之后应用内更新正常）。
- **为什么第一次更新要允许「安装未知应用」？** Android 8+ 对侧载安装器的强制要求，只放给 FreeAir 即可。
- **为什么更新节点有时全显示超时？** 免费公开节点本身波动，不是脚本/App 错。
- **手机端没真机测过**：编译/签名/结构校验、PC 内核 `-t` 校验都过；装完看界面底部日志。

## 签名

**v1.12.0 起用独立 release 证书**（RSA-4096，`CN=FreeAir, OU=FreeAir, O=FreeAir, L=Zhangjiakou, ST=Hebei, C=CN`，SHA-256 `6bb91e312f8ff603f1c9e253db81eefb7d2fe3ce427269727927aadb566b3cee`）。keystore 与密码只在电脑本地 `D:\Tools\FreeAir\keys\`（不进 git）；`build-apk.ps1` 默认用它签名，`-UseDebug` 才回退 debug 证书（仅调试用）。

另有一把 **ECDSA P-256 离线验签密钥**：私钥同样只在 `D:\Tools\FreeAir\keys\release-ec-private.b64`，公钥硬编码在 `Updater.RELEASE_PUB_KEY_B64`；每次发版用 `D:\Tools\FreeAir\tools\ReleaseSigTool` 对 APK 全文件签名，把 base64 写进 Release 正文 `apkSig: ...`。App 下载完会离线验签。

旧版（≤1.11.2）用的是 Android debug 证书（SHA-256 `6f27f525eb026205a7a7914b576c609ac200ed7c2c103a1caf2e33f66ec8a911`），与 v1.12.0 不通用 → 旧版需先卸载再装一次 v1.12.0。

## 更新记录

- **1.10.0**（2026-12-21）：
  ① **应用内自动更新**：`Updater.java` + `UpdateProvider.java`，右下角「检查更新」小胶囊 + 有新版亮红点；「立即更新 / 暂不更新」；断点续传下载；大小 + GitHub sha256 digest + 包名 + 签名证书 + versionCode 五重校验后调系统安装器；网络三路回退（本机 SOCKS → 直连 → gh-proxy 镜像）。
  ② 安全加固：去掉全局 `usesCleartextTraffic="true"`，改 `network_security_config`（只放行 127.0.0.1/localhost 明文）；新增 `dataExtractionRules` / `fullBackupContent` 全排除。
  ③ 分流规则补齐：IPv6 私网 `fc00::/7`、链路本地 `fe80::/10`、`::1/128`、IPv6 组播 `ff00::/8`、IPv4 链路本地 `169.254.0.0/16`、组播 `224.0.0.0/4`、`255.255.255.255/32`、`DOMAIN-SUFFIX,local` 直连（之前 IPv6 局域网会走代理）。
  ④ 健壮性：内核进程提前退出时端口等待立即失败（不再干等 20 秒）；清理时 `destroy → waitFor(1.5s) → destroyForcibly` 防残留；`freeair.log` 超 128 KB 自动滚动；HTTP 请求带 `User-Agent`。
  ⑤ 构建脚本：版本号从 manifest 读，产物名 `FreeAir-<ver>-arm64.apk`，打印 SHA256；仓库不再跟踪 APK（改由 Releases 托管）。
  ⑥ 沿用 1.9.0 的 26 家节点源 + 11 官方节点（未单独发过 Release）。
- **1.13.0**（2026-12-23）：健康检查地址 gstatic → `google.com/generate_204`（国内直连的 gstatic 会让国内节点拿「最快」被选中 → 外网全挂）；url-test tolerance 30→60；节点池 11 源/163 节点；versionCode 20。同 1.12.0 签名，可直接覆盖升级。
- **1.12.0**（2026-12-23）：独立 release 签名 + App 内置 EC 公钥离线验签（apkSig）；系统设置引导按钮（始终开启 VPN / 锁定 / 电池优化）；全部节点空态文案；versionCode 19。⚠️ 1.11.x 不可覆盖，先卸旧版再装一次。
- **1.9.0**（2026-12-20）：节点源扩到 26 家（+vpnchina/clashnode/ip43/pawdroid/mfuu/barabama/au1rxx/v2rayng/wg-us-01 等），assets 30 项；versionCode 14。
- **1.8.2**（2026-12-20）：通知栏快捷设置磁贴 `FreeAirTile`（Android 14+ 用 PendingIntent 版 `startActivityAndCollapse`）。
- **1.8.1**：节点源 16 家（~822 节点）。
- **1.8.0**：守卫自动换节点 + 选国家/地区 + url-test timeout 单位修复（5 毫秒→3000 毫秒）。
- **1.7.1**：撤销开机自启（必须手动点启动）；节点源 7 家。
- **1.7.0**：实时网速、规则/全局模式切换、提示文案。
- **1.6.0**：配置性能优化（unified-delay / tcp-concurrent / sniffer / find-process-mode off）。
- **1.5.0**：多源节点池；升级安装按 versionCode 强制重刷 assets。
- **1.4.0**：「更新节点」按钮（在线拉 v2rayfree.cc 订阅）。
- **1.3.x**：TProxy 看门狗（隧道线程退出报错）；修「连上即掉」。
- **1.2.0**：assets 平铺，修 Windows aapt2 反斜杠路径导致 FileNotFoundException。
- **1.1.0**：阶段日志 + 阶段通知。
- **1.0.0**：首个版本。