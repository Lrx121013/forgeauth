# Supabase 云服务配置教程 · ForgeAuth
> 目标效果（用户 2026-12-03 C-11/C-12 裁决）：EMAS 全线撤除（含热修复），云能力 = **Supabase**——
> ①邮箱 OTP 注册/登录（邮件走你已有的 DirectMail SMTP）②账本端到端加密备份（PostgREST `vaults` 表）
> ③意见反馈（`feedbacks` 表，Dashboard 查看）。全程免费档够用。
> 红线：`vaults.v1` 永远是手机 Keystore 信封密文原文，Supabase 零明文；
> **service_role 密钥永不进客户端/仓库**；anon/publishable key 按设计公开（RLS 兜底），可入库。
> 项目：**qlvulemjogplsipihuxz** · URL `https://qlvulemjogplsipihuxz.supabase.co`

## 1. 项目确认
1. supabase.com → 你的项目 `qlvulemjogplsipihuxz`（已建）。状态 paused 的话点恢复。
2. 之后所有操作都在该项目的 Dashboard 里做（§2 Auth、§3 SQL、§4 Keys）。

## 2. Auth：邮箱 OTP 登录 + DirectMail 发信
1. **开启 Email Provider**：Authentication → Sign In / Providers → Email = Enabled
   （OTP/魔术链接模式，默认开）。**Convert existing email logins… 可关**；
   「Confirm email」开着也没关系——OTP 验证本身即确认，App 流统一走验证码。
2. **接 DirectMail SMTP**（你已在 EMAS 时代配好域名与发信地址，教程旧 §2 的 DNS 记录继续有效）：
   Authentication → URL Configuration / SMTP settings → Enable SMTP：
   - Host `smtpdm.aliyun.com` · Port `465` · Secure = SSL/TLS
   - Username = 发信地址（如 `no-reply@mail.你的域名`）· Password = 对应 SMTP 密码
   - Sender email = 同一发信地址（DirectMail 要求「登录邮箱」类型即可）
3. 验证：Authentication → Users → 无用户时直接在 App 走一次「发验证码」，
   收到邮件=成。发不出先看 §2.2 的 SMTP 三项（DirectMail 控制台有退信原因）。
4. （可选）Rate Limits 保持默认：GoTrue 对同邮箱发码自带限频，App 端另有 60s 倒计时双保险。

## 3. 建云表（SQL Editor 一键）
1. Dashboard → **SQL Editor** → New query → 粘贴仓库 **`supabase/schema.sql`** 全文 → Run。
2. 内容（幂等，可重复执行）：
   - `vaults(uid text primary key, v1 text not null, updated_at bigint)` —— 每账号一行，
     uid = auth.uid()；v1 = base64 信封密文；updated_at 供 D-25「新者胜」裁决。
   - `feedbacks(id uuid pk, content text not null, category text, created_at timestamptz)`。
   - RLS：`forge_vaults_own_rw`（仅 authenticated，用/校 `auth.uid()::text = uid`）；
     `forge_feedbacks_insert_any`（anon+authenticated 可插，**无任何读策略**）。
3. 验证：执行文件尾部注释里的两条 select 确认可见性；或 App 云屏「检测连通」
   ——建表前报「云表未创建」（实测 404 PGRST205），建表后 ✓。
4. 用户/会话表**不用建**（auth schema 托管）。

## 4. 拿 anon key（App 默认值已内置，这里仅核对/换项目时用）
1. Dashboard → **Settings → API Keys** → `anon public`（新格式 `sb_publishable_…`）：
   当前项目值 = `sb_publishable_MASGVfYyyGMa0rEBi1G1pg_Zy5BeJjM`
   （publishable 即设计为公开：一切访问受 RLS 约束；**service_role 别复制、别外传、别入库**）。
2. App 内置默认 = 上面 URL+key（`data/cloud/SupabaseConfig.kt` 常量）。设置→云服务
   「连接配置」留空即用默认；换项目时在此填新 URL/key（运行时覆盖，存本机）。
3. CI（可选，自编译换 key 时）：仓库 secrets `SUPABASE_URL` / `SUPABASE_ANON_KEY` 目前
   **未接入构建**（默认值已够发版）；若将来要换项目常量，lead 在 build.gradle.kts
   加 buildConfigField 即可，anon key 属公开值，入 git 也安全。

## 5. App 端使用（设置 → 云服务，默认关）
1. 打开「启用云同步」→「检测连通」应显示 链路✓云表✓。
2. 「登录 / 注册」→ 输邮箱 → 收 6 位码 → 验证（未注册自动建号，无密码流）。
3. 「上传」= 当前账本 DEK 密文 UPSERT 到 vaults；「下载」= 取云端最新行解密落盘，
   云端较旧会弹确认（D-25 新者胜+提示）；「登录后自动拉取」默认开（只拉不推）。
4. 「意见反馈」不受开关门控（C-10 裁决）：分类+内容（≤4KB）直接写 feedbacks，可匿名。
5. 会话：access token 约 1h 自动刷新（refresh 轮换），长期不用约 7 天过期后重新收码。

## 6. 安全与恢复语义（验收可查）
- **端到端**：上传前后 Supabase 只见 base64 密文（v1=iv||ct||tag，DEK AES-GCM）；
  表权限=本人行（RLS `auth.uid()::text=uid`），你自己 Dashboard 也只能见密文。
- **换设备/重装**：云端密文用**本机 Keystore 绑定的 DEK** 加密（C-03 信封）。新设备须先
  用**助记词恢复**主密钥（恢复的是同一把 DEK），再「下载」才能解开；未开启助记词时
  云备份仅对本机有效（等同异地容灾副本）。解密失败会被识别并提示（DEK_MISMATCH）。
- 会话 token 存本机私有 DataStore（`forge_cloud_prefs`）：泄漏面=已 root 拔库场景，
  此时本机 vault 密文同样在手，不新增本质风险。
- 反馈表**无读策略**：任何密钥都读不到，只有你能在 Dashboard（service_role）看。

## 7. 免费额度提醒（你选的「只接免费档」）
- Supabase 免费档：数据库 500MB、Auth MAU 5 万、邮件 4000 封/月（自带 SMTP）——
  本项目走 DirectMail 发信则邮件量算 DirectMail 额度（2 万/月一次性+每日 2000）。
- 项目 7 天无活动会 paused（免费档特性）：重新打开 Dashboard 恢复即可，数据不丢。
- 用量：Dashboard → Reports 每周扫一眼。

## 8. 代码侧映射（成员收口，Lrx 不用动）
- 认证：`data/cloud/GoTrueAuth.kt`（`/auth/v1/otp` → `/auth/v1/verify` → refresh → logout）
- 传输/错误：`data/cloud/SupabaseHttp.kt`（纯 HttpURLConnection，零新增依赖；
  401 Invalid API key=KEY_BAD、404 PGRST205=TABLE_MISSING 等实测形状映射可读文案）
- 同步：`data/cloud/SupabaseSyncProvider.kt`（`/rest/v1/vaults?on_conflict=uid` UPSERT /
  GET 最新行；v1=信封密文原文，C-03 红线）+ `CloudPrefs`/`SupabaseConfig`/`CloudDI`
- UI：`ui/screens/cloud/*`（Routes.CLOUD；错误降级文案 `strings_cloud.xml` zh/en）
- EMAS 残留：全仓库 grep `emas|sophix|mpserverless`=0（docs 历史裁决行除外）；热修复能力随 C-11 取消。
