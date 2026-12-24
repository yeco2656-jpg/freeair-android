versionCode 22 / 1.14.0
apkSig=MEQCIGMQaUmSjFKmrJP0p4vksS6Lv6wLUEeo0Z1G8OMDwXRvAiBaEmTzg9vGz6uyKLqmezjzbFr0WWoXk2CMk0IoZITaRQ==

## FreeAir 手机版 v1.14.0（2026-12-24）

### 变更（与电脑端 12-24 晚「港澳台次等池」同一套）
- **次等池（港澳台节点）**：台湾 / 香港 / 澳门节点单独放 `providers_secondary/`（源名 `sec_*`）+ 新组 `FreeAirSecondary`（url-test）；新增外层 `FreeAirOut`（select：`FreeAir` 正常池 → `FreeAirSecondary` 次等池），规则改 `MATCH,FreeAirOut`。**默认还是走正常池**（`FreeAirOut` 第一项 = `FreeAir`）。
- **主界面新按钮「次等池:关 / 次等池:开」**：点一下 = `PUT /proxies/FreeAirOut {"name":"FreeAirSecondary"}` + 给次等池测一轮速挑最快，再点一下切回正常池；状态卡节点行后缀显示「· 次等池(港澳台)」。「重新测速」测的是当前在用的那一组。
- **「更新节点」同步次等池**：正常池 10 源 + 次等池 7 源（`assets/sec_<名>.yaml` → `providers_secondary/<名>.yaml`）一起从 GitHub assets 拉取；提示里分别报正常池/次等池条数。
- **url-test 参数与电脑端对齐**：`expected-status: 204`、`tolerance: 80`、`timeout: 8000`（原 60 / 3000）。
- **修「全新安装缺资源」**：`Core.ensureAssets` 里写死的 `xyfqzy.yaml` 在 assets 已不存在（源进了冷宫）→ 全新安装会 `FileNotFoundException`；现在资源清单与实际 assets 一致（10 正常 + 7 次等池），缺失资源跳过并记日志。
- 节点池：正常池 10 源 147 条；次等池 7 源 20 条（台 18 + 港 2）。versionCode 21 → 22，versionName 1.13.1 → 1.14.0，与 1.13.x 同签名，可直接应用内更新 / 覆盖安装。

### 校验
- APK SHA-256：af0150408e6ec55e318d98d89d75a32405abfa7c8f6bd4d7552a993e4a120cde
- 大小：24943347 字节（23.79 MB）
- 签名证书 SHA-256：6bb91e312f8ff603f1c9e253db81eefb7d2fe3ce427269727927aadb566b3cee（与 1.12–1.13 同证书）
- apkSig 已用内置 release-ec-public 公钥验签通过（VERIFY=True）
- 手机配置（assets/config.yaml + providers + providers_secondary）用 Windows mihomo `-t` 校验：`test is successful`