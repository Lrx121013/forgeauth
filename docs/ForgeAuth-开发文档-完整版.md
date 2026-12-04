# ForgeAuth · 开发文档（完整版 v2.0）
> 生成时间：2026-12-04 ｜ 作者署名：**Lrxstudio · Lrx** ｜ 许可证：MIT
> 本文档是**自包含**的重建规格：另一个 AI 程序/工程师按此文档可从零生成
> 功能一致、可直接通过 CI 出包的 ForgeAuth Android 应用。
> 所有版本号与 API 事实均为真机 CI（GitHub Actions run11 全绿）验证过的值，
> 不要凭记忆改动；§13「踩坑清单」是本项目最大的价值所在，务必逐条遵守。

---

## 1. 产品定义

**ForgeAuth** 是一款功能拉满的 Android 动态验证码器（Authenticator），
核心定位：**账目生成完全离线、数据端到端自持、可选 Supabase 云服务**。

### 1.1 必须支持（v1.0 全量交付，不切 MVP）
- 码制：TOTP（RFC 6238）、HOTP（RFC 4226）、Steam Guard、自定义模板码（URL / 纯文本 / MD5）、RFC 4226 截断变体
- 导入：otpauth:// 扫码与手输、Google Authenticator 迁移码（otpauth-migration://offline，含 XOR "migration" 混淆）、Aegis / andOTP / 2FAS / FreeOTP 备份、URI 批量列表
- 导出：加密备份文件、明文 JSON（带警告）、otpauth URI 批量
- 安全：应用锁（PIN + 生物识别）、防截屏/录屏、剪贴板自毁、**双 PIN 伪装库**、逐账目二次锁、失败冷却反爆破、重置抹除、BIP39 助记词恢复（可选开启）
- 管理：搜索 / 分组 / 置顶 / 拖拽排序 / 账目图标 emoji+颜色 / 倒计时环 / 使用统计（复制次数、最后使用）/ 多选批量 / 回收站软删 30 天
- 集成：主屏 Glance Widget、下拉快捷磁贴、桌面长按捷径、otpauth:// VIEW + SEND text/plain 接收
- 界面：三套可切换主题（Material3 / HyperOS 风 Miuix / 自研 Lumen 柔光科技风），各含亮暗双模式，自定义强调色，简体中文 + 英文双语

### 1.2 明确不做
- Wear OS、可分享主题包（均延后）
- 热修复 SDK、推送 SDK（EMAS 方案已废弃；曾因反馈 SDK 自动携带录音/相机权限违背隐私承诺而否决）
- 任何遥测/埋点/广告

### 1.3 隐私承诺（必须写进关于页）
「核心验证完全离线；云同步/反馈为可选 Supabase 服务（默认关，见设置→云服务）。
账本上云内容为本机加密后的密文，服务器零明文。」

---

## 2. 构建矩阵（CI 实测通过的钉版，禁止凭记忆改）

