-- 20260301000001_extensions_common.sql
-- Extensions communes et fonctions de triggers partagées (design §4.2).
-- tg_sync_columns : horodatages, last-write-wins (LWW) et curseur de synchronisation (synced_at).
-- tg_recipes_protect : protège les colonnes possédées par le serveur et l'immuabilité d'origin.

create extension if not exists pg_trgm  with schema extensions;
create extension if not exists unaccent with schema extensions;
create extension if not exists pg_cron;                               -- offre gratuite
create extension if not exists "uuid-ossp" with schema extensions;    -- uuid_generate_v5 (tests §4.3)

-- Horodatages, LWW et curseur de synchronisation.
create or replace function public.tg_sync_columns() returns trigger
language plpgsql set search_path = '' as $$
declare
  v_server_write boolean := coalesce(current_setting('smartrecipes.server_write', true), '') = 'on';
begin
  if tg_op = 'INSERT' then
    new.created_at := coalesce(new.created_at, now());
    new.updated_at := least(coalesce(new.updated_at, now()), now() + interval '5 minutes');
  else
    new.created_at := old.created_at;
    if v_server_write then
      new.updated_at := old.updated_at;           -- colonne serveur : ne pas fausser le LWW
    else
      -- RÈGLE : toute écriture hors server_write DOIT poser updated_at dans son SET.
      -- Une colonne absente du SET garde sa valeur OLD : l'écriture serait alors ignorée
      -- par le test « <= » ci-dessous. Seul un « set updated_at = null » explicite arrive ici.
      if new.updated_at is null then
        new.updated_at := now();
      end if;
      new.updated_at := least(new.updated_at, now() + interval '5 minutes');  -- horloge en avance
      if new.updated_at <= old.updated_at then
        return null;                              -- LWW : version plus ancienne OU égale ignorée
      end if;                                     -- (égalité : la version déjà en base gagne)
    end if;
  end if;
  new.synced_at := clock_timestamp();
  return new;
end $$;

-- Colonnes possédées par le serveur sur recipes.
create or replace function public.tg_recipes_protect() returns trigger
language plpgsql set search_path = '' as $$
begin
  if coalesce(current_setting('smartrecipes.server_write', true), '') = 'on' then
    return new;
  end if;
  if tg_op = 'INSERT' then
    new.cooked_count := 0; new.rating_count := 0; new.avg_rating := null;
  else
    new.cooked_count := old.cooked_count; new.rating_count := old.rating_count;
    new.avg_rating := old.avg_rating; new.search_document := old.search_document;
    if new.origin <> old.origin then
      raise exception 'origin is immutable' using errcode = 'P0001';
    end if;
    if new.owner_id <> old.owner_id then
      raise exception 'owner_id is immutable' using errcode = 'P0001';
    end if;
  end if;
  return new;
end $$;
