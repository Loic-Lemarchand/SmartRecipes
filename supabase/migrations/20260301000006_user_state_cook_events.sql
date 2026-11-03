-- 20260301000006_user_state_cook_events.sql
-- États personnels et historique de cuisson (design §4.3, §4.5). RLS activée ici.
-- La cascade de soft delete des recettes est posée ici : toutes les tables enfants existent.

create table public.user_recipe_state (
  id                     uuid primary key,   -- DeterministicIds.userRecipeState(owner_id, recipe_id)
  owner_id               uuid not null default auth.uid() references auth.users(id) on delete cascade,
  recipe_id              uuid not null references public.recipes(id) on delete cascade,
  is_favorite            boolean not null default false,
  last_cooked_at         timestamptz,
  personal_rating        smallint check (personal_rating between 1 and 5),
  personal_notes         text check (char_length(personal_notes) <= 10000),
  cooking_active         boolean not null default false,          -- EX-47 / EX-76 « recette en cours »
  cooking_step           int check (cooking_step >= 0),
  cooking_servings       int check (cooking_servings between 1 and 100),
  checked_ingredient_ids uuid[] not null default '{}',
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp(),
  unique (owner_id, recipe_id)
);
create trigger user_recipe_state_sync before insert or update on public.user_recipe_state
  for each row execute function public.tg_sync_columns();
create index user_recipe_state_owner_synced_idx on public.user_recipe_state (owner_id, synced_at, id);
create index user_recipe_state_active_idx on public.user_recipe_state (owner_id, updated_at desc)
  where cooking_active and deleted_at is null;

create table public.cook_events (           -- historique « réalisée le… » (EX-25), ajout seul
  id         uuid primary key,
  owner_id   uuid not null default auth.uid() references auth.users(id) on delete cascade,
  recipe_id  uuid not null references public.recipes(id) on delete cascade,
  cooked_at  timestamptz not null,
  device     text not null check (device in ('PHONE','WEAR')),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger cook_events_sync before insert or update on public.cook_events
  for each row execute function public.tg_sync_columns();
create index cook_events_owner_synced_idx on public.cook_events (owner_id, synced_at, id);
create index cook_events_recipe_idx on public.cook_events (recipe_id, cooked_at desc) where deleted_at is null;

-- cooked_count : maintenu par le serveur (insert = +1, soft delete = −1), sans toucher updated_at.
create or replace function public.tg_cook_events_count() returns trigger
language plpgsql security definer set search_path = '' as $$
declare v_delta int := 0;
begin
  if tg_op = 'INSERT' and new.deleted_at is null then v_delta := 1;
  elsif tg_op = 'UPDATE' and old.deleted_at is null and new.deleted_at is not null then v_delta := -1;
  elsif tg_op = 'UPDATE' and old.deleted_at is not null and new.deleted_at is null then v_delta := 1;
  end if;
  if v_delta <> 0 then
    perform set_config('smartrecipes.server_write', 'on', true);
    update public.recipes set cooked_count = greatest(0, cooked_count + v_delta)
     where id = new.recipe_id and owner_id = new.owner_id;
    perform set_config('smartrecipes.server_write', 'off', true);
  end if;
  return null;
end $$;
create trigger cook_events_count after insert or update on public.cook_events
  for each row execute function public.tg_cook_events_count();

-- Cascade de soft delete d'une recette vers ses enfants (défense serveur, §4.5).
create or replace function public.tg_recipes_soft_delete_cascade() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if new.deleted_at is not null and old.deleted_at is null then
    update public.ingredients        set deleted_at = new.deleted_at, updated_at = new.updated_at
     where recipe_id = new.id and deleted_at is null and updated_at < new.updated_at;
    update public.steps              set deleted_at = new.deleted_at, updated_at = new.updated_at
     where recipe_id = new.id and deleted_at is null and updated_at < new.updated_at;
    update public.collection_recipes set deleted_at = new.deleted_at, updated_at = new.updated_at
     where recipe_id = new.id and deleted_at is null and updated_at < new.updated_at;
    update public.user_recipe_state  set deleted_at = new.deleted_at, updated_at = new.updated_at
     where recipe_id = new.id and deleted_at is null and updated_at < new.updated_at;
  end if;
  return null;
end $$;
create trigger recipes_soft_delete_cascade after update of deleted_at on public.recipes
  for each row execute function public.tg_recipes_soft_delete_cascade();

alter table public.user_recipe_state enable row level security;
alter table public.cook_events       enable row level security;
