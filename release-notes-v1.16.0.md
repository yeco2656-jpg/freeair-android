versionCode 24 / 1.16.0
apkSig=MEUCIQDDPpTChl9sBBBTzXRBFXMKjGoSDy4qTKnyN4WTXdUyTAIgemxEY/SMeh81ORwZ6d6dOANDQVSyyI5H79A39MqTttU=

## FreeAir 手机版 v1.16.0（2026-12-24）

### 变更（与电脑端 12-24 夜「Zhuhai 源整源划入次等池」同一套）
- **Zhuhai 源整源划入次等池**：电脑端把源标记为 Zhuhai（GitHub zhuhaiuk/free-nodes，节点名 `Zhuhai|...`）的 7 个节点全部从正常池挪到次等池 `providers_secondary/zhuhai.yaml`；正常池不再出现任何 Zhuhai 节点，只有开「次等池」才会用到。`update-providers.py` 新增源级规则 `SECONDARY_SOURCES={'zhuhai'}`，`revive-providers.py` 冷宫复活同口径（只写次等池，不写回正常池）。
- 手机端 assets 同步同一批数据：正常池 10 源 119 条；次等池 10 源 34 条（含 Zhuhai 7 条）。versionCode 23 → 24，versionName 1.15.0 → 1.16.0，同签名，可直接应用内更新 / 覆盖安装。

### 校验
- APK SHA-256：86d9ac9f9fa789d049b5ee84522c45b41fbf4615e82e4c235d72ff0d7e0714fe
- 大小：24943558 字节（23.79 MB）
- 签名证书 SHA-256：6bb91e312f8ff603f1c9e253db81eefb7d2fe3ce427269727927aadb566b3cee（与 1.12–1.15 同证书）
- apkSig 已用内置 release-ec-public 公钥验签通过（VERIFY_OK）
- 手机配置（assets/config.yaml + providers×10 + providers_secondary×10）用 Windows mihomo `-t` 校验：`test is successful`