| 项 | 值 | 依据 |
|---|---|---|
| AGP | **9.5.3** | Maven 存在 9.5.3 稳定版（9.6.0 仅 alpha） |
| Gradle | **9.6.0** | AGP 9.5 官方兼容表最低值 |
| JDK | 17（temurin） | AGP 9.5 最低 JDK 17 |
| compileSdk / targetSdk / minSdk | **37 / 36 / 29** | 见 §13-1/§13-2；minSdk 29 = Android 10+，compileSdk 不影响安装范围 |
| Kotlin | **2.4.20** | miuix 0.9.4 要求 Kotlin 2.4.x |
| Compose | **org.jetbrains.compose 1.12.0**（JB 总线）+ org.jetbrains.kotlin.plugin.compose 2.4.20 | 与 miuix 对齐 |
| ⚠️ kotlin.android 插件 | **不要声明** | AGP 9.0+ 内置 Kotlin 支持，显式声明 `org.jetbrains.kotlin.android` 会**直接构建失败** |
| Miuix | `top.yukonga.miuix.kmp:miuix-ui:0.9.4` + `miuix-preference:0.9.4` | Apache-2.0；**0.9.0~0.9.4 全部要求 compileSdk 37**（AAR metadata 实测） |
| Glance | `androidx.glance:glance-appwidget:1.1.1` | API 限制见 §13-5 |
| zxing | `com.journeyapps:zxing-android-embedded:4.3.0` | 无 GMS 依赖；4.3.0 无 setDesiredBeamWidth |
| biometric | `androidx.biometric:biometric:1.1.0` | 要求宿主 Activity 为 **FragmentActivity** |
| datastore | `androidx.datastore:datastore-preferences:1.1.1` | 多实例同名会崩 |
| serialization | kotlinx-serialization-json 1.8.1 + coroutines-core 1.10.2 | 领域模型 @Serializable |
| JUnit | junit-jupiter 5.10.2（core 模块 JVM 测试） | useJUnitPlatform() |
| 仓库 | google()、mavenCentral() | EMAS 的 aliyun 仓库行已移除 |
| **R8** | **minify=false / shrinkResources=false** | §13-3 闪退教训；D-21 体积不设上限 |

### 2.1 模块划分
```
forgeauth/
├─ core/          纯 Kotlin JVM 模块（算法/加密/备份格式）——CI 先跑 :core:test 全绿再 :app
├─ app/           Android 应用模块（Compose）
├─ supabase/schema.sql   云表 + RLS（幂等脚本，见 §9）
├─ cloudfunctions/       【不要创建】历史遗留目录，云方案已改 Supabase 纯 REST
└─ .github/workflows/build.yml
```

### 2.2 app 源码结构（照此建包）
```
com.lrxstudio.forgeauth/
├─ ForgeApplication.kt        onCreate: CrashReporter.install → VaultDI.init → AppBridge.attach → CloudDI.init（顺序固定）
├─ MainActivity.kt            FragmentActivity；深链/SEND/otpauth 解析；FLAG_SECURE；setContent{ ForgeAppTheme { ForgeNavHost } }
├─ core 契约（core 模块内）    Model.kt + Contracts.kt（见 §6/§7）
├─ data/
│   ├─ AndroidKeystoreProvider.kt   实现 core.KeyProvider（StrongBox 优先，失败回落）
│   ├─ VaultFileStore.kt            VaultRepository：vault.json(DEK 密文)+vault.key(信封)，tmp+ATOMIC_MOVE 原子写，StateFlow 快照
│   ├─ SettingsStore.kt             DataStore 类型安全（键表见 §5.3）
│   ├─ PinLock.kt                   LockPolicy：双 PIN PBKDF2 + 冷却持久化 + 助记词恢复委派
│   ├─ SafBackupGateway.kt          BackupBridge：SAF Uri↔bytes，编解码转调 core.Backup，本地优先合并
│   └─ VaultDI.kt                   组合根（属性式：repo/settings/lock/gateway/keyProvider，未 init 抛 IllegalStateException）
├─ data/cloud/
│   ├─ SupabaseConfig.kt  CloudPrefs.kt  SupabaseHttp.kt  GoTrueAuth.kt  SupabaseSyncProvider.kt  CloudDI.kt
├─ integration/
│   ├─ GlobalLock.kt  ClipboardGuardService.kt  ForgeTileService.kt  ForgeWidget(+Provider).kt  ShortcutHandler.kt  Dlp.kt  CrashReporter.kt
└─ ui/
    ├─ theme/      Tokens.kt  ForgeAppTheme.kt  ForgeComponents.kt  LumenSkin.kt   ← §8 语义令牌层
    ├─ state/      AppBridge.kt  DataSettingsBridge.kt  CodeEngine.kt  ForgeViewModel.kt  SettingsStore.kt(接口)
    ├─ nav/        ForgeNavHost.kt
    └─ screens/    lock/ wizard/ home/(+AccountRow) add/ settings/(+SettingsFilter) recycle/ stats/ cloud/(+CloudAuthSheet)
```

