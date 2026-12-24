versionCode 23 / 1.15.0
apkSig=MEUCIQDe3KnI92ybpQ4Zb6lVYO+rbMlUc/I/HogQ70o87IQo6QIgSzaRUXLTmEWRt9tQgCEJ/MPQRgzXpAVE54HSAsFqgHQ=

## FreeAir 手机版 v1.15.0（2026-12-24）

### 变更（与电脑端 12-24 晚「Google 误判节点降级」同一套）
- **被 Google 判成港/中的节点 → 降级进次等池**：电脑端逐个实测全池节点（curl `google.com` 看是否 302 到 `google.com.hk`），把 5 个被 Google 认成香港/中国大陆的节点（法国/美国 IP 都有这种）挪进次等池 `providers_secondary/`；手机端 assets 同步了同一批数据 —— 正常池不再含它们，只有开「次等池」才会用到。
- **次等池源 7 → 10 个**：新增 `sec_alvinwiki` / `sec_official` / `sec_pawdroid`（被降级的节点来自这几个源）；`Core.ensureAssets` 与 `MainActivity.SECONDARY_NAMES` 的清单同步扩到 10 个，`更新节点` 也一起拉这 10 个 `sec_*` 源。
- 状态卡/提示文案同步：「次等池(港澳台)」→「次等池(港澳台/误判)」。
- 节点池（本次 assets）：正常池 10 源 126 条；次等池 10 源 27 条（港澳台 + 被 Google 判错地区的 5 条）。versionCode 22 → 23，versionName 1.14.0 → 1.15.0，同签名，可直接应用内更新 / 覆盖安装。

### 校验
- APK SHA-256：ee027b786bfb893e180e67aab62b11e5ee53440ea8c9c88cbaeb4a9b33744403
- 大小：24943558 字节（23.79 MB）
- 签名证书 SHA-256：6bb91e312f8ff603f1c9e253db81eefb7d2fe3ce427269727927aadb566b3cee（与 1.12–1.14 同证书）
- apkSig 已用内置 release-ec-public 公钥验签通过（VERIFY=True）
- 手机配置（assets/config.yaml + providers×10 + providers_secondary×10）用 Windows mihomo `-t` 校验：`test is successful`