# 目标文档 v1 · ForgeAuth · 2026-12-03
> 依据：澄清摘要 v1（用户 2026-12-03 回复「通过」强确认）。
> 本文件是 S-08 开发的唯一输入；与摘要版本同步，升版本旧档留档。

## 1 目标与范围
- 做什么：完全自研、功能拉满的 Android TOTP 验证器 ForgeAuth，
  开发者署名 Lrxstudio · Lrx；源码推 GitHub，Actions 云端编译 APK。
- 不做什么：
  ① Wear OS（→v1.1） ② 可分享主题包（→v1.1）
  ③ Supabase 同步实现（仅留接口） ④ 任何应用内网络请求（v1 零网络）
- 首版边界：第 3–7 轮勾选的全部功能一次性交付，不切 MVP。

## 2 开发决策清单（代码依据，D-01…D-23）
- D-01 完全自研；GitHub Actions 云端编译（第 1 轮补充）
- D-02 交付形态 Android APK（第 1 轮 Q4）
- D-03 Kotlin + Jetpack Compose（第 2 轮 Q1）
- D-04 minSdk = 29（Android 10）（第 2 轮 Q2）
- D-05 界面语言：简体中文 + 英文（第 2 轮 Q3）
- D-06 先写完全部代码；推送 GitHub 由用户执行（第 2 轮 Q4）
- D-07 三主题：Material3 / Miuix(HyperOS 开源库) / 自研 Lumen；
  各含亮暗双模 + 自定义强调色（第 2 轮补充 + 第 4 轮 Q3）
- D-08 码制：TOTP + HOTP + Steam + 模板码(URL/文本/MD5)
  + 小众算法（第 3 轮 Q1）
- D-09 导入：扫码 / 手输 / Google 迁移码 / Aegis / andOTP / 2FAS /
  FreeOTP；导出：标准 URI 批量 + 加密备份（第 3 轮 Q2）
- D-10 纯本地 + 加密备份文件；预留 SyncProvider 接口（第 3 轮补充）
- D-11 安全四件套：应用锁+生物 / 防截屏+剪贴板自毁 / 隐藏库(双PIN)
  / 逐账目锁+反爆破（第 3 轮 Q4）
- D-12 集成：主屏 Widget / QS 磁贴 / App 捷径；Wear 延后（第 4 轮 Q1）
- D-13 账目：搜索+分组+置顶+拖排 / 图标颜色 / 倒计时环+统计 /
  批量+回收站（第 4 轮 Q2）
- D-14 主界面=紧凑列表行+行内大码；右下 56px FAB（第 5 轮 Q1/Q2）
- D-15 自研主题「流明 Lumen」柔光科技风，动效拉满（第 5 轮 Q3）
- D-16 默认打码显示+点击显形；显形/复制交互全部可自定义（第 5 轮 Q4）
- D-17 忘 PIN：重置即抹除（默认）+ 助记词恢复（可选开启），
  设置中切换（第 7 轮合并裁决）
- D-18 伪装库：同一锁屏双 PIN 路由（第 7 轮）
- D-19 首启 6 步向导：语言→PIN→生物→主题→导入→伪装库（第 7 轮）
- D-20 命名 ForgeAuth，包名 com.lrxstudio.forgeauth（第 6 轮 Q1）
- D-21 体积不设上限，功能效果优先（第 6 轮 Q2）
- D-22 权限声明 8 项全懒申请，用不到不申请（第 6 轮 Q3）
- D-23 验收=检验文档逐行勾验 + CI 单测 + androidTest 冒烟（第 6 轮 Q4）

## 3 自决项（技术细节，如不同意请指出）
- A-01 存储：加密 JSON 单文件（vault.json，AES-256-GCM 整体加密，
  主密钥 Android Keystore 硬件级）+ DataStore 存设置
  （理由：C-02，去掉 Room/KSP 注解处理链，CI 盲构建少一类脆弱点；
  账目量级 ≤千条 JSON 足够；Aegis 同款思路）
- A-02 口令派生 PBKDF2-HMAC-SHA256（JCE 原生零依赖）
- A-03 扫码 zxing-android-embedded（不依赖 GMS，国产 ROM 可用）
- A-04 Google 迁移码 totp://restore：手写最小 protobuf 解析 +
  XOR/AES 解密，零新增重依赖
- A-05 Widget=Glance；磁贴=QS Tile；剪贴板自毁用前台服务定时
- A-06 自有备份 JSON（AES-GCM）；导入侧按结构嗅探各 App 格式
- A-07 三主题共用语义 Token 层（primary/surface/radius/…），
  分挂 Material3 / Miuix / Lumen 渲染树，切换不重建数据层