---

## 3. 数据模型（core 模块，全部 @Serializable）

```kotlin
enum class OtpType { TOTP, HOTP, STEAM, TEMPLATE }
enum class OtpAlgorithm { SHA1, SHA256, SHA512 }
enum class TemplateKind { URL, TEXT, MD5 }

data class TemplateConfig(kind: TemplateKind, pattern: String = "{code}",
                          md5Input: String = "{secret}{code}", outLength: Int = 6)

data class OtpAccount(
    val id: String,                 // UUID
    val label: String,              // 必填
    val issuer: String = "",
    val secret: String,             // Base32（STEAM 同）
    val type: OtpType = OtpType.TOTP,
    val algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,  // STEAM 固定 SHA1
    val digits: Int = 6,            // 5–8；STEAM 固定 5（C-14）
    val period: Int = 30,           // 10–120s
    val counter: Long = 0,          // HOTP
    val icon: String = "🔑",        // 默认按 label 首字符哈希
    val color: String = "",
    val groupId: String = "",
    val pinned: Boolean = false,
    val sortOrder: Int = 0,
    val requireUnlock: Boolean = false,   // 逐账目锁
    val decoyVisible: Boolean = false,    // 伪装库可见
    val template: TemplateConfig? = null,
    val copyCount: Int = 0, val lastUsedAt: Long = 0, val createdAt: Long = 0,
    val deletedAt: Long = 0,        // 非空→回收站；30 天后清理
)
data class VaultGroup(val id: String, val name: String, val order: Int = 0)
data class VaultData(val schema: Int = 1, val accounts: List<OtpAccount> = emptyList(),
                     val groups: List<VaultGroup> = emptyList(), val updatedAt: Long = 0)
```

接口契约（core）：`VaultRepository { load/save/observe }`、
`BackupBridge { exportVault/importVault/exportOtpauthUris/detectFormat }`、
`LockPolicy { verifyPin/recordFailure/cooldownRemainingMs/isResetAllowed/recoverWithMnemonic }`、
`SyncProvider { push/pull }`（空实现 Noop + 实装 Supabase）、
`KeyProvider { getOrCreateMasterKey/deleteMasterKey/wrap/unwrap }`。

---

## 4. 核心算法（core 模块，含必须逐位通过的官方向量）

### 4.1 TOTP（RFC 6238）
HMAC(SHA1|SHA256|SHA512, key=Base32解码(secret), msg=8字节大端 counter=floor(T/period))
→ 动态截断（低 4 位偏移取 4 字节 &0x7FFFFFFF）→ mod 10^digits → 左补零。
**官方向量（seed=ASCII "12345678901234567890"，8 位）：**
| T(秒) | SHA1 | SHA256* | SHA512* |
|---|---|---|---|
| 59 | 94287082 | 46119246 | 90693936 |
| 1111111109 | 07081804 | 68084774 | 25091201 |
| 1111111111 | 14050471 | 67062674 | 99943326 |
| 1234567890 | 89005924 | 91819424 | 93441116 |
| 2000000000 | 69279037 | 90698825 | 38618901 |
| 20000000000 | 65353130 | 77737706 | 47863826 |
（*SHA256 seed="12345678901234567890123456789012"，SHA512 seed 加长 64B，RFC 原文）

### 4.2 HOTP（RFC 4226）
**官方向量 counter 0..9**：755224, 287082, 359152, 969429, 338314, 254676, 287922, 162583, 399871, 520489。

### 4.3 Steam Guard
TOTP 输入 → **4 字节**截断值 → 反复 `%20` 取字符，字母表
`"23456789BCDFGHJKMNPQRTVWXY"`（20 字符），输出 **5 位**，原样显示不分组。

