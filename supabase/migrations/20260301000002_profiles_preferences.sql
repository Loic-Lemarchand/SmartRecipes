-- 20260301000002_profiles_preferences.sql
-- Profil public minimal et préférences synchronisées (design §4.3). RLS activée ici ; policies
-- en 0013. handle_new_user crée les deux lignes à l'inscription.

create table public.profiles (
  id          uuid primary key references auth.users(id) on delete cascade,
  pseudo      text check (char_length(pseudo) between 3 and 30),
  avatar_url  text check (char_length(avatar_url) <= 1024),
  bio         text check (char_length(bio) <= 500),
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  deleted_at  timestamptz,
  synced_at   timestamptz not null default clock_timestamp()
);
create unique index profiles_pseudo_ci_uq on public.profiles (lower(pseudo)) where pseudo is not null;

create table public.user_preferences (
  id                        uuid primary key,              -- = owner_id
  owner_id                  uuid not null unique references auth.users(id) on delete cascade,
  unit_system               text not null default 'METRIC' check (unit_system in ('METRIC','IMPERIAL')),
  language                  text not null default 'fr' check (language in ('fr','en')),
  default_servings          int  not null default 4 check (default_servings between 1 and 100),
  diet_flags                text[] not null default '{}',
  pantry_staples            text[] not null default '{}' check (cardinality(pantry_staples) <= 200),
  smart_collections_enabled boolean not null default false,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);

-- Création automatique du profil et des préférences à l'inscription.
create or replace function public.handle_new_user() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  insert into public.profiles (id) values (new.id) on conflict do nothing;
  insert into public.user_preferences (id, owner_id) values (new.id, new.id) on conflict do nothing;
  return new;
end $$;
create trigger on_auth_user_created after insert on auth.users
  for each row execute function public.handle_new_user();

-- Horodatages / LWW / curseur.
create trigger profiles_sync before insert or update on public.profiles
  for each row execute function public.tg_sync_columns();
create trigger user_preferences_sync before insert or update on public.user_preferences
  for each row execute function public.tg_sync_columns();

alter table public.profiles         enable row level security;
alter table public.user_preferences enable row level security;

-- Comptes créés avant cette migration : le trigger ne couvre que les nouvelles inscriptions.
-- Sans ces lignes, les PATCH du profil et des préférences ne toucheraient aucune ligne.
insert into public.profiles (id) select id from auth.users on conflict do nothing;
insert into public.user_preferences (id, owner_id) select id, id from auth.users on conflict do nothing;