- A-08 CI：temurin JDK17 + Gradle wrapper；assembleRelease 用
  secrets keystore，缺省降级 debug（推仓即出包）
- A-09 工程目录 /root/workspace/forgeauth/；单 app 模块 + core
  算法子模块（便于 JVM 单测）
- A-10 设置持久化 DataStore(Preferences)
- A-11 版本号 v1.0.0 (versionCode 1)；README 中英双语
- A-12 仓库开源许可证：默认 MIT（用户未指定；不想要可去）

## 4 假设与开放项（证伪即重确认）
- O-01 ~~Supabase~~ **已作废（C-06）**：v1 只定义 SyncProvider
  接口+空实现；EMAS 方案见 §9 C-06/C-08
- O-02 助记词恢复采用 BIP39 词表包裹主密钥；有更简方案先请示
- O-03 小众算法 = RFC 4226 截断 + 7/8 位变体 + MD5 模板
- O-04 keystore 由用户推仓前自建配 secrets；否则首包 debug 签名
- O-05 第 7 轮重复提问的合并裁决（D-17 双轨 / D-19 六步）已随
  摘要「通过」一并确认
- O-06 许可证默认 MIT（A-12），用户可随时替换

## 5 数据与规则
账户表 Account：
- label 文本 必填
- issuer 文本 可选（默认空）
- secret Base32 必填（手输自动大写去空格）
- type 枚举 TOTP|HOTP|STEAM|TEMPLATE 必填
- algorithm SHA1|SHA256|SHA512 默认 SHA1（STEAM 固定 SHA1）
- digits 5–8 默认 6（STEAM 固定 5，C-14 修订，原误记 7）
- period 10–120s 默认 30
- counter HOTP 用，步进按钮 +1
- templateCfg type=TEMPLATE 必填（kind: url|text|md5 + pattern）
- icon emoji / color 色值，可选，默认按 label 首字符哈希
- groupId / pinned / sortOrder / perAccountLock 可选
- usageStats copyCount, lastUsedAt（自动记录）
- deletedAt 软删非空 → 回收站，30 天后自动清空
规则：
- PIN 失败 5 次起冷却 30s 指数递增；10 次后仅提供重置
- 重置双轨（D-17）：默认抹除全部数据（二次确认+输入 DELETE）；
  开启助记词后可用 12 词恢复主密钥
- 伪装库：真 PIN→真库；假 PIN→伪装视图（仅展示标记为
  decoyVisible 的账目，无则显示空状态）；两库间无视觉差异提示
- 剪贴板自毁：复制后 N 秒清空（N 可设 30/60/120/关）
- 防截屏 FLAG_SECURE 全局开（可在设置关闭，关时警告）
- 备份导出走系统 SAF（ACTION_CREATE_DOCUMENT），无存储权限
- 错误态：非法 Base32/URI/周期 → 行内红字 + 不提交
- 空状态：插画位 +「添加第一个账户」+ FAB

## 6 架构与集成
- 形态：Android 单工程；app 模块 + core 模块（纯 Kotlin 算法，
  JVM 单测）；.github/workflows/build.yml
- 包结构（自决 A-09 细化）：
  core/otp（Totp/Hotp/Steam/Template）、core/crypto、core/backup
  data/（vaultfile, keystore, datastore）
  domain/（vault, decoy, clipboard, usage）
  ui/theme（tokens, material, miuix, lumen）
  ui/screens（lock, wizard, home, add, group, settings, recycle）
  integration/（widget, tile, shortcuts, share-receiver）
- 依赖清单：compose-bom, navigation-compose, datastore, biometric,
  glance, kotlinx-serialization-json, zxing-android-embedded,
  top.yukonga.miuix.kmp:miuix-ui:0.9.4 + miuix-preference
  （Apache-2.0，已核实 Maven Central 活跃维护；Miuix 要求
  Kotlin 2.4.x + JetBrains Compose 1.12.x，版本目录已对齐）
- 外部服务：无（v1 零网络，Manifest 不声明 INTERNET）
- CI：push/tag → setup-java17 → gradlew assembleRelease →
  产物 Actions artifact +（tag 时）Release 附件

## 7 UI 锁定状态
- 当前状态：**原型已确认 v1**（用户 2026-12-03 回复「可以，按这个做 +
  采纳 C-01」强确认）。原型：prototype-v1.html（Lumen 为默认皮肤基准）
- 标注数值清单（原型必须落数、实现必须回扣）：
  - FAB 56×56px；触控目标 ≥44×44px；主屏行高 64px
  - 组头 48px；码数字体 32px 等宽；issuer 14px；搜索栏高 48px
  - 间距 4px 基数（内边距 12/16）；卡片圆角 8px；对话框 16px
  - 字阶 12/14/16/20/24/32；倒计时环 20px 直径、线宽 2px
  - 生物按钮 44px；磁贴文案「锁定保险库」；Widget 单码卡 160×80px
