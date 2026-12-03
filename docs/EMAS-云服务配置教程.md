# EMAS 云服务配置教程 · ForgeAuth
> 目标效果（用户 2026-12-03 指定）：①邮箱验证码注册/登录（发邮件）②账本加密上云（EMAS 云数据库）③热修复 ④用户反馈。全程只用免费档。
> 凭据红线：`aliyun-emas-services.json` **不入库**（含 RSA 私钥），本地放工程根目录即可（已 gitignore），CI 从 secrets 注入。

## 0. 前置
- 阿里云账号已实名认证；一个你控制的域名（发件用，如 `mail.lrxstudio.com`）。

## 1. EMAS 基础服务（热修复 / 反馈）——你已完成大半
1. 控制台搜「EMAS 移动研发平台」→ 我的应用 → 应已有 `com.lrxstudio.forgeauth`（appKey 335769022）。
2. 「免费开通」开发者版套餐（页面：EMAS → 概览 → 开通）。热修复/反馈/监控在开发者版均为限时免费额度。
3. 把 `aliyun-emas-services.json` 内容存为 GitHub secret（仓库 → Settings → Secrets and variables → Actions → New repository secret）：
   - 名称 `EMAS_SERVICES_JSON_B64`，值 = 你手机上执行
     `base64 -w0 /root/.dsh/attachments/v1/files/52/…/aliyun-emas-services\ \(1\).json` 的输出。
4. 热修复用法：发版后如需免重装修 bug → EMAS 控制台「Hotfix 热修复」→ 上传基线 APK + 补丁 → 发布；App 端 SDK 已自动拉取。
   - App 侧接线在 `integration/EmasInit.kt`（反射调用，SDK 坐标见 §5 说明）；无 §1.3 的 json 时运行时自动跳过，离线包零影响。
5. **移动用户反馈 SDK 已缓接（C-09，2026-12-03 lead 决策）**：feedback AAR 会自动并入
   录音/相机/外置存储等权限，违背 D-22「权限清单封闭」。反馈改走云函数 `sendFeedback`
   （见 §3.3/§3.4，App 设置 → 云服务 → 意见反馈），无需你在控制台开通反馈服务。

## 2. DirectMail 邮件推送（发验证码）
1. 控制台搜「邮件推送 DirectMail」→ 开通（免费额度：2 万封/月一次性 + 每日限 2000 封，验证码场景绰绰有余）。
2. **发信域名**：DirectMail 控制台 → 域名管理 → 添加域名（建议子域，如 `mail.你的域名`）→ 按页面提示到你的 DNS 服务商添加 3 类记录（MX、TXT/SPF、CNAME 校验）→ 点「确认配置」→ 状态变「已验证」。
3. **发信地址**：账号管理 → 添加发信地址（如 `no-reply@mail.你的域名`），类型选「触发邮件」，SMTP 密码勾选「生成 SMTP 密码」并保存。
4. 把 SMTP 账号信息配为 Serverless 云函数环境变量（见 §3.4），**不要**放进 App 或 GitHub。

## 3. EMAS Serverless（云函数 + 云数据库 = 你说的“这个数据库”）
1. EMAS 控制台 → Serverless → **新建云环境**（免费开发者版；记下环境 ID）。
2. 数据库 → 创建集合：
   - `users`（字段 email/passHash/salt/createdAt）
   - `vaults`（字段 uid/v1（密文 base64）/updatedAt；uid 即小写邮箱）
   - `codes`（字段 email/scene/codeHash/sentAt/expiresAt/tries —— C-08 验证码 60s 限频与校验所需，**只存哈希不存明文**）
   - `feedbacks`（字段 k/from/contact/category/content/sentAt —— C-09 反馈留档 + 限频双用）
   权限都设「仅云函数可访问」。
