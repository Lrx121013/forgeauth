# ForgeAuth

> 完全自研的高功能 Android TOTP 验证器 · by **Lrxstudio · Lrx**

## English
ForgeAuth keeps OTP generation fully offline; cloud sync / email accounts / feedback are optional Supabase services, off by default (C-12).
Code types: TOTP / HOTP / Steam Guard / custom templates (URL, text, MD5).
Features: dual-PIN decoy vault, per-account locks, biometric unlock,
anti-screenshot, clipboard auto-clear, home-screen widget, QS tile,
recycle bin, groups/search/pin, usage stats, and a 3-theme engine —
**Material3**, **HyperOS-style (Miuix)** and the original **Lumen** design
language (soft-glow tech style with animated countdowns).

- Optional cloud (off by default): Supabase email-OTP account + end-to-end-encrypted vault backup + feedback. OTP codes never leave the device.
- Backup: your own AES-GCM encrypted file; import/export for Aegis,
  andOTP, 2FAS, FreeOTP and Google Authenticator migration codes.

## 简体中文
ForgeAuth 是一款核心验证完全离线的 Android 10+ 验证码器（TOTP/HOTP/Steam/模板码）；
云同步/账号/反馈为可选 Supabase 服务（默认关，设置→云服务；账本上传的是本机 DEK 端到端密文）——
带双 PIN 伪装库、逐账目加锁、防截屏、剪贴板自毁、主屏 Widget、快捷磁贴、
回收站、分组/搜索、使用统计，以及三主题引擎：Material3 / HyperOS 风格
（Miuix 开源库）/ 自研「流明 Lumen」柔光科技风（各含亮暗双模）。

## 构建（GitHub Actions）
1. 在本仓库 Settings → Secrets and variables → Actions 添加（可选）：
   `KEYSTORE_BASE64`（签名库 base64）、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`
2. push 到 `main` 或打 `v*` tag → Actions 自动跑 `:core:test` + `:app:assembleRelease`
3. 未配置 secrets 时自动降级 debug 签名（A-08），产物在 Actions Artifacts / Release 附件

本地构建需 JDK 17+ 与 Android SDK（compileSdk 36），Android Studio 直接打开即可。

## 工程结构
- `core/`  纯 Kotlin：OTP 引擎、加密、备份格式、领域模型（JVM 单测覆盖 RFC 向量）
- `app/`    Compose UI（三主题渲染树）+ 数据层 + 系统集成（Widget/磁贴/捷径/剪贴板守护）
- `docs/`   spec.md（开发唯一输入）/ acceptance.md（验收对照）/ 变更记录 C-xx

License: MIT © Lrxstudio · Lrx