- 主题预览基准：
  - Material：M3 标准（primary #6750A4 亮 / #D0BCFF 暗）
  - Miuix(HyperOS)：大圆角 squircle 卡片、分组设置，keyColor #3482FF
  - Lumen 自研：深炭蓝 #0C1116 底 / 卡片 #161D26、薄荷光 #34E0C8
    主强调、靛蓝辉光 #6C8CFF 次强调、渐变呼吸倒计时、轻玻璃拟态
    （亮模式：雾白底 + 同色系深调强调）
- 状态矩阵（原型必含）：默认 / 空状态 / loading / 错误(非法输入)
  / 锁定页 / 伪装库视图

## 8 验收判据 + 开发顺序
判据（每行 1 条，可勾验）：
- [ ] Actions 在干净仓库 push 后产出可安装 APK（debug 兜底）
- [ ] RFC 6238/4226 官方测试向量在 core 单测全绿
- [ ] 迁移码/各开源备份导入导出互操作自测通过
- [ ] 三主题即时切换、亮暗双模、Lumen 动效全开
- [ ] 双 PIN 路由、助记词恢复、重置抹除逐条可验
- [ ] 防截屏/剪贴板自毁/逐账目锁/冷却惩罚实测生效
- [ ] zh/en 双语完整、无硬编码文案
开发顺序（自决 A-xx 细化，如不同意请指出）：
① 脚手架（Gradle/CI/模块划分）→ ② core 算法+单测 →
③ 数据层（加密文件/Keystore/备份）→ ④ 主题引擎三渲染树 →
⑤ 锁屏+安全 → ⑥ 主屏+添加+管理 → ⑦ 导入导出 →
⑧ Widget/磁贴/捷径 → ⑨ 设置+向导+关于 → ⑩ 双语+边缘态打磨
（单任务 ≤1/3 天）

## 9 变更记录
- C-14（2026-12-04，forge-ui 偏离备案 b 裁决）：STEAM 显示码位数
  **修订为 5 位**——真实 Steam Guard 是 5 字符 base64 字母表
  （23456789BCDFGHJKLMNPQRSTVWXY）；spec §5「STEAM 固定 7 位」系我
  第 3 轮提问时的错误前提，core 实现（STEAM_CODE_LEN=5）为准，UI
  打码/显示位数同步 5。
- C-13（2026-12-04，用户「就让它升级」裁决）：**工具链统一升级
  替代降级凑配**——run4 失败（AGP 8.11.1/SDK36 无法容纳 miuix
  0.9.4→compose 1.12.0 传递的 SDK37/AGP9.1 依赖线）后改路线：
  AGP 9.x + compileSdk 37 + Gradle 对应线 + Kotlin 按需跟版；
  miuix 0.9.4 / compose 1.12.0 保持。**minSdk 29（Android 10+）
  不变**——compileSdk 只影响编译期 API 可见性，与可安装设备范围
  无关（已向用户澄清）。执行：build-doctor，push→CI 迭代验证。
- C-11（2026-12-03，用户「还是还原成 supabase 吧」+裁决「彻底去 EMAS」）：
  **EMAS 全线撤除**（C-06~C-10 作废）：删 cloudfunctions/、EmasInit、
  sophix/feedback 依赖与仓库行、-dontoptimize、EMAS 教程。
  **热修复能力随之取消**（用户知情裁决）。保留仍有效的：INTERNET
  权限（云功能需要）、设置→云服务入口形态。
- C-12（随 C-11，用户裁决）：**云能力 = Supabase**（项目
  qlvulemjogplsipihuxz）：① 邮箱注册/登录=Supabase Auth 邮件 OTP
  （SMTP 接用户已有 DirectMail，控制台配置零代码）；② 账本同步=
  PostgREST 表 vaults（RLS 绑定 auth.uid，**上传 DEK 端到端密文**，
  服务端零明文，延续 C-03 红线）；③ 反馈=表 feedbacks（Dashboard
  查看）。凭据：anon key 经 BuildConfig secrets 或设置页运行时填
  写；service_role 永不进客户端/仓库。MPServerless 云函数全部移除。
- C-10（2026-12-03，lead 裁决 C-09 待决点）：D-27 修订——反馈
  **不受云同步开关门控**，网关地址就绪即可提交（同步开关只管
  账本上/下行）；EMAS 反馈 SDK 不再列入计划。部署增量：云函数
  环境变量 `MAIL_TO` + 控制台建 `feedbacks` 集合（见教程 §3.2/3.4）。
