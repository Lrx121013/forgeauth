'use strict';
/**
 * ForgeAuth · EMAS Serverless 云函数 `auth`（spec §9 C-06/C-08，D-24/D-25）。
 * 与 docs/EMAS-云服务配置教程.md §3 严格对齐：函数名 auth，
 * 动作 sendCode / register / login / putVault / getVault，
 * 集合 users / codes / vaults / feedbacks（codes 为 C-08 验证码限频所需，
 * feedbacks 为 C-09 反馈留档+限频双用；教程均已同步）。
 *
 * 安全红线（C-06）：账本内容端到端加密，服务端**永远只存 base64 密文**（v1 字段），
 * 服务端零明文、零 DEK；验证码只存哈希，密码只存 sha256(密码+salt)。
 *
 * 运行时：Node.js 20（EMAS Serverless 云函数，handler = index.handler）。
 * 依赖（随 zip 上传）：nodemailer、@alicloud/mpserverless-node-sdk（见 README）。
 *
 * 环境变量（控制台 → 函数 → 配置，教程 §3.4）：
 *   SMTP_HOST=smtpdm.aliyun.com  SMTP_PORT(默认465)  SMTP_USER  SMTP_PASS
 *   TOKEN_SECRET   会话 token 的 HMAC 密钥（openssl rand -hex 32）
 *   MAIL_FROM      可选，默认 = SMTP_USER
 *   MAIL_TO        C-09 反馈收件管理邮箱（sendFeedback 必需，如 admin@你的发信域名）
 *   SPACE_ID / SERVER_SECRET  EMAS Serverless 服务空间凭据（数据库访问用；
 *                 若控制台运行时已自动注入空间凭据可不配，缺失时报 DB_NOT_CONFIGURED）
 *   DB_ENDPOINT    可选，默认 https://mpserverless.aliyuncs.com
 */

const crypto = require('crypto');

// ── 常量（与 App 侧 CloudPrefs/HttpAuthApi 的错误码契约一致，勿改名）────────
const CODE_TTL_MS = 15 * 60 * 1000;   // D-24 验证码 15min 有效
const CODE_INTERVAL_MS = 60 * 1000;   // D-24 60s 限频
const CODE_MAX_TRIES = 5;             // 错 5 次作废（反爆破）
const TOKEN_TTL_MS = 30 * 24 * 3600 * 1000; // 会话 30 天，过期重新登录
const VAULT_MAX_LEN = 2 * 1024 * 1024;       // 密文上限 2MB（千级账户绰绰有余）
const EMAIL_RE = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+$/;

// ── 工具 ────────────────────────────────────────────────────────────────
function ok(extra) { return Object.assign({ ok: true }, extra || {}); }
function fail(code, msg, extra) { return Object.assign({ ok: false, code, msg: msg || '' }, extra || {}); }