### 4.4 模板码
- URL/TEXT：pattern 替换 `{code}`（真 TOTP 码）`{otp}` `{time}` `{label}` `{counter}` → 输出文本（URL 模式即生成可打开链接，App 内"打开"按钮走浏览器 Intent）
- MD5：md5Input 模板先替换再取 MD5 hex，截 outLength 位
- digits 对 STEAM 忽略（恒 5）；HOTP 恒用账户 counter，UI 提供 +1 步进

### 4.5 Base32（RFC 4648）
宽松解码：忽略空格/制表/换行/连字符/padding，大小写不敏感；
非法字符抛 IllegalArgumentException（消息含字符与位置）；残组长度 ∉{0,2,4,5,7} 报错；
**decode("")=空数组**（与 encode 对称，业务层 OtpUri 拦空 secret）。

### 4.6 otpauth URI
`otpauth://totp|hotp|steam/Label?secret=&issuer=&algorithm=&digits=&period=&counter=`
双向（percent 编解码自实现）；label 里 "Issuer:name" 前缀优先 issuer 参数。

### 4.7 Google 迁移码
otpauth-migration://offline?data=base64(protobuf)：顶层 field1=entry；
entry{1:issuer,2:label,3:secret,4:算法枚举{1:SHA1,2:SHA256,3:SHA512},5:digits,6:period枚举,7:类型{1:TOTP,2:HOTP},8:counter}；
`data` 若整体 XOR 9 字节密钥 `"migration"` 需先还原（尝试明文失败再 XOR）。手写 varint 解析器，**不引 protobuf 库**。

---

## 5. 安全与数据架构

### 5.1 密钥信封（核心设计，解决"Keystore 不可导出 ⇎ 助记词可恢复"互斥）
```
DEK  = 随机 32B（软件密钥，永不离开设备，明文只短暂驻内存、用完 fill(0)）
vault.json = AES-256-GCM(DEK, VaultData JSON)          // iv(12)||ct||tag
vault.key  = 明文 JSON 信封 { v, wKs, wMn? }
  wKs = AES-GCM(Keystore 主密钥, DEK)   ← AndroidKeyStore 不可导出密钥 wrap，StrongBox 优先失败回落
  wMn = AES-GCM(KEK, DEK)               ← 可选：助记词恢复副本
  KEK = PBKDF2-HMAC-SHA256(entropy, salt="forgeauth-mnemonic-v1", 600_000 迭代, 32B)
日常解锁：读 vault.key → Keystore unwrap → DEK → 解 vault.json
助记词恢复：12 词 → BIP39(标准英文词表+SHA256 校验位) → entropy → KEK → 解 wMn → DEK
  → 解密库 → 用新设备 Keystore 重包 wKs 写回
关闭助记词 = 删除 wMn；此后 Keystore 丢失 = 数据不可恢复（设置页必须警告此语义）
```

### 5.2 PIN / 锁定 / 伪装库规则
- 真 PIN 与假 PIN 各自 PBKDF2(600k, 16B salt)，存独立 DataStore `forge_pin`
- `verifyPin` 必须 **withContext(Dispatchers.Default)**（600k 迭代在主线程 = ANR）
- 失败计数**同步落盘**（防杀进程绕过）；5 次起冷却 30s×2ⁿ，10 次后仅重置入口
- 同一锁屏：真 PIN→真库；假 PIN→伪装库视图；两视图间**零露馅差异**
- 伪装库内进入设置 = 精简页（隐藏「隐藏库/双PIN」「回收站」「助记词/重置」条目——过滤逻辑单列 SettingsFilter，页面禁止散落 if）
- 全局锁标记 GlobalLock（内存 StateFlow + 独立 DataStore `forge_lock`，冷启动也锁）；磁贴/捷径/App 退后台均可触发
- 生物识别：BiometricPrompt（需 FragmentActivity）；逐账目 requireUnlock 的账目复制/显形前单独生物验证
- 防截屏：FLAG_SECURE 全局，设置可关（关闭时弹警告）
- 剪贴板自毁：复制码后 N 秒清空（30/60/120/关），specialUse 前台服务（API 34+ 传类型，33 以下不传）

