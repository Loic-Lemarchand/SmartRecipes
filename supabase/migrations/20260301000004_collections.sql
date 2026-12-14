-- 20260301000004_collections.sql
-- Collections et association recette↔collection (design §4.3). RLS activée ici.

create table public.collections (
  id               uuid primary key,
  owner_id         uuid not null default auth.uid() references auth.users(id) on delete cascade,
  name             text not null check (char_length(btrim(name)) between 1 and 60),
  emoji            text check (char_length(emoji) <= 16),
  color            text check (color ~ '^#[0-9A-Fa-f]{6}$'),
  cover_image_path text check (char_length(cover_image_path) <= 512),
  position         double precision not null default 0,             -- réordonnancement par fractions
  smart_filter     jsonb,                                           -- EX-33 : null = collection manuelle
  visibility       text not null default 'PRIVATE' check (visibility in ('PRIVATE','UNLISTED','PUBLIC')),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp(),
  constraint collections_v1_private_only check (visibility = 'PRIVATE')
);
create trigger collections_sync before insert or update on public.collections
  for each row execute function public.tg_sync_columns();
create index collections_owner_synced_idx on public.collections (owner_id, synced_at, id);

create table public.collection_recipes (
  id            uuid primary key,            -- DeterministicIds.collectionRecipe(...) : ré-ajout idempotent
  collection_id uuid not null references public.collections(id) on delete cascade,
  recipe_id     uuid not null references public.recipes(id) on delete cascade,
  owner_id      uuid not null default auth.uid() references auth.users(id) on delete cascade,
  position      double precision not null default 0,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp(),
  unique (collection_id, recipe_id)
);
create trigger collection_recipes_sync before insert or update on public.collection_recipes
  for each row execute function public.tg_sync_columns();
create index collection_recipes_owner_synced_idx on public.collection_recipes (owner_id, synced_at, id);
create index collection_recipes_recipe_idx       on public.collection_recipes (recipe_id);

-- Cascade de soft delete d'une collection vers ses associations (les recettes sont conservées).
create or replace function public.tg_collections_soft_delete_cascade() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if new.deleted_at is not null and old.deleted_at is null then
    update public.collection_recipes set deleted_at = new.deleted_at, updated_at = new.updated_at
     where collection_id = new.id and deleted_at is null and updated_at < new.updated_at;
  end if;
  return null;
end $$;
create trigger collections_soft_delete_cascade after update of deleted_at on public.collections
  for each row execute function public.tg_collections_soft_delete_cascade();

alter table public.collections        enable row level security;
alter table public.collection_recipes enable row level security;
