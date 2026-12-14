-- 20260301000003_recipes_ingredients_steps.sql
-- Cœur du schéma (design §4.3). search_document maintenu par trigger (0009). RLS activée ici.

create table public.recipes (
  id              uuid primary key,
  owner_id        uuid not null default auth.uid() references auth.users(id) on delete cascade,
  visibility      text not null default 'PRIVATE' check (visibility in ('PRIVATE','UNLISTED','PUBLIC')),
  origin          text not null check (origin in ('CREATED','IMPORTED','FORKED')),
  forked_from_id  uuid null references public.recipes(id) on delete set null,
  source_url      text check (char_length(source_url) <= 2048 and source_url ~* '^https?://'),
  source_url_normalized text check (char_length(source_url_normalized) <= 2048),
  source_name     text check (char_length(source_name) <= 200),
  title           text not null check (char_length(btrim(title)) between 1 and 200),
  description     text check (char_length(description) <= 4000),
  servings        int  check (servings between 1 and 100),
  prep_time       int  check (prep_time  between 0 and 10080),   -- minutes
  cook_time       int  check (cook_time  between 0 and 10080),
  total_time      int  check (total_time between 0 and 10080),
  difficulty      text check (difficulty in ('EASY','MEDIUM','HARD')),
  cuisine         text check (char_length(cuisine) <= 60),
  image_path      text check (char_length(image_path) <= 512),   -- chemin Storage, jamais une URL
  thumb_path      text check (char_length(thumb_path) <= 512),
  tags            text[] not null default '{}' check (cardinality(tags) <= 30),
  diet_flags      text[] not null default '{}' check (diet_flags <@ array['VEGETARIAN','VEGAN',
                    'GLUTEN_FREE','LACTOSE_FREE','NUT_FREE','PORK_FREE']::text[]),
  language        text check (language ~ '^[a-z]{2}$'),
  avg_rating      numeric(3,2) null,
  rating_count    int not null default 0,
  cooked_count    int not null default 0,
  search_document tsvector,
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now(),
  deleted_at      timestamptz,
  synced_at       timestamptz not null default clock_timestamp(),
  constraint recipes_imported_never_public check (not (origin = 'IMPORTED' and visibility = 'PUBLIC')),
  constraint recipes_v1_private_only      check (visibility = 'PRIVATE')   -- supprimée en V2
);
create trigger recipes_protect before insert or update on public.recipes
  for each row execute function public.tg_recipes_protect();
create trigger recipes_sync before insert or update on public.recipes
  for each row execute function public.tg_sync_columns();   -- nom trié après « protect »

create index recipes_owner_synced_idx  on public.recipes (owner_id, synced_at, id);
create index recipes_owner_recent_idx  on public.recipes (owner_id, updated_at desc) where deleted_at is null;
create index recipes_owner_source_idx  on public.recipes (owner_id, source_url_normalized) where deleted_at is null;
create index recipes_search_idx        on public.recipes using gin (search_document);
create index recipes_title_trgm_idx    on public.recipes using gin (title extensions.gin_trgm_ops);
create index recipes_tags_idx          on public.recipes using gin (tags);
create index recipes_public_idx        on public.recipes (created_at desc)
  where visibility = 'PUBLIC' and deleted_at is null;                 -- vide en V1, prêt pour la V2

create table public.ingredients (
  id              uuid primary key,
  recipe_id       uuid not null references public.recipes(id) on delete cascade,
  owner_id        uuid not null default auth.uid() references auth.users(id) on delete cascade,
  position        int  not null check (position between 0 and 1000),
  group_name      text check (char_length(group_name) <= 80),
  quantity        numeric(12,3) check (quantity between 0 and 100000),
  quantity_max    numeric(12,3) check (quantity_max is null or quantity_max >= quantity),
  unit            text check (char_length(unit) <= 20),            -- UnitCode canonique
  name            text not null check (char_length(btrim(name)) between 1 and 200),
  normalized_name text not null default '' check (char_length(normalized_name) <= 200),
  note            text check (char_length(note) <= 500),
  original_text   text check (char_length(original_text) <= 500),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger ingredients_sync before insert or update on public.ingredients
  for each row execute function public.tg_sync_columns();
create index ingredients_recipe_idx       on public.ingredients (recipe_id, position) where deleted_at is null;
create index ingredients_owner_synced_idx on public.ingredients (owner_id, synced_at, id);
create index ingredients_name_trgm_idx    on public.ingredients using gin (normalized_name extensions.gin_trgm_ops);

create table public.steps (
  id            uuid primary key,
  recipe_id     uuid not null references public.recipes(id) on delete cascade,
  owner_id      uuid not null default auth.uid() references auth.users(id) on delete cascade,
  position      int  not null check (position between 0 and 1000),
  text          text not null check (char_length(btrim(text)) between 1 and 4000),
  timer_seconds int  check (timer_seconds between 1 and 86400),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger steps_sync before insert or update on public.steps
  for each row execute function public.tg_sync_columns();
create index steps_recipe_idx       on public.steps (recipe_id, position) where deleted_at is null;
create index steps_owner_synced_idx on public.steps (owner_id, synced_at, id);

alter table public.recipes     enable row level security;
alter table public.ingredients enable row level security;
alter table public.steps       enable row level security;