### 5.3 设置键（DataStore Preferences，全部类型安全 Flow+setter）
themeKind(MATERIAL|MUIX|LUMEN)、darkMode(system|light|dark)、accent(6 色板)、
animLevel(on|low|high|off)、maskCodes(默认 true)、revealOnTap、autoCopy、
clipboardTimeout、flagSecureEnabled、pinMode(reset|mnemonic)、decoyEnabled、
realPin/fakePin 哈希（独立 store）、perAccountLockDefault、langOverride(""=跟随系统)、
widgetMode(PLAIN 默认|MASKED)、biometricEnabled、wizardDone、
云：projectUrl/anonKey/accessToken/refreshToken/tokenExp/cloudEnabled/lastSyncAt
（云键独立 DataStore `forge_cloud_prefs`，与设置隔离）

---

## 6. 备份格式（BackupBridge）

- 自有格式：`{magic:"forgeauth-backup", schema, kdf:"pbkdf2", salt, iv, data(base64 AES-GCM(PBKDF2(口令,600k)))}`；口令为空=明文 JSON 数组（UI 先警告）
- `detectFormat` 嗅探：forgeauth|aegis|andotp|2fas|freeotp|google-restore|uri-list|**unknown**
  （迁移码二进制首字节：明文 0x0A 或 XOR 后 0x67=(0x0A^'m')；**两态都要认**）
- 导入合并：按 id 或 label(忽略大小写) 判重，重复保留本地、新条目 sortOrder 续排；只返回合并结果由调用方落盘
- 导出走 SAF（ACTION_CREATE_DOCUMENT / OPEN_DOCUMENT），不申请存储权限

---

## 7. UI 规格

### 7.1 语义令牌（三主题共用，切换不重建数据层）
数值（全部落数，禁止"合适/舒适"）：
FAB 56×56；触控目标 ≥44；主屏行高 64；组头 48；搜索栏 48；码字 32px 等宽（ui-monospace）；
issuer 14px；间距 4px 基数（内边距 12/16）；卡片圆角=令牌 8px×皮肤系数（Material 8 / Lumen 14 / Miuix 20）；
对话框圆角 16；字阶 12/14/16/20/24/32；倒计时环直径 20/线宽 2；生物按钮 44；
顶栏 56；键盘数字键 72×72；空状态插画位 96×96；段控件高 36（外层热区 ≥44）；Widget 单码卡 160×80dp；磁贴标题「锁定保险库」。

### 7.2 三主题
| 主题 | 基准 | 要点 |
|---|---|---|
| Material | M3 标准 | primary #6750A4 亮 / #D0BCFF 暗，tonal 表面 |
| HyperOS | Miuix 0.9.4 | squircle 大圆角、分组设置列表、keyColor #3482FF，亮 #FFFFFF / 暗 #1C1C1E |
| **Lumen（自研，默认）** | 手写 Compose 皮肤 | 深炭蓝 #0C1116 底 / 卡片 #161D26；薄荷光 #34E0C8 主强调；靛蓝辉光 #6C8CFF 次强调；码区渐变辉光；**倒计时环呼吸动画**（强 1.6s/开 3.2s/弱 6.4s/关）；按压光晕反馈；亮模式=雾白底+同色系深调 |

Miuix 接线注意：0.9.4 稳定构造只有 `MiuixTheme(colors = lightColorScheme()/darkColorScheme())`；
强调色覆盖由组件层语义 token 绘制承担，别指望改库内色板。

### 7.3 屏幕与状态矩阵（每屏都要实现 6 态：默认/空/loading/错误/锁定/伪装）
1. **锁屏**：数字键盘、生物按钮、失败计数与冷却文案（"失败 5 次后冷却 30s"）、双 PIN 路由
2. **向导 6 步**：语言 → PIN → 生物 → 主题 → 导入 → 伪装库引导；可回退
3. **主屏**：搜索栏+分组（默认展开当天/首组）、账目行（emoji｜label+issuer｜码 32px+环 20px）、
   点行=显形/复制（按设置）、长按=多选条（删除/移组/加锁/导出）、FAB 点按=扫码、长按=手输/导入、回收站入口
