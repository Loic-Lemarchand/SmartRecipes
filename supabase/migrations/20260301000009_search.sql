-- 20260301000009_search.sql
-- Index full-text des recettes (design §4.4). Configuration simple + unaccent (mélange fr/en).
-- unaccent est TOUJOURS appelé sous sa forme qualifiée à deux arguments (search_path = '').

create or replace function public.refresh_recipe_search(p_recipe_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
  perform set_config('smartrecipes.server_write', 'on', true);
  update public.recipes r set search_document =
      setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
          coalesce(r.title, ''))), 'A')
   || setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
          array_to_string(r.tags, ' '))), 'B')
   || setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
          coalesce((select string_agg(i.name, ' ') from public.ingredients i
                     where i.recipe_id = r.id and i.deleted_at is null), ''))), 'C')
   || setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
          coalesce(r.description, ''))), 'D')
   where r.id = p_recipe_id;
  perform set_config('smartrecipes.server_write', 'off', true);
end $$;
revoke execute on function public.refresh_recipe_search(uuid) from public, anon, authenticated;

create or replace function public.tg_recipes_search() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if coalesce(current_setting('smartrecipes.server_write', true), '') <> 'on' then
    perform public.refresh_recipe_search(new.id);
  end if;
  return null;
end $$;
create trigger recipes_search after insert or update of title, tags, description on public.recipes
  for each row execute function public.tg_recipes_search();

create or replace function public.tg_ingredients_search() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  perform public.refresh_recipe_search(coalesce(new.recipe_id, old.recipe_id));
  return null;
end $$;
create trigger ingredients_search after insert or update on public.ingredients
  for each row execute function public.tg_ingredients_search();

-- Recherche cloud (EX-21). SECURITY INVOKER : la RLS s'applique.
create or replace function public.search_recipes(p_query text, p_limit int default 50)
returns setof public.recipes language sql stable security invoker set search_path = '' as $$
  with q as (
    select websearch_to_tsquery('simple',
             extensions.unaccent('extensions.unaccent'::regdictionary, p_query)) as tsq
  )
  select r.* from public.recipes r, q
   where r.deleted_at is null
     and char_length(p_query) between 1 and 200
     and (r.search_document @@ q.tsq
          or r.title operator(extensions.%) p_query)
   order by ts_rank(r.search_document, q.tsq) desc, r.updated_at desc
   limit least(greatest(p_limit, 1), 100);
$$;
grant execute on function public.search_recipes(text, int) to authenticated;