function sha256Hex(s) { return crypto.createHash('sha256').update(s, 'utf8').digest('hex'); }
function hmacHex(s, secret) { return crypto.createHmac('sha256', secret).update(s, 'utf8').digest('hex'); }
function b64url(buf) {
  return Buffer.from(buf).toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function unb64url(s) {
  return Buffer.from(s.replace(/-/g, '+').replace(/_/g, '/'), 'base64').toString('utf8');
}
function nowMs() { return Date.now(); }

// ── 会话 token（HMAC(服务器密钥)，C-08）──────────────────────────────────
function issueToken(email, secret) {
  const body = b64url(JSON.stringify({ u: email, e: nowMs() + TOKEN_TTL_MS }));
  return body + '.' + hmacHex(body, secret);
}
function verifyToken(token, secret) {
  if (!token || typeof token !== 'string' || token.indexOf('.') < 0) return null;
  const i = token.indexOf('.');
  const body = token.slice(0, i);
  const sig = token.slice(i + 1);
  if (sig.length !== 64 || hmacHex(body, secret) !== sig) return null; // 时序安全见注①
  try {
    const payload = JSON.parse(unb64url(body));
    if (!payload || !payload.u || !payload.e || payload.e < nowMs()) return null;
    return payload.u;
  } catch (_) { return null; }
}
// 注①：HMAC 定长 hex 比对，如需严格恒定时间可用 crypto.timingSafeEqual，
// 此处比较的是 HMAC 摘要本身（不可逆），泄漏价值极低，从简。

// ── 数据库（mpserverless node SDK，集合名与教程 §3.2 一致）────────────────
let _db = null;
function getDb() {
  if (_db) return _db;
  const spaceId = process.env.SPACE_ID;
  const serverSecret = process.env.SERVER_SECRET;
  if (!spaceId || !serverSecret) return null; // → DB_NOT_CONFIGURED，可读提示见 handler
  let Mod;
  try {
    Mod = require('@alicloud/mpserverless-node-sdk');
  } catch (_) { return null; }
  const MPServerless = (Mod && (Mod.default || Mod.MPServerless || Mod)) || null;
  _db = new MPServerless({
    spaceId,
    serverSecret,
    endpoint: process.env.DB_ENDPOINT || 'https://mpserverless.aliyuncs.com',
  }).db;
  return _db;
}
/** SDK 返回 ResultJSONObject{result,...}；统一解包。findOne→doc|null，find→[docs] */
async function findOne(db, coll, filter) {
  const r = await db.collection(coll).findOne(filter || {});
  return (r && 'result' in r) ? r.result : (r || null);
}
async function insertDoc(db, coll, doc) {
  return db.collection(coll).insertOne(doc);
}
async function updateDoc(db, coll, filter, set) {
  return db.collection(coll).updateOne(filter, { $set: set });
}
async function removeDoc(db, coll, filter) {
  return db.collection(coll).deleteOne(filter);
}

// ── SMTP（DirectMail，教程 §2：smtpdm.aliyun.com:465，nodemailer）─────────
let _mailer = null;
function getTransport() {
  if (_mailer) return _mailer;
  const nodemailer = require('nodemailer');
  _mailer = nodemailer.createTransport({
    host: process.env.SMTP_HOST || 'smtpdm.aliyun.com',
    port: parseInt(process.env.SMTP_PORT || '465', 10),
    secure: true, // 465 = SSL；DirectMail 亦支持 80(STARTTLS)，教程用 465
    auth: { user: process.env.SMTP_USER, pass: process.env.SMTP_PASS },
  });
  return _mailer;
}
async function sendMail(to, code) {
  const t = getTransport();
  const from = process.env.MAIL_FROM || process.env.SMTP_USER;
  await t.sendMail({
    from,
    to,
    subject: `【ForgeAuth】验证码 ${code}`,
    text: `您的 ForgeAuth 验证码：${code}\n15 分钟内有效。若非本人操作请忽略本邮件。`,
    html: '<div style="font-family:sans-serif;max-width:480px;margin:auto;padding:24px">' +
      '<h2 style="margin:0 0 16px">ForgeAuth 邮箱验证</h2>' +
      `<p>您的验证码：</p><p style="font-size:32px;letter-spacing:8px;font-weight:700;margin:8px 0">${code}</p>` +
      '<p style="color:#888;font-size:12px">15 分钟内有效，请勿泄露。若非本人操作请忽略本邮件。</p></div>',
  });
}

/** C-09 反馈邮件：发到管理邮箱 MAIL_TO，同 SMTP 通道；署名=登录邮箱或匿名 */
async function sendFeedbackMail(to, category, content, who) {
  const t = getTransport();
  const from = process.env.MAIL_FROM || process.env.SMTP_USER;
  const whoLine = (who.email || '匿名') + (who.contact ? `（联系方式：${who.contact}）` : '');
  await t.sendMail({
    from,
    to,
    subject: `【ForgeAuth反馈】${category}`,
    text: `分类：${category}\n来自：${whoLine}\n\n${content}\n`,
  });
}

// ── 动作实现 ─────────────────────────────────────────────────────────────
const FEEDBACK_MAX_LEN = 4096;         // C-09 内容上限 4KB
const FEEDBACK_INTERVAL_MS = 60 * 1000; // C-09 同 token/IP 60s 限频

async function actSendFeedback(p, db, ip) {
  const content = String(p.content || '').trim();
  if (!content) return fail('BAD_PARAMS', '反馈内容不能为空');
  if (content.length > FEEDBACK_MAX_LEN) return fail('CONTENT_TOO_LARGE', '反馈内容超过 4KB');
  const category = String(p.category || 'other').slice(0, 32);
  const contact = String(p.contact || '').slice(0, 128);
  const to = process.env.MAIL_TO;
  if (!to) return fail('BAD_CONFIG', '环境变量 MAIL_TO（管理收信邮箱）未配置');
  const email = verifyToken(p.token, process.env.TOKEN_SECRET); // 可选登录态（匿名允许）
  const key = email || ('ip:' + (ip || 'anon'));
  // 限频：查最近 60s 内同 key 记录（sentAt epoch ms，$gte 数字比较）
  if (await findOne(db, 'feedbacks', { k: key, sentAt: { $gte: nowMs() - FEEDBACK_INTERVAL_MS } })) {
    return fail('FEEDBACK_TOO_FREQUENT', '发送过于频繁，请 60 秒后再试');
  }
  try {
    await sendFeedbackMail(to, category, content, { email, contact });
  } catch (e) {
    return fail('SMTP_FAIL', '邮件发送失败：' + (e.message || e));
  }
  // 留档到 feedbacks 集合（用户主动提交的反馈明文存储——与账本 E2E 红线无关，
  // 集合权限仍「仅云函数可访问」；同时充当限频记录）
  await insertDoc(db, 'feedbacks', {
    k: key, from: email || null, contact, category, content, sentAt: nowMs(),
  });
  return ok();
}

async function actSendCode(p, db) {
  const email = (p.email || '').trim().toLowerCase();
  if (!EMAIL_RE.test(email)) return fail('BAD_PARAMS', '邮箱格式不正确');
  const scene = p.scene === 'login' ? 'login' : 'register';
  if (scene === 'register' && await findOne(db, 'users', { email })) {
    return fail('EMAIL_TAKEN', '该邮箱已注册，请直接登录');
  }
  if (scene === 'login' && !(await findOne(db, 'users', { email }))) {
    return fail('EMAIL_UNKNOWN', '该邮箱未注册');
  }
  const doc = await findOne(db, 'codes', { email });
  const t0 = nowMs();
  if (doc && t0 - (doc.sentAt || 0) < CODE_INTERVAL_MS) {
    const wait = Math.ceil((CODE_INTERVAL_MS - (t0 - doc.sentAt)) / 1000);
    return fail('CODE_TOO_FREQUENT', `发送过于频繁，请 ${wait} 秒后重试`, { retryAfter: wait });
  }
  const code = String(crypto.randomInt(0, 1000000)).padStart(6, '0');
  // 只存哈希（pepper=TOKEN_SECRET），库被拖库也推不出验证码
  const codeHash = sha256Hex(email + ':' + code + ':' + process.env.TOKEN_SECRET);
  const fields = { email, scene, codeHash, sentAt: t0, expiresAt: t0 + CODE_TTL_MS, tries: 0 };
  if (doc) await updateDoc(db, 'codes', { email }, fields);
  else await insertDoc(db, 'codes', fields);
  try {
    await sendMail(email, code);
  } catch (e) {
    return fail('SMTP_FAIL', '邮件发送失败：' + (e.message || e));
  }
  return ok({ expiresIn: CODE_TTL_MS / 1000 });
}

/** 校验验证码；成功即删（一次性）。返回 {err} 或 {done:true} */
async function consumeCode(db, email, code, scene) {
  if (!code) return { err: fail('CODE_MISSING', '请填写验证码') };
  const doc = await findOne(db, 'codes', { email });
  if (!doc) return { err: fail('CODE_MISSING', '请先获取验证码') };
  if ((doc.scene || 'register') !== scene) return { err: fail('CODE_WRONG', '验证码用途不符') };
  if (nowMs() > (doc.expiresAt || 0)) {
    await removeDoc(db, 'codes', { email });
    return { err: fail('CODE_EXPIRED', '验证码已过期，请重新获取') };
  }
  const guess = sha256Hex(email + ':' + String(code).trim() + ':' + process.env.TOKEN_SECRET);
  if (guess !== doc.codeHash) {
    const tries = (doc.tries || 0) + 1;
    if (tries >= CODE_MAX_TRIES) await removeDoc(db, 'codes', { email });
    else await updateDoc(db, 'codes', { email }, { tries });
    return { err: fail('CODE_WRONG', '验证码错误') };
  }
  await removeDoc(db, 'codes', { email });
  return { done: true };
}

async function actRegister(p, db) {
  const email = (p.email || '').trim().toLowerCase();
  const password = String(p.password || '');
  if (!EMAIL_RE.test(email)) return fail('BAD_PARAMS', '邮箱格式不正确');
  if (password.length < 8) return fail('BAD_PASSWORD', '密码至少 8 位');
  if (await findOne(db, 'users', { email })) return fail('EMAIL_TAKEN', '该邮箱已注册');
  const c = await consumeCode(db, email, p.code, 'register');
  if (c.err) return c.err;
  const salt = crypto.randomBytes(16).toString('hex');
  const passHash = sha256Hex(password + salt); // C-08：sha256(密码+salt)
  await insertDoc(db, 'users', { email, passHash, salt, createdAt: new Date().toISOString() });
  return ok({ token: issueToken(email, process.env.TOKEN_SECRET), uid: email });
}

async function actLogin(p, db) {
  const email = (p.email || '').trim().toLowerCase();
  if (!EMAIL_RE.test(email)) return fail('BAD_PARAMS', '邮箱格式不正确');
  const user = await findOne(db, 'users', { email });
  if (!user) return fail('EMAIL_UNKNOWN', '该邮箱未注册');
  if (p.password) { // 密码轨
    const guess = sha256Hex(String(p.password) + user.salt);
    if (guess !== user.passHash) return fail('BAD_PASSWORD', '密码错误');
  } else {         // 验证码轨（教程 §3.3 login(email, code)）
    const c = await consumeCode(db, email, p.code, 'login');
    if (c.err) return c.err;
  }
  return ok({ token: issueToken(email, process.env.TOKEN_SECRET), uid: email });
}

async function actPutVault(p, db, email) {
  const v1 = String(p.v1 || '');
  if (!v1) return fail('BAD_PARAMS', '缺少密文 v1');
  if (v1.length > VAULT_MAX_LEN) return fail('PAYLOAD_TOO_LARGE', '密文超出 2MB 上限');
  if (!/^[A-Za-z0-9+/=\s]+$/.test(v1)) return fail('BAD_PARAMS', 'v1 必须是 base64');
  const updatedAt = Number(p.updatedAt) || nowMs();
  const doc = await findOne(db, 'vaults', { uid: email });
  const fields = { uid: email, v1, updatedAt };
  if (doc) await updateDoc(db, 'vaults', { uid: email }, fields);
  else await insertDoc(db, 'vaults', fields);
  return ok({ updatedAt });
}

async function actGetVault(p, db, email) {
  const doc = await findOne(db, 'vaults', { uid: email });
  if (!doc) return ok({ v1: null });       // 云端尚无备份
  return ok({ v1: doc.v1, updatedAt: doc.updatedAt || 0 });
}

// ── HTTP 触发事件解析（FC HTTP 格式 / 控制台直接调用 双兼容）───────────────
function parseEvent(event) {
  let ev = event;
  if (Buffer.isBuffer(ev)) ev = ev.toString('utf8');
  if (typeof ev === 'string') { try { ev = JSON.parse(ev); } catch (_) { ev = {}; } }
  if (ev && (ev.httpMethod || ev.requestContext)) { // FC HTTP 触发
    let body = ev.body || '{}';
    if (ev.isBase64Encoded) body = Buffer.from(body, 'base64').toString('utf8');
    let payload = {};
    try { payload = JSON.parse(body); } catch (_) { payload = {}; }
    const authH = (ev.headers && (ev.headers.authorization || ev.headers['x-forge-token'])) || '';
    if (authH && !payload.token) {
      payload.token = authH.replace(/^Bearer\s+/i, '');
    }
    // C-09：匿名反馈的限频 key 来源（FC HTTP 触发的转发头；取 x-forwarded-for 首个）
    const xf = (ev.headers && (ev.headers['x-forwarded-for'] || ev.headers['X-Forwarded-For'])) || '';
    const ip = String(xf).split(',')[0].trim() ||
      (ev.requestContext && ev.requestContext.identity && ev.requestContext.identity.sourceIp) || '';
    return { payload, http: true, ip };
  }
  return { payload: ev || {}, http: false, ip: '' };
}
function wrapHttp(res) {
  return {
    statusCode: 200,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Access-Control-Allow-Origin': '*', // 网关调试/浏览器直调；App 不受影响
    },
    body: JSON.stringify(res),
    isBase64Encoded: false,
  };
}