4. **添加**：扫码（zxing CaptureActivity 全屏）+ 表单（label/secret/类型/位数/周期/高级：算法+图标颜色；TEMPLATE 显示模板编辑器）；非法 Base32/URI **行内红字不提交**；粘贴 otpauth 自动识别
5. **设置**：主题卡×3 即时切换+亮暗三段+6 色强调色+动效档；语言；安全组（PIN/生物/逐账目默认锁/剪贴板时限/防截屏开关含警告/伪装库双 PIN+decoyVisible 勾选/助记词开启出词+模式切换）；备份组（加密导出/明文导出/导入/URI 批量/→云服务入口）；关于（ForgeAuth vX，**Lrxstudio · Lrx**，MIT，离线声明）
6. **回收站**：30 天倒计时列表、恢复/彻底删除
7. **统计**：copyCount/lastUsed 排序视图
8. **云服务**：见 §9

### 7.4 i18n
默认 values/ 简体中文，values-en/ 英文；全部文案 stringResource，**代码内零硬编码文案**；
key 数需 zh/en 对齐（app_name translatable=false 除外）。

---

## 8. 系统集成实现约束（Android 侧）

- **Widget（Glance 1.1.1）**：
  - ⚠️ glance 1.1.1 **没有 Arrangement 类**（任何包）；Row/Column 只有 `verticalAlignment/horizontalAlignment: Alignment.*`
  - ⚠️ 无 `weight(Float)`；RowScope 唯一权重是 **`GlanceModifier.defaultWeight()`**（二值均分）
  - ⚠️ `Text` 无 `textAlign` 参数 → 用 `TextStyle(textAlign = ...)`
  - ⚠️ 刷新：顶层扩展 `GlanceAppWidget.updateAll(context)`（不是 GlanceAppWidgetManager.updateAppWidget）；周期刷新不可行（updatePeriodMillis 最低 15min）→ 点击刷新 + App 解锁后主动 updateAll
  - 锁定态**无条件打码**（任何 widgetMode）；卡片宽取 `getAppWidgetSizes(id)`（suspend，可能返空→按 160dp 兜底）
- **磁贴（QS Tile）**：点击→GlobalLock.lock()+拉起锁屏（startActivityAndCollapse PendingIntent 版；个别 ROM 拉不起 Activity 属正常，锁仍生效）
- **捷径**：res/xml/forge_shortcuts.xml 静态 3 项（扫码/搜索/锁定）→ MainActivity 必须声明 `<meta-data android:name="android.app.shortcuts" android:resource="@xml/forge_shortcuts"/>`（漏了长按永不显示——曾踩过）
- **剪贴板自毁**：前台服务 specialUse；Manifest 需 FOREGROUND_SERVICE + FOREGROUND_SERVICE_SPECIAL_USE；33+ 通知渠道低优先级
- **深链/接收**：MainActivity intent-filter：SEND text/plain、VIEW scheme=otpauth；解析后预填添加页
- **CrashReporter**：Thread.setDefaultUncaughtExceptionHandler 写 getExternalFilesDir(crash)/ + 高优先级通知（仅本地，不联网）——装在 Application.onCreate 第一行

---

## 9. Supabase 云能力（可选模块，默认关）

项目 ref（当前用户实例）：`qlvulemjogplsipihuxz`，URL `https://qlvulemjogplsipihuxz.supabase.co`。
**零 SDK 依赖**：纯 HttpURLConnection REST（GoTrue + PostgREST），不引 supabase-kt。

### 9.1 表结构 + RLS（完整 SQL 见仓库 supabase/schema.sql，幂等）
- `vaults(uid text PK = auth.uid()::text, v1 text NOT NULL, updated_at bigint)`；RLS：仅 authenticated，`(auth.uid()::text)=uid` 读写；**无 anon 策略**
- `feedbacks(id uuid PK, content text, category text, created_at timestamptz)`；RLS：仅 `for insert to anon, authenticated with check(true)`，**不建 select**（开发者经 Dashboard 看）

