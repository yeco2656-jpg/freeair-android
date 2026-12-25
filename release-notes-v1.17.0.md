versionCode 25 / 1.17.0
apkSig=MEYCIQDr6z3JBJj3L3JvewKv4vXyqxsjuL79lA4zAPrxoLRagQIhAOeG8m8EyFWdvBJ/Putb/jBu5x0HU4VOCOrT1AzbFme0

## FreeAir 手机版 v1.17.0（2026-12-26）

### 变更（与电脑端 12-26「换搜索通道 + 四轮扩源」同一套）
- **正常池新增 9 个实测存活源**（隔离内核 google 204 逐条实测后有活节点才留）：
  `barryfar`、`mfuuv2`、`multiproxy`、`openproxylist`、`ruk1ng`、`solispirit_ss`、`solispirit_vmess`、`subcrawler`、`tgparse`。
- **移出**：老源 `ripaojiedian` 本轮 6→0 活，按 prune 既有逻辑（0 活移出）进冷宫；12 个实测活 ≤2 条的候选源不进池（写进 `DISABLED_SOURCES`，冷宫复检仍会按 24h 退避复看）。
- 正常池 **18 源 / 190 条**（`assets/*.yaml`）；次等池 **2 源 / 8 条**（`sec_official` 4 + `sec_zhuhai` 4；其余 `sec_*` 为空占位）。
- 修复转换问题（`subconvert.py`）：vmess `http-opts.path` 字符串→列表（否则 mihomo 报 `'http-opts.path' is not a slice` 整源加载失败）；SS 乱码 cipher/password 整条丢弃；节点字符串清理 C0/C1 控制字符（否则 provider YAML 报 control characters 整文件加载失败）。
- `Core.java` / `MainActivity.java` 的源清单同步为 18 正常源 + 20 次等池源。
- versionCode 24→25，versionName 1.16.0→1.17.0，同签名，可直接应用内更新 / 覆盖安装。

### 校验
- APK SHA-256：57371a57cc9ea5067ac06acaa6184be189add41b1a865028266aab07bc0e0000
- 大小：24944814 字节（23.79 MB）
- 签名证书 SHA-256：6bb91e312f8ff603f1c9e253db81eefb7d2fe3ce427269727927aadb566b3cee（与 1.12–1.16 同证书）
- apkSig 已用内置 release-ec-public 公钥验签通过（VERIFY_OK）
- 手机配置（assets/config.yaml + providers×18 + providers_secondary×20）用 Windows mihomo `-t` 校验：`test is successful`