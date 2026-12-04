# 检验文档 v1 · ForgeAuth · 2026-12-03
> 依据：目标文档 spec.md v1 + 原型 prototype-v1.html（待生成）。
> S-04 仅预填「预期」列；「实际 / 状态 / 备注」由 S-09 验收时填写。
> 本文件填写完成版 = 验收对照表（R-12），不另建对照表，不得删行。

| 编号 | 来源 | 预期（S-04 预填） | 实际（S-09 填） | 状态 | 备注 |
|---|---|---|---|---|---|
| A-01 | spec §2 D-03/D-04 | Kotlin+Compose；minSdk 29；CI 构建通过 | run11 CI assembleRelease 成功；AGP 9.5.3/Gradle 9.6/compileSdk 37/Kotlin 2.4.20/miuix 0.9.4 全解析 | ⚠️ | CI 证据：run11 BUILD SUCCESSFUL 2m14s；minSdk 29 需真机核验 |
| A-02 | spec §2 D-05 | zh/en 双语资源完整，布局无硬编码文案 | | | |
| A-03 | spec §2 D-07 | 三主题即时切换不重建数据层，各含亮/暗 | | | |
| A-04 | spec §2 D-08 | TOTP/HOTP 过 RFC 6238/4226 官方向量；Steam 5 位 base64 码正确；模板码 URL/文本/MD5 可出结果 ||| C-14：Steam 位数按 core 事实 5 位|
| A-05 | spec §2 D-09 | GA 迁移码 + Aegis/andOTP/2FAS/FreeOTP 备份导入自测通过；URI 批量导出可被 GA 识别 | | | |
| A-06 | spec §2 D-10/D-22 | Manifest 无 INTERNET；8 项权限全部运行时懒申请 | | | |
| A-07 | spec §2 D-11 | FLAG_SECURE 生效；剪贴板按时限清空；假 PIN 进伪装库；逐账目锁单独生物验证 | | | |
| A-08 | spec §2 D-12 | Widget 锁外不显码；磁贴即时锁定；长按捷径 3 项可用 | | | |
| A-09 | spec §2 D-13 | 搜索/分组/置顶/拖排可用；回收站 30 天恢复；复制计数记录 | | | |
| A-10 | spec §2 D-15/D-16 | Lumen 主题动效（呼吸倒计时/辉光）全量；打码/显形/复制行为设置项齐全 | | | |
| A-11 | spec §2 D-17/D-18/D-19 | 重置抹除+助记词恢复双轨生效；6 步向导跑通 | | | |
| A-12 | spec §2 D-20 | 应用名 ForgeAuth；包名 com.lrxstudio.forgeauth；关于页署名 Lrxstudio · Lrx | | | |
| A-13 | spec §5 规则 | PIN 失败 5 次起冷却 30s 指数递增、10 次后仅重置；Widget 锁外只显打码态 | | | |
| A-14 | spec §3 A-01+C-02 | vault.json 整体 AES-GCM，主密钥出 Keystore 不落盘；杀进程重启数据完整 | | | |
| B-01 | spec §7 标注（FAB） | 56×56px | | | |
| B-02 | spec §7 标注（触控） | 全部可点目标 ≥44×44px | | | |
| B-03 | spec §7 标注（主屏） | 行高 64px；码数字体 32px 等宽；issuer 14px | | | |
| B-04 | spec §7 标注（骨架） | 组头 48px；搜索栏 48px；间距 4px 基数；卡片圆角 8px；对话框圆角 16px；字阶 12/14/16/20/24/32 | | | |
| B-05 | spec §7 标注（环/其他） | 倒计时环 20px/线宽 2px；生物按钮 44px；Widget 单码卡 160×80px | | | |
| B-06 | spec §9 歧义取值 | 顶栏 56 / 键盘键 72 / 插画位 96 / 段控件 36(热区44) / 取景框 180 / 主题预览 64；圆角令牌 8 + 皮肤系数 8/14/20 | | | |
| C-01 | 原型 v1 矩阵 #1（默认态） | 主屏列表默认展示，打码态按 D-16 | | | |
| C-02 | 原型 v1 矩阵 #2（空状态） | 插画位+「添加第一个账户」文案 | | | |
| C-03 | 原型 v1 矩阵 #3（loading） | 骨架屏/进度指示 | | | |
| C-04 | 原型 v1 矩阵 #4（错误态） | 非法 Base32 行内红字且不提交 | | | |
| C-05 | 原型 v1 矩阵 #5（锁定页） | 数字键盘+生物入口+冷却提示样例 | | | |
| C-06 | 原型 v1 矩阵 #6（伪装库） | 仅 decoyVisible 账目、无露馅提示 | | | |
| D-01 | spec §8 判据 1 | 干净仓库 push → Actions 产出可安装 APK（无 secrets 时 debug 兜底） | artifact ForgeAuth-release 2.0MB 已产出（debug 签名兜底，未配 keystore secrets） | ⚠️ | 已发布 Release v1.0.0：app-release.apk 4.0MB（debug 签名兜底）；正式签名待 keystore secrets ||
| D-02 | spec §8 判据 2 | core 单测全绿（RFC 向量 + 模板码用例） | | | |
| D-03 | spec §8 判据 3 | 互操作导入导出用例通过 | | | |
| D-04 | spec §8 判据 5 | 双轨恢复/抹除实测 | | | |
| E-01 | AP-14 自查 | 原型/实现标注 0 处模糊词（合适/舒适/适中） | | | |
| E-02 | AP-15 自查 | 原型锁定后 0 处未经记录的视觉改动 | | | |
| E-03 | AP-08 自查 | 摘要/目标文档 §3 内 0 处业务规则混入自决项 | | | |
| F-01 | C-01 回扣 | 伪装库内设置页 = 精简版（无隐藏库/双PIN/回收/助记词条目），真库设置完整 | | | |
| F-02 | C-02 回扣 | 存储实现为加密 JSON 单文件，与 spec §3 A-01 修订一致 | | | |
| F-03 | C-03 回扣 | 密钥信封：vault.json 由 DEK 加密；W-ks 走 Keystore、W-mn 走 BIP39(标准英文词表+SHA256 校验位)→PBKDF2 KEK；关闭助记词后 W-mn 删除且 Keystore 丢失不可恢复并设警告文案 | | | |
| F-04 | C-03 回扣 | widgetMode 设置项 PLAIN(默认)/MASKED；Widget 点击刷新 + 解锁后主动更新 | | | |
| F-05 | C-04 回扣 | biometricEnabled/wizardDone 键存在；shortcuts meta-data 已声明；5 条新 strings 双语齐全 | | | |
| F-06 | C-05 回扣 | Widget 线性进度条替代圆环已获用户复核（✅/降级需记录原话） | | | |
| G-01 | C-12 回扣 | Supabase 三能力：Auth 邮件 OTP 注册/登录、vaults 表同步（RLS=auth.uid）、feedbacks 反馈表；EMAS 痕迹为 0（Sophix/MPServerless/aliyun 仓库行全无） | | | |
| G-02 | C-12 回扣 | anon key 走 BuildConfig/设置页双入口；仓库/workflow 无 service_role；热修复不存在，INTERNET 仅云开关激活时实际使用 | | | |
| G-03 | C-12 Auth | 邮箱 OTP 全流程：发码→验证→会话刷新/登出；SMTP=DirectMail 控制台配置即通 | | | |
| G-04 | C-12 同步 | 上传/换设备拉取恢复；冲突 updatedAt 新者+确认；云端只见密文 | | | |
| G-05 | C-12 反馈 | 反馈表单写 feedbacks 表（匿名/登录两路），4KB+限频；零新增权限 | | | |
| G-06 | C-11/C-12 凭据 | 全仓库 grep 无 service_role/SMTP 密码；教程为 Supabase 版且与 UI 一致 | | | |