- C-09（2026-12-03，lead 落地 forge-cloud 验收）：**Sophix hotfix
  3.4.2 启用**（仅 maven.aliyun.com 仓库有，settings 已加；proguard
  -dontoptimize 随之启用，D-21 体积优先可接受）；**feedback SDK
  永久缓接**——其 AAR 自动 merge RECORD_AUDIO/CAMERA 等 4 权限违背
  D-22，反馈改走云函数 `sendFeedback`（同 DirectMail 通道，匿名可用）；
  VaultDI 调用形态统一属性化、NoopSyncProvider 去重；关于页/README
  零网络文案改为「核心离线+云可控」。D-22 修订：声明权限
  =8+INTERNET=9 项，全懒申请原则不变。
- C-06（2026-12-03，用户指示「删掉 supabase 接入 emas」）：**Supabase
  方案废弃**（O-01 作废）。云同步/邮箱认证改用 **EMAS Serverless**
  （云函数 auth + 云数据库 users/vaults 集合）+ **DirectMail** 发
  验证码；账本上云必须**端到端加密**（上传的就是 vault 密文，
  服务端零明文）。凭据 JSON 不入库、CI secrets 注入。配置教程：
  docs/EMAS-云服务配置教程.md。
- C-07（随 C-06，用户选「混合策略」）：Manifest **新增 INTERNET
  权限**——v1「零网络」承诺修订为「核心验证全离线；EMAS 运维
  服务（热修复）默认开，云同步/反馈=设置页开关默认关」。关于页
  与 README 的零网络文案同步改写（隐私声明必须准确）。
- C-08（随 C-06，用户「只接免费档，现阶段」）：新增决策
  **D-24** 邮箱验证码注册/登录（15min 有效、60s 限频）；
  **D-25** 账本云端加密备份/多设备恢复（手动触发 + 登录后可自动
  拉取，冲突以 updatedAt 新者+提示）；**D-26** Sophix 热修复集成
  （基线=tag 构建产物）；**D-27** EMAS 移动用户反馈入口（默认关）。
- C-04（2026-12-03，lead 验收 forge-data 偏离时放行）：SettingsStore
  增 `biometricEnabled`、`wizardDone` 两键（D-11/D-19 的必然项）；
  manifest 补 `android.app.shortcuts` meta-data 指向
  forge_shortcuts.xml（无此项长按捷径不生效，属遗漏修复）；
  strings 增剪贴板守护/Widget 5 条 zh 占位（en 由 ui 补齐）。
- C-05（2026-12-03，**待用户复核**）：Widget 倒计时环 → 线性进度条。
  原因：Glance 对 Canvas/arc 绘制支持受限；影响面：仅主屏 Widget
  小卡视觉（App 内列表的 20px 环不变，仍按原型）。交付验收时向
  用户确认，不静默。
- C-03（2026-12-03，lead 裁决留痕，forge-data 发现冲突触发）：
  **密钥信封方案**——DEK 软件密钥加密 vault.json；两份包裹副本
  W-ks（Android Keystore，硬件绑定，日常路径）与 W-mn（可选：
  BIP39 助记词 entropy→PBKDF2→KEK 软件包裹，恢复路径）。解决
  「Keystore 不可导出 ⇎ 助记词可恢复」互斥：不开启助记词时行为
  等同纯硬件方案；开启后 DEK 明文短暂驻留内存（既定代价，设置页
  附警告）。契约单一真源：core/…/Contracts.kt。同批：BIP39 采用
  **标准英文词表**（MIT 许可 + SHA256 校验位容错）；Widget 显示
  模式改为用户设置 widgetMode=PLAIN(默认)/MASKED（兑现 D-12 不
  进 App 看码）；Widget 刷新 = 点击 + 解锁后主动更新（无
  WorkManager，注释说明）。
- C-01（2026-12-03，用户「可以，按这个做 + 采纳 C-01」确认）：
  伪装库内进入设置时自动切换为**精简设置页**——移除「隐藏库/双 PIN
  路由」「回收站」「助记词/重置」等暴露第二库存在的条目，其余设置
  可用。实现位置：ui/screens/settings，路由参数 decoyMode=true。
- C-02（2026-12-03，lead 自决留痕）：A-01 存储由 Room(SQLite) 改为
  加密 JSON 单文件（理由见 A-01；业务行为无变化，schema 版本号保留，
  被质疑可回退 Room 方案）。
- 原型歧义取值（用户确认原型时一并放行）：卡片圆角=语义令牌 8px +
  主题皮肤系数（Material 8 / Lumen 14 / Miuix 20）；§7 未给数元素
  按 ≥44 触控 + 4px 倍数自取（顶栏 56、键盘键 72、插画位 96、
  段控件 36/热区 44、取景框 180、主题预览高 64）；动效档加「关」。