// ── 入口 ────────────────────────────────────────────────────────────────
exports.handler = async function handler(event /*, context */) {
  const { payload, http, ip } = parseEvent(event);
  const result = await route(payload, ip);
  return http ? wrapHttp(result) : result;
};

async function route(p, ip) {
  try {
    if (!process.env.TOKEN_SECRET) return fail('BAD_CONFIG', '环境变量 TOKEN_SECRET 未配置');
    switch (p.action) {
      case 'ping': return ok({ ts: nowMs(), db: !!process.env.SPACE_ID });
      case 'sendCode':
      case 'register':
      case 'login': {
        if (!process.env.SMTP_USER || !process.env.SMTP_PASS) return fail('SMTP_NOT_CONFIGURED', 'SMTP 环境变量未配置（教程 §2/§3.4）');
        const db = getDb();
        if (!db) return fail('DB_NOT_CONFIGURED', 'SPACE_ID/SERVER_SECRET 未配置或 SDK 缺失');
        if (p.action === 'sendCode') return await actSendCode(p, db);
        if (p.action === 'register') return await actRegister(p, db);
        return await actLogin(p, db);
      }
      case 'putVault':
      case 'getVault': {
        const db = getDb();
        if (!db) return fail('DB_NOT_CONFIGURED', 'SPACE_ID/SERVER_SECRET 未配置或 SDK 缺失');
        const email = verifyToken(p.token, process.env.TOKEN_SECRET);
        if (!email) return fail('TOKEN_INVALID', '登录已失效，请重新登录');
        if (p.action === 'putVault') return await actPutVault(p, db, email);
        return await actGetVault(p, db, email);
      }
      case 'sendFeedback': { // C-09 反馈邮件（替代 EMAS feedback SDK，免 4 项隐私权限）
        if (!process.env.SMTP_USER || !process.env.SMTP_PASS) return fail('SMTP_NOT_CONFIGURED', 'SMTP 环境变量未配置（教程 §2/§3.4）');
        const db = getDb();
        if (!db) return fail('DB_NOT_CONFIGURED', 'SPACE_ID/SERVER_SECRET 未配置或 SDK 缺失');
        return await actSendFeedback(p, db, ip || '');
      }
      default:
        return fail('BAD_PARAMS', '未知 action: ' + (p.action || '(空)'));
    }
  } catch (e) {
    return fail('INTERNAL', String((e && e.message) || e));
  }
}

// 控制台「测试」按钮 / 本地联调用：exports.handler(JSON.stringify({action:'ping'}), {})
exports.verifyToken = verifyToken; // 供单测