## 未通过项处理区（S-09 填）
- ❌ …：修复回 S-08 / 用户同意降级（原话 + C-xx）
- ⚠️ …：原因 + 影响面（禁写「不影响」）

## 附录 · 真机冒烟清单（forge-data 域，报障请带序号+ROM 型号）
- ① Widget：a) 锁定态必显打码（A-13，任何 widgetMode）；b) 解锁回 App 后卡面自动变明文/更新——Glance 经 RemoteViews 渲染，MIUI/HyperOS launcher 为重点观察；c) 首次添加 getAppWidgetSizes 可能返空已按 160dp 兜底，观察进度条满格异常。
- ② 磁贴：点击必锁（GlobalLock 持久化，杀进程冷启动仍锁）；回桌面磁贴应显 ACTIVE；个别 ROM 限制后台拉起 Activity——锁生效但 App 不弹属 ROM 行为非 bug（runCatching 已兜底）。
- ③ PIN 冷却：错 5 次起 30s、逐轮翻倍，10 次后仅重置；冷却中杀进程重进仍在冷却（同步落盘验证点）；PIN 校验 0.2–0.5s（600k 迭代），必须非主线程（ANR 防线）。
- ④ 剪贴板自毁：33+ 未授通知权限时服务照常清理；被其他 App 覆盖剪贴板时不误清（所有权语义）；34+ specialUse 分支已处理。
- ⑤ Keystore：无 StrongBox 自动回落；清数据/换机旧 W-ks 不可解 → 助记词恢复或重置抹除，VaultKeyLostException 属预期。

## 归档清单（S-10）
[ ] 摘要 v1 [ ] 目标文档 v1 [ ] 检验文档 v1（填写完成版）
[ ] 原型 v1（历史版本留档） [ ] C-xx 变更记录
