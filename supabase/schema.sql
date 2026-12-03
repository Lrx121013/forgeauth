-- ============================================================================
-- ForgeAuth · Supabase 云表 + RLS（C-12 核心交付物）
-- 用法：Supabase Dashboard → SQL Editor → 粘贴全部 → Run（教程 §3）。
-- 幂等：重复执行不报错（IF NOT EXISTS / DROP POLICY IF EXISTS）。
-- 用户账号表由 Supabase Auth 托管（auth.users），**不需要**在这里建。
-- 红线：vaults.v1 = 手机 Keystore 信封密文原文（DEK AES-GCM），服务端零明文；
--       所有策略绑 auth.uid()，anon 无法读写 vaults；feedbacks 只进不出。
-- ============================================================================

-- ── 1. vaults：账本端到端密文（每账号一行，UPSERT 覆盖）──────────────────
create table if not exists public.vaults (
  uid        text   primary key,          -- = auth.uid()::text（RLS 绑行键）
  v1         text   not null,             -- base64(iv||ct||tag)，本机 DEK 密文
  updated_at bigint not null default 0    -- 冲突裁决用（D-25 新者胜）
);

alter table public.vaults enable row level security;

drop policy if exists "forge_vaults_own_rw" on public.vaults;
create policy "forge_vaults_own_rw"
  on public.vaults
  for all
  to authenticated
  using ((auth.uid()::text) = uid)
  with check ((auth.uid()::text) = uid);
-- 无 anon 策略 → anon key 读 vaults 恒为空集、写被 RLS 拒（42501/403）。

-- ── 2. feedbacks：意见反馈（匿名可插，不可读；Dashboard 用 service role 查）─
create table if not exists public.feedbacks (
  id         uuid primary key default gen_random_uuid(),
  content    text not null,               -- 客户端 4KB 预检（SupabaseSyncProvider）
  category   text,                        -- 稳定键 bug|idea|other
  created_at timestamptz not null default now()
);

alter table public.feedbacks enable row level security;

drop policy if exists "forge_feedbacks_insert_any" on public.feedbacks;
create policy "forge_feedbacks_insert_any"
  on public.feedbacks
  for insert
  to anon, authenticated
  with check (true);
-- 故意不建 select/update/delete 策略：任何客户端密钥都读不到反馈，
-- 开发者经 Dashboard（service_role）查看。

-- ── 3. 快捷验证（跑完后可逐条试）────────────────────────────────────────
-- select tablename, rowsecurity from pg_tables where schemaname = 'public';
--   → vaults / feedbacks 均 rowsecurity = true
-- select polname from pg_policies where schemaname='public';
--   → forge_vaults_own_rw / forge_feedbacks_insert_any
-- REST 侧（App「检测连通」等价）：GET /rest/v1/vaults?select=updated_at&limit=1
--   建表前 404 PGRST205；建表后 anon → 200 []；带 JWT → 只见自己行。