3. 云函数 → 新建函数 `auth`，粘贴仓库 `cloudfunctions/auth/index.js`（本仓库自带；完整部署说明见 `cloudfunctions/auth/README.md`）。逻辑：
   - `sendCode(email, scene)`：经 SMTP(directmail) 发 6 位验证码，60s 限频、15min 有效、错 5 次作废、一次性；
   - `register(email, code, password)`：校验验证码 → `passHash=sha256(密码+salt)` 入库 → 返回会话 token；
   - `login(email, code | password)`：验证码轨 + 密码轨双兼容 → 返回会话 token；
   - `putVault/getVault`：凭 token（HMAC(服务器密钥)，30 天过期）读写 `vaults`，服务端只见密文；
   - `ping`：云屏「检测连通」按钮用；
   - `sendFeedback(category, content≤4KB, contact?, token?)`（C-09）：反馈经同一 SMTP 通道发到
     管理邮箱 `MAIL_TO`；允许匿名；登录态按 token、匿名按客户端 IP 各 60s 限频；同时留档 `feedbacks` 集合。
   依赖 `nodemailer`、`@alicloud/mpserverless-node-sdk` 在函数包内一起上传（README 给 zip/CLI 两种打包方式）。
4. 云函数「环境变量」里配：
   - `SMTP_HOST=smtpdm.aliyun.com` `SMTP_USER=发信地址` `SMTP_PASS=SMTP密码`
   - `TOKEN_SECRET=（openssl rand -hex 32 的输出）`
   - `MAIL_TO=你的管理邮箱（如 admin@mail.你的域名）` —— C-09 反馈收信（sendFeedback 必需）
   - `SPACE_ID=服务空间ID` `SERVER_SECRET=服务空间服务端密钥（PEM 整段）`（Serverless 空间详情 → 密钥管理）
5. 云函数 → **HTTP 触发**（或「云网关」开通 API 访问）→ 得到公网地址 `https://xxx.cn-xxx.EMSserverless…/api`。App 直接对该地址 POST JSON `{"action":"sendCode"|"register"|"login"|"putVault"|"getVault"|"ping", …}`。
6. **App 端**：设置 → 云服务（默认关）→ 打开开关 → 填上面这个网关地址 → 即可用邮箱注册/登录，账本自动端到端加密同步（加密在手机上完成，阿里云只见密文）。
7. **换设备/重装后的云端恢复**：账本密文用本机 Keystore 绑定的 DEK 加密（C-03 信封），新设备需先用**助记词恢复**主密钥，再「下载」才能解开云端密文；未开启助记词时，云备份仅对本机有效（等同异地容灾副本）。

## 4. 免费额度提醒（你选的「只接免费档」）
- Serverless 开发者版：150 万次调用/月免费；DirectMail 新用户免费额度；热修复基础版免费。
- 用量监控：阿里云控制台「费用中心 → 我的试用/账单」每两周看一次，超额会短信提醒。

## 5. 待办回填给 App 侧（Lrx 不用操作，代码侧由成员完成）
- [x] gitignore EMAS json；CI 注入步骤（见 workflow「Restore EMAS services json」，C-07）
- [x] Maven 坐标核实（forge-cloud，2026-12-03，证据见 S-08 汇报）：
  `com.aliyun.ams:alicloud-android-hotfix:3.4.2`（Sophix）、`alicloud-android-feedback:3.5.4`、
  `alicloud-android-httpdns:2.7.0`（本期未接入）——仅 `https://maven.aliyun.com/repository/public` 可解析，
  Maven Central 无此组。启用：settings.gradle.kts 加该仓库 + app/build.gradle.kts 解两行注释（已就位）。
- [x] EmaasSyncProvider 实现 core.SyncProvider + 认证模块（forge-cloud：data/cloud/ + integration/EmasInit.kt）
- [x] 设置页「云服务」开关区（forge-cloud：ui/screens/cloud/CloudScreen.kt + 路由 Routes.CLOUD；入口挂接由 lead 接线）
- [x] C-09（2026-12-03 lead 决策，forge-cloud 落地）：反馈改走云函数 `sendFeedback`
  （§1.5 缓接说明），CloudScreen 内置反馈表单；EMAS feedback SDK 不再启用。