### 9.2 认证流（GoTrue）
- 发码 `POST /auth/v1/otp {email}`；验证 `POST /auth/v1/verify {type:"email", token_string}`→ access/refresh token（存本地）；刷新 `POST /auth/v1/token?grant_type=refresh_token`；登出 `POST /auth/v1/logout`
- 请求头必带 `apikey: <publishable/anon key>`；401→refresh 一次重试
- 发信通道在 Supabase 控制台 Authentication→SMTP 配置（例：smtpdm.aliyun.com:465），App 端零发信代码
- 限频/有效期用 Supabase 内置 Rate Limits 控制台配置

### 9.3 同步（端到端红线）
- push：UPSERT `POST /rest/v1/vaults?on_conflict=uid`（Prefer: resolution=merge-duplicated）——**v1 = vault.json 密文原文 base64**（DEK AES-GCM），服务器永不见明文/DEK
- pull：GET v1 → base64 解码 → **本机 DEK** 解密（跨设备需先助记词恢复得到同一把 DEK）→ 冲突：updatedAt 新者+确认弹窗（手动下载遇旧=弹 force 确认；自动拉取仅云端更新时落盘）
- 反馈：`POST /rest/v1/feedbacks`（category 稳定键 bug/idea/other，content ≤4KB 预检）
- 未配置 key/网关：云模块整体惰性禁用（入口可进、按钮置灰、指向教程）
- **service_role key 绝不出现在客户端/仓库**

---

## 10. Manifest 权限（共 9 项，全部运行时懒申请）

CAMERA / USE_BIOMETRIC / POST_NOTIFICATIONS / VIBRATE /
FOREGROUND_SERVICE / FOREGROUND_SERVICE_SPECIAL_USE / REQUEST_INSTALL_PACKAGES /
INTERNET（仅云模块使用；核心验证不触发任何网络）——
`allowBackup=false` + dataExtractionRules 排除全部数据。
⚠️ 不申请：存储（SAF 不需要）、精确闹钟、任何位置。**引入任何 SDK 前先解 AAR 看它 merge 的权限**（EMAS feedback SDK 因自动带录音/相机被否决）。

---

## 11. CI/CD（.github/workflows/build.yml）

```yaml
on: workflow_dispatch, push: branches [main] + tags v*
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      checkout → setup-java(temurin 17) → gradle/actions/setup-gradle(gradle-version 9.6.0)
      → gradle :core:test --no-daemon            # 必须全绿
      → keystore 准备：secrets.KEYSTORE_BASE64 存在则还原+写 keystore.properties，否则 debug 兜底
      → gradle :app:assembleRelease --no-daemon
      → upload-artifact(ForgeAuth-release)
      → tag 构建时 softprops/action-gh-release 附 APK（可加 debug 包双产物）
```
仓库 public + Actions 免费额度即够；keystore 可选。
**本机（无 Android SDK 环境）只允许跑 `:core:test --configure-on-demand`**（app 配置会卡 SDK location）。

---

## 12. 测试门槛（core，JUnit5，CI 强制）

- §4.1/§4.2 官方向量逐位断言；Steam 字母表+5 位锁定断言
- Base32 往返/非法字符/padding/残组矩阵；BIP39 标准向量（12×"abandon"+"about"↔全零熵）+篡改单词→null（校验位）
- otpauth 21 参数组合往返；迁移码自造 protobuf 二进制（XOR 开/关）往返；Aegis/andOTP/2FAS fixture 解析
- AES-GCM/PBKDF2 往返；备份 encode/decode 口令正误两路

---

## 13. ⚠️ 踩坑清单（全部真实付出过代价，逐条遵守）

