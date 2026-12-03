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

## 2. DirectMail 邮件推送（发验证码）
1. 控制台搜「邮件推送 DirectMail」→ 开通（免费额度：2 万封/月一次性 + 每日限 2000 封，验证码场景绰绰有余）。
2. **发信域名**：DirectMail 控制台 → 域名管理 → 添加域名（建议子域，如 `mail.你的域名`）→ 按页面提示到你的 DNS 服务商添加 3 类记录（MX、TXT/SPF、CNAME 校验）→ 点「确认配置」→ 状态变「已验证」。
3. **发信地址**：账号管理 → 添加发信地址（如 `no-reply@mail.你的域名`），类型选「触发邮件」，SMTP 密码勾选「生成 SMTP 密码」并保存。
4. 把 SMTP 账号信息配为 Serverless 云函数环境变量（见 §3.4），**不要**放进 App 或 GitHub。

## 3. EMAS Serverless（云函数 + 云数据库 = 你说的“这个数据库”）
1. EMAS 控制台 → Serverless → **新建云环境**（免费开发者版；记下环境 ID）。
2. 数据库 → 创建集合：`users`（字段 email/passHash/salt/createdAt）与 `vaults`（字段 uid/v1（密文 base64）/updatedAt）。权限都设「仅云函数可访问」。
3. 云函数 → 新建函数 `auth`，粘贴仓库 `cloudfunctions/auth/index.js`（本仓库自带，逻辑：
   - `register(email, code)` / `login(email, code)`：校验邮箱验证码 → 返回会话 token；
   - `sendCode(email)`：经 SMTP(directmail) 发 6 位验证码，60s 限频、15min 有效；
   - `putVault/getVault`：凭 token 读写 `vaults`，服务端只见密文。
   依赖 `nodemailer` 在函数包内一起上传（仓库给 zip 说明）。
4. 云函数「环境变量」里配 `SMTP_HOST=smtpdm.aliyun.com SMTP_USER=发信地址 SMTP_PASS=SMTP密码`。
5. 云函数 → **HTTP 触发**（或「云网关」开通 API 访问）→ 得到公网地址 `https://xxx.cn-xxx.EMSserverless…/api`。
6. **App 端**：设置 → 云服务（默认关）→ 打开开关 → 填上面这个网关地址 → 即可用邮箱注册/登录，账本自动端到端加密同步（加密在手机上完成，阿里云只见密文）。

## 4. 免费额度提醒（你选的「只接免费档」）
- Serverless 开发者版：150 万次调用/月免费；DirectMail 新用户免费额度；热修复基础版免费。
- 用量监控：阿里云控制台「费用中心 → 我的试用/账单」每两周看一次，超额会短信提醒。

## 5. 待办回填给 App 侧（Lrx 不用操作，代码侧由成员完成）
- [x] gitignore EMAS json；CI 注入步骤（见 workflow）
- [ ] Maven 坐标核实 + SDK 依赖（forge-cloud）
- [ ] EmaasSyncProvider 实现 core.SyncProvider + 认证模块（forge-cloud）
- [ ] 设置页「云服务」开关区（forge-cloud 新文件，lead 接导航）
