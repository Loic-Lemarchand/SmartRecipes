-- 20260301000008_ai_quota.sql
-- Quota d'imports IA par utilisateur et garde-fou global (design §4.3). Tables serveur :
-- jamais synchronisées, RLS activée sans policy (service_role seul).

create table public.ai_import_quota (
  user_id    uuid not null references auth.users(id) on delete cascade,
  day        date not null,                   -- jour UTC
  used_count int  not null default 0 check (used_count >= 0),
  updated_at timestamptz not null default now(),
  primary key (user_id, day)
);

create table public.ai_global_usage (         -- garde-fou du quota gratuit Gemini, tous utilisateurs
  day        date primary key,
  used_count int not null default 0 check (used_count >= 0)
);

alter table public.ai_import_quota enable row level security;
alter table public.ai_global_usage enable row level security;