1. **compileSdk vs minSdk**：miuix 0.9.x 全系 AAR metadata 要求 compileSdk **37**；compileSdk 只是编译期 API 字典，minSdk 29 决定安装范围——别为"兼容 Android 10"去降 compileSdk。
2. **AGP 9 内置 Kotlin**：显式声明 `org.jetbrains.kotlin.android` = 构建直接失败；`kotlin { compilerOptions { jvmTarget } }` 仍可用。core（纯 JVM 模块）仍显式用 `org.jetbrains.kotlin.jvm`，不受此限。
3. **R8 全模式启动闪退（ContentProvider 阶段死，比 Application 更早）**：症状=debug 能装、release 秒退、零通知零日志（诊断钩子来不及装）。keep androidx.startup/profileinstaller 未必能修干净——**本项目最终方案：minify=false**（D-21 体积无上限），keep 规则保留仅作防线。
4. **BiometricPrompt 要求 FragmentActivity**：ComponentActivity 真机构造即崩——**这是纯 CI 编译发现不了的运行时炸弹**，必须按此写。
5. **Glance 1.1.1 API 与 Compose 直觉完全不同**：无 Arrangement、无 weight(Float)（只有 defaultWeight）、Text 无 textAlign、刷新走 updateAll 顶层扩展。凭记忆写必错，**先解 sources.jar 再写**。
6. **DataStore**：同名多实例直接崩；`edit{}` lambda 里对类字段无 smart cast——先落非空局部变量再双写。
7. **Kotlin 类型推断**：字面量 2166136261 > Int.MAX 会把 var 推成 Long 连锁报错（要 `2166136261L.toInt()`）；`var x by mutableStateOf` 需要同时 import getValue+setValue；launcher lambda 引用后声明的 var = forward reference 编译错。
8. **combine 只支持 5 个 Flow**，8 参写法不存在（要么嵌套要么用数据类快照流）。
9. **zxing 4.3.0 无 setDesiredBeamWidth**（IntentIntegrator 上不存在该 API）。
10. **凭据纪律**：任何密钥（Supabase PAT、GitHub token、EMAS RSA、SMTP 密码）不进仓库/CI 日志；anon/publishable key 可入 BuildConfig 默认值；用户贴进聊天的 token 用后即删并提醒轮换。
11. **迁移码首字节两态**：明文 0x0A / XOR "migration" 后 0x67，detect 都要认。
12. **`decode("")==空数组` 的对称性**是故意的，空值校验放业务层（OtpUri），别在 Base32 里改。
13. **盲构建策略**：写完全部→推 CI→按 `e:` 行号清单逐轮回炉；Kotlin 编译器每轮只报第一批错误属正常，别慌。

---

## 14. 版本与命名

- 包名/applicationId：`com.lrxstudio.forgeauth`；应用名 **ForgeAuth**
- 首发 versionName 1.0.0 / versionCode 1（当前迭代到 1.0.3-stable / 4）
- About 页、README、仓库简介均署名 **Lrxstudio · Lrx**
- LICENSE：MIT

## 15. 交付验收清单（重建成品须逐条自检）
- [ ] `:core:test` 全绿（含 §12 全部向量）
- [ ] CI 产出可安装 APK（Android 10+ 真机可打开——**必须真机实测，编译通过≠能跑**）
- [ ] 三主题×亮暗即时切换；Lumen 呼吸动效；§7.1 尺寸抽查
- [ ] 双 PIN 伪装路由 + 精简设置页（C-01）
- [ ] 助记词导出→清数据→恢复全链路；重置抹除双确认
- [ ] TOTP 与 Aegis/Google Authenticator 同秒逐位一致（实机对照）
- [ ] Google 迁移码/Aegis/andOTP/2FAS 各导入 1 个真实备份成功
- [ ] 防截屏、剪贴板按时限清零、Widget 锁定态打码、磁贴锁定
- [ ] Supabase：注册 OTP→登录→上传→另一设备助记词恢复→拉取→密文核对（Dashboard 里 v1 字段是 base64 密文）
- [ ] zh/en 全量无缺失、无硬编码

（完）
