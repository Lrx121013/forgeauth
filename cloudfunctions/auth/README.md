# cloudfunctions/auth · EMAS Serverless 云函数

> 对应 docs/EMAS-云服务配置教程.md §3 与 spec §9 C-06/C-08。
> 函数名 **auth**，handler **index.handler**，运行时 **Node.js 20**（可选 18）。
> 红线：`v1` 字段是**手机 DEK 加密后的 base64 密文**，服务端零明文。

## 动作契约（App 侧 HttpAuthApi 按此实现，改名会断联）

| action | 入参 | 成功返回 |
|---|---|---|
| `ping` | — | `{ok,ts,db}`（探活用） |
| `sendCode` | `email, scene("register"/"login")` | `{ok, expiresIn:900}` |
| `register` | `email, code, password` | `{ok, token, uid}` |
| `login` | `email, code` 或 `email, password` | `{ok, token, uid}` |
| `putVault` | `token, v1(base64 密文), updatedAt` | `{ok, updatedAt}` |
| `getVault` | `token` | `{ok, v1, updatedAt}` / `{ok, v1:null}` |
| `sendFeedback` | `token?(匿名可省), category, content(≤4KB), contact?` | `{ok}` |

失败统一 `{ok:false, code, msg}`，code 枚举（App 映射可读文案）：
`BAD_PARAMS / BAD_CONFIG / SMTP_NOT_CONFIGURED / SMTP_FAIL / DB_NOT_CONFIGURED /
EMAIL_TAKEN / EMAIL_UNKNOWN / CODE_MISSING / CODE_WRONG / CODE_EXPIRED /
CODE_TOO_FREQUENT / BAD_PASSWORD / TOKEN_INVALID / PAYLOAD_TOO_LARGE /
FEEDBACK_TOO_FREQUENT / CONTENT_TOO_LARGE / INTERNAL`

C-09 `sendFeedback` 规则：内容 trim 后必填且 ≤4096 字符；限频 = 同登录 token（有效时）
或同客户端 IP（匿名，取 x-forwarded-for）**60 秒 1 条**；SMTP 复用教程 §2 通道，
发到 `MAIL_TO` 管理邮箱；同时在 `feedbacks` 集合留档（用户主动提交内容，明文存储，
与账本 E2E 红线无关；集合权限仍「仅云函数可访问」）。EMAS feedback SDK 因
录音/相机等 4 项隐私权限违背 D-22，已按 C-09 决策永久缓接。

规则（D-24）：验证码 6 位、15min 有效、同邮箱 60s 限频、错 5 次作废、一次性使用；
token = HMAC-SHA256(服务器密钥 TOKEN_SECRET)，30 天过期；密码存储
`passHash=sha256(密码+salt)`（salt 每用户随机 16B）；`users` 集合字段与教程 §3.2 一致。

## 集合（教程 §3.2，权限全部设「仅云函数可访问」）

- `users`：`email / passHash / salt / createdAt`
- `vaults`：`uid / v1 / updatedAt`（uid 即小写邮箱）
- `codes`：`email / scene / codeHash / sentAt / expiresAt / tries` ← **C-08 新增**（限频与验证码存放；
  验证码只存 SHA-256(pepper=TOKEN_SECRET)，不落明文）。教程 §3.2 已同步补写。
- `feedbacks`：`k / from / contact / category / content / sentAt` ← **C-09 新增**（反馈留档 +
  60s 限频记录双用；k=登录邮箱 或 `ip:` 前缀匿名键）。

## 环境变量（控制台 → 函数 auth → 配置 → 环境变量）

| 变量 | 值 | 来源 |
|---|---|---|
| `SMTP_HOST` | `smtpdm.aliyun.com` | 教程 §2.3 |
| `SMTP_USER` | 发信地址（如 no-reply@mail.你的域名） | 教程 §2.3 |
| `SMTP_PASS` | SMTP 密码 | 教程 §2.3 |
| `TOKEN_SECRET` | `openssl rand -hex 32` 输出 | 本函数会话密钥 |
| `MAIL_TO` | 反馈收信管理邮箱（如 admin@你的发信域名） | C-09 sendFeedback 必需 |
| `SPACE_ID` | 服务空间 ID | EMAS 控制台 Serverless → 空间详情 |
| `SERVER_SECRET` | 服务空间「服务端密钥」（含 BEGIN/END 行的 PEM 整段） | 同上 → 密钥管理 |
| `SMTP_PORT` / `DB_ENDPOINT` / `MAIL_FROM` | 可选 | 默认 465 / mpserverless.aliyuncs.com / SMTP_USER |

> `SERVER_SECRET` 是 RSA 私钥（数据面用它做 MD5-RSA 签名，见
> @alicloud/mpserverless-node-sdk 源码 `codec.js#sign`）。**不要**与 SMTP_PASS 混淆。

## 上传方式（二选一）

### A. 控制台 zip（教程 §3.3 路径）
```bash
cd cloudfunctions/auth
npm install --omit=dev          # 国内默认 npmmirror 即可
zip -r ../auth-fn.zip index.js package.json node_modules
```
EMAS 控制台 → Serverless → 云函数 → 新建 `auth` → 上传 `auth-fn.zip` →
handler `index.handler` → 运行环境 Node.js 20 → 保存。

### B. emas-serverless-cli（npm 已核实 v1.0.2）
```bash
npm i -g emas-serverless-cli
cd <工程根>   # 与 .emas.config.json 同级
emas config add default && emas init        # 选空间，functionsDir 指到 cloudfunctions
emas fn deploy auth -r nodejs20 -h index.handler
emas fn update-http-config auth -p /api --enable   # HTTP 触发路径与教程 §3.5 一致
```
部署后 `emas fn invoke auth -d '{"action":"ping"}'` 应回 `{"ok":true,...}`。

## HTTP 触发与 App 对接

1. 云函数 → HTTP 触发（或云网关）→ 得到公网地址（教程 §3.5 的 `…/api`）。
2. App 设置 → 云服务 → 把**完整触发地址**填入「网关地址」（App 直接 POST
   `{"action":"…",…}` JSON，无需拼路径）。
3. 若网关有自定义 Header 鉴权，App 也走 body `token` 字段，函数双兼容
   （Header `Authorization: Bearer <token>` 亦可）。

## 本地无云环境时（离线 CI / 未配置阶段）的 App 降级

- App 端 `HttpAuthApi` 遇不可达/非云函数响应（网关地址为空、DNS 失败、404、
  返回体非 JSON）→ 映射为 `NETWORK / GATEWAY_BAD / RESPONSE_BAD` 内置码，
  UI 显示可读文案并提示「按 docs/EMAS-云服务配置教程.md 配置后重试」；
  云服务开关默认关，**不影响任何离线路径**。
- 函数侧未配环境变量时返回 `SMTP_NOT_CONFIGURED / DB_NOT_CONFIGURED`，
  App 同样映射为教程指引文案，不会崩。

## 安全备忘（验收可查）

- 服务端永不明文：`v1` 为 DEK 密文；验证码存哈希；密码存哈希+盐。
- 建议后续（非本期）：`users.email` 建唯一索引；passHash 升级 scrypt。
- 测试事件样例：`{"action":"sendCode","email":"a@b.com","scene":"register"}`。
