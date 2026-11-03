-- 20260301000005_shopping.sql
-- Listes de courses et articles (design §4.3). RLS activée ici.

create table public.shopping_lists (
  id               uuid primary key,
  owner_id         uuid not null default auth.uid() references auth.users(id) on delete cascade,
  name             text not null check (char_length(btrim(name)) between 1 and 60),
  position         double precision not null default 0,
  recipe_selection jsonb not null default '[]',      -- [{recipe_id, servings}] pour régénérer (EX-50)
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger shopping_lists_sync before insert or update on public.shopping_lists
  for each row execute function public.tg_sync_columns();
create index shopping_lists_owner_synced_idx on public.shopping_lists (owner_id, synced_at, id);

create table public.shopping_items (
  id                uuid primary key,
  list_id           uuid not null references public.shopping_lists(id) on delete cascade,
  owner_id          uuid not null default auth.uid() references auth.users(id) on delete cascade,
  name              text not null check (char_length(btrim(name)) between 1 and 120),
  normalized_key    text not null default '',
  quantity          numeric(12,3) check (quantity between 0 and 1000000),
  unit              text check (char_length(unit) <= 20),
  aisle             text not null default 'OTHER' check (aisle in ('PRODUCE','DAIRY','MEAT_FISH',
                      'BAKERY','GROCERY','FROZEN','DRINKS','SPICES','HOUSEHOLD','OTHER')),
  is_checked        boolean not null default false,
  in_pantry         boolean not null default false,
  is_manual         boolean not null default false,
  source_recipe_ids uuid[] not null default '{}',
  note              text check (char_length(note) <= 200),
  position          double precision not null default 0,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger shopping_items_sync before insert or update on public.shopping_items
  for each row execute function public.tg_sync_columns();
create index shopping_items_list_idx         on public.shopping_items (list_id) where deleted_at is null;
create index shopping_items_owner_synced_idx on public.shopping_items (owner_id, synced_at, id);

-- Cascade de soft delete d'une liste vers ses articles.
create or replace function public.tg_shopping_lists_soft_delete_cascade() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if new.deleted_at is not null and old.deleted_at is null then
    update public.shopping_items set deleted_at = new.deleted_at, updated_at = new.updated_at
     where list_id = new.id and deleted_at is null and updated_at < new.updated_at;
  end if;
  return null;
end $$;
create trigger shopping_lists_soft_delete_cascade after update of deleted_at on public.shopping_lists
  for each row execute function public.tg_shopping_lists_soft_delete_cascade();

alter table public.shopping_lists enable row level security;
alter table public.shopping_items enable row level security;
