-- 20260301000007_devices.sql
-- Sessions d'appareils liés (montre) et codes de session à usage unique (design §4.3, §4.6).
-- device_sessions est synchronisée (trigger) ; device_link_codes ne l'est pas.

create table public.device_sessions (     -- écrite UNIQUEMENT via register_device_session (§4.6)
  id              uuid primary key default gen_random_uuid(),   -- stable : réutilisée à chaque reconnexion
  owner_id        uuid not null default auth.uid() references auth.users(id) on delete cascade,
  device_id       uuid not null,                      -- InstallationId de la montre
  device_name     text not null check (char_length(device_name) between 1 and 80),
  platform        text not null default 'WEAR_OS' check (platform in ('WEAR_OS')),
  auth_session_id uuid,                               -- claim « session_id » du JWT de la montre
  last_seen_at    timestamptz not null default now(),
  revoked_at      timestamptz,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp(),
  unique (owner_id, device_id)
);
create trigger device_sessions_sync before insert or update on public.device_sessions
  for each row execute function public.tg_sync_columns();
create index device_sessions_owner_synced_idx on public.device_sessions (owner_id, synced_at, id);

create table public.device_link_codes (     -- codes de session appareil (jamais synchronisés)
  id               uuid primary key default gen_random_uuid(),
  user_id          uuid not null references auth.users(id) on delete cascade,
  code_hash        text not null unique check (code_hash ~ '^[0-9a-f]{64}$'),   -- SHA-256, jamais le code
  target_node_id   text check (char_length(target_node_id) <= 64),   -- nœud Data Layer de la montre
  expires_at       timestamptz not null,
  used_at          timestamptz,
  created_at       timestamptz not null default now()
);
create index device_link_codes_user_recent_idx on public.device_link_codes (user_id, created_at desc);

alter table public.device_sessions   enable row level security;
alter table public.device_link_codes enable row level security;
