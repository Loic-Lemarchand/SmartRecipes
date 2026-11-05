-- 20261104000004_community_browse.sql
-- Communauté, étapes C4 et C5 (community.md §3.3, §3.4, §4) : recherche, catégories, fiche publique,
-- variantes d'un plat, « Ajouter à mes recettes » (lien copie privée → variante), Découvrir,
-- « À vérifier ». Lecture seule sauf les événements (vue, ajout) et le lien d'ajout.
-- Visibilité (§3.3) : vérifiées seulement, non vérifiées sur demande explicite ; jamais les masquées.

-- ---------------------------------------------------------------------------------------------
-- 1. Recherche plein texte des versions (titre, étiquettes, ingrédients, description), comme
--    search_recipes : configuration simple + unaccent.
-- ---------------------------------------------------------------------------------------------
alter table public.community_versions add column search_document tsvector;
create index community_versions_search on public.community_versions using gin (search_document);

create or replace function public.community_tg_version_search() returns trigger
language plpgsql set search_path = '' as $$
begin
  new.search_document :=
       setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
         coalesce(new.title, ''))), 'A')
    || setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
         array_to_string(new.tags, ' '))), 'B')
    || setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
         coalesce((select string_agg(i ->> 'name', ' ')
                     from jsonb_array_elements(coalesce(new.content -> 'ingredients', '[]'::jsonb)) i
                    where jsonb_typeof(i) = 'object'), ''))), 'C')
    || setweight(to_tsvector('simple', extensions.unaccent('extensions.unaccent'::regdictionary,
         coalesce(new.content ->> 'description', ''))), 'D');
  return new;
end $$;
create trigger community_version_search before insert or update of title, tags, content on public.community_versions
  for each row execute function public.community_tg_version_search();
update public.community_versions set title = title;

-- Requête par préfixes : « crep sucr » trouve « Crêpes au sucre » (8 mots au plus).
create or replace function public.community_tsquery(p_text text) returns tsquery
language sql stable set search_path = '' as $$
  select case when count(*) = 0 then null else to_tsquery('simple', string_agg(s.w || ':*', ' & ')) end
    from (select w from unnest(regexp_split_to_array(
            btrim(regexp_replace(public.community_normalize(p_text), '[^a-z0-9]+', ' ', 'g')), ' ')) w
           where w <> '' limit 8) s;
$$;

-- ---------------------------------------------------------------------------------------------
-- 2. Les 30 catégories de l'accueil (community.md §4), chacune liée à une étiquette du vocabulaire.
-- ---------------------------------------------------------------------------------------------
insert into public.community_config (key, value) values ('categories', '[
  {"key": "aperitif", "label": "Apéritif", "tag": "apéritif"},
  {"key": "entrees", "label": "Entrées", "tag": "entrée"},
  {"key": "plats", "label": "Plats", "tag": "plat"},
  {"key": "accompagnements", "label": "Accompagnements", "tag": "accompagnement"},
  {"key": "desserts", "label": "Desserts", "tag": "dessert"},
  {"key": "petit-dejeuner", "label": "Petit-déjeuner", "tag": "petit-déjeuner"},
  {"key": "gouter", "label": "Goûter", "tag": "goûter"},
  {"key": "boissons", "label": "Boissons", "tag": "boisson"},
  {"key": "sauces", "label": "Sauces", "tag": "sauce"},
  {"key": "pains", "label": "Pains et viennoiseries", "tag": "pain"},
  {"key": "poulet", "label": "Poulet", "tag": "poulet"},
  {"key": "boeuf", "label": "Bœuf", "tag": "bœuf"},
  {"key": "porc", "label": "Porc", "tag": "porc"},
  {"key": "poisson", "label": "Poisson", "tag": "poisson"},
  {"key": "fruits-de-mer", "label": "Fruits de mer", "tag": "fruits de mer"},
  {"key": "oeufs", "label": "Œufs", "tag": "œufs"},
  {"key": "legumes", "label": "Légumes", "tag": "légumes"},
  {"key": "pates", "label": "Pâtes", "tag": "pâtes"},
  {"key": "riz", "label": "Riz", "tag": "riz"},
  {"key": "legumineuses", "label": "Légumineuses", "tag": "légumineuses"},
  {"key": "fromage", "label": "Fromage", "tag": "fromage"},
  {"key": "chocolat", "label": "Chocolat", "tag": "chocolat"},
  {"key": "vegetarien", "label": "Végétarien", "tag": "végétarien"},
  {"key": "vegan", "label": "Végan", "tag": "végan"},
  {"key": "sans-gluten", "label": "Sans gluten", "tag": "sans gluten"},
  {"key": "rapide", "label": "Rapide", "tag": "rapide"},
  {"key": "francaise", "label": "Française", "tag": "française"},
  {"key": "italienne", "label": "Italienne", "tag": "italienne"},
  {"key": "asiatique", "label": "Asiatique", "tag": "asiatique"},
  {"key": "indienne", "label": "Indienne", "tag": "indienne"}
]'::jsonb)
on conflict (key) do update set value = excluded.value, updated_at = now();

-- ---------------------------------------------------------------------------------------------
-- 3. Version montrée de chaque variante visible (vérifiée, sinon non vérifiée si demandé).
--    Interne : sert à la recherche, aux catégories et à Découvrir.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_shown(p_include_unverified boolean)
returns table (
  variant_id uuid, family_id uuid, family_title text, family_title_normalized text, variant_count int,
  official boolean, author_id uuid, author_pseudo text, rating_avg numeric, rating_count int, score numeric,
  popularity_day numeric, popularity_week numeric, created_at timestamptz, version_id uuid, title text,
  tags text[], image_path text, thumb_path text, total_time int, difficulty text, status text,
  search_document tsvector, decided_at timestamptz
)
language sql stable security definer set search_path = '' as $$
  select va.id, va.family_id, f.title, f.title_normalized, f.variant_count, coalesce(f.official_variant_id = va.id, false),
         va.author_id, va.author_pseudo, va.rating_avg, va.rating_count, va.score, va.popularity_day,
         va.popularity_week, va.created_at, v.id, v.title, v.tags, v.image_path, v.content ->> 'thumb_path',
         coalesce((v.content ->> 'total_time')::int,
                  nullif(coalesce((v.content ->> 'prep_time')::int, 0) + coalesce((v.content ->> 'cook_time')::int, 0), 0)),
         v.content ->> 'difficulty', v.status, v.search_document, v.decided_at
    from public.community_variants va
    join public.community_families f on f.id = va.family_id
    join lateral (
      select x.id, x.title, x.tags, x.image_path, x.content, x.status, x.search_document, x.decided_at
        from public.community_versions x
       where x.variant_id = va.id and (x.status = 'VERIFIED' or (p_include_unverified and x.status = 'UNVERIFIED'))
       order by (x.status = 'VERIFIED') desc, x.number desc limit 1) v on true
   where va.hidden_at is null;
$$;
revoke execute on function public.community_shown(boolean) from public, anon, authenticated;

-- Carte d'un plat dans les listes : la meilleure variante qui correspond, et le nombre de variantes.
create type public.community_card as (
  family_id uuid, family_title text, variant_count int, variant_id uuid, title text, author_pseudo text,
  verified boolean, official boolean, rating_avg numeric, rating_count int, image_path text, thumb_path text,
  tags text[], total_time int, difficulty text, rank real
);

-- ---------------------------------------------------------------------------------------------
-- 4. Recherche (barre, filtres) : une carte par plat.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_search(
  p_query text default null, p_tag text default null, p_max_minutes int default null,
  p_difficulty text default null, p_min_stars numeric default null, p_include_unverified boolean default false,
  p_limit int default 30, p_offset int default 0
) returns setof public.community_card
language plpgsql stable security definer set search_path = '' as $$
declare
  v_norm text := nullif(btrim(public.community_normalize(p_query)), '');
  v_tsq tsquery := case when nullif(btrim(public.community_normalize(p_query)), '') is null then null
                        else public.community_tsquery(p_query) end;
begin
  return query
  with matched as (
    select s.*,
           (case when v_tsq is null then 0 else ts_rank(s.search_document, v_tsq) end
            + case when v_norm is not null and s.family_title_normalized operator(extensions.%) v_norm then 0.5 else 0 end
           )::real as rank
      from public.community_shown(coalesce(p_include_unverified, false)) s
     where (v_norm is null or (v_tsq is not null and s.search_document @@ v_tsq)
            or s.family_title_normalized operator(extensions.%) v_norm)
       and (p_tag is null or s.tags @> array[p_tag])
       and (p_max_minutes is null or s.total_time <= p_max_minutes)
       and (p_difficulty is null or s.difficulty = p_difficulty)
       and (p_min_stars is null or coalesce(s.rating_avg, 0) >= p_min_stars)
  ), best as (
    select distinct on (m.family_id) m.* from matched m
     order by m.family_id, m.official desc, (m.status = 'VERIFIED') desc, m.rank desc, m.score desc, m.rating_count desc
  )
  select b.family_id, b.family_title, b.variant_count, b.variant_id, b.title, b.author_pseudo,
         b.status = 'VERIFIED', b.official, b.rating_avg, b.rating_count, b.image_path, b.thumb_path, b.tags,
         b.total_time, b.difficulty, b.rank
    from best b
   order by b.rank desc, (b.status = 'VERIFIED') desc, b.score desc, b.rating_count desc, b.created_at desc
   limit least(greatest(coalesce(p_limit, 30), 1), 100) offset greatest(coalesce(p_offset, 0), 0);
end $$;
revoke execute on function public.community_search(text, text, int, text, numeric, boolean, int, int) from public, anon;
grant execute on function public.community_search(text, text, int, text, numeric, boolean, int, int) to authenticated;

-- Accueil de la recherche : les catégories non vides, chacune avec ses meilleurs plats.
create or replace function public.community_browse(p_per_category int default 10, p_include_unverified boolean default false)
returns table (
  category_key text, category_label text, category_tag text, category_position int, card_position int,
  family_id uuid, family_title text, variant_count int, variant_id uuid, title text, author_pseudo text,
  verified boolean, official boolean, rating_avg numeric, rating_count int, image_path text, thumb_path text,
  tags text[], total_time int, difficulty text, rank real
)
language sql stable security definer set search_path = '' as $$
  select c.value ->> 'key', c.value ->> 'label', c.value ->> 'tag', c.n::int, s.n::int,
         s.family_id, s.family_title, s.variant_count, s.variant_id, s.title, s.author_pseudo, s.verified,
         s.official, s.rating_avg, s.rating_count, s.image_path, s.thumb_path, s.tags, s.total_time,
         s.difficulty, s.rank
    from public.community_config cfg
    cross join lateral jsonb_array_elements(cfg.value) with ordinality c(value, n)
    cross join lateral (
      select r.*, row_number() over () as n
        from public.community_search(null, c.value ->> 'tag', null, null, null, p_include_unverified,
                                     least(greatest(coalesce(p_per_category, 10), 1), 20), 0) r) s
   where cfg.key = 'categories'
   order by c.n, s.n;
$$;
revoke execute on function public.community_browse(int, boolean) from public, anon;
grant execute on function public.community_browse(int, boolean) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 5. « Ajouter à mes recettes » : lien entre la copie privée et la variante (pour noter, publier
--    la copie modifiée dans le même plat, et retrouver ses variantes). Jamais lu par les clients.
-- ---------------------------------------------------------------------------------------------
create table public.community_saves (
  user_id    uuid not null references auth.users(id) on delete cascade,
  recipe_id  uuid not null,
  variant_id uuid not null references public.community_variants(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (user_id, recipe_id)
);
alter table public.community_saves enable row level security;
revoke all on public.community_saves from anon, authenticated;

drop function if exists public.community_save(uuid);
create function public.community_save(p_variant uuid, p_recipe uuid default null)
returns table (version_id uuid, content jsonb, image_path text, author_pseudo text)
language plpgsql security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid());
begin
  perform public.community_record(p_variant, 'SAVE');
  if p_recipe is not null then
    insert into public.community_saves (user_id, recipe_id, variant_id) values (v_user, p_recipe, p_variant)
    on conflict (user_id, recipe_id) do update set variant_id = excluded.variant_id;
  end if;
  return query
    select v.id, v.content, v.image_path, va.author_pseudo
      from public.community_variants va
      join public.community_versions v on v.variant_id = va.id
     where va.id = p_variant and v.status in ('VERIFIED', 'UNVERIFIED')
     order by (v.status = 'VERIFIED') desc, v.number desc limit 1;
end $$;
revoke execute on function public.community_save(uuid, uuid) from public, anon;
grant execute on function public.community_save(uuid, uuid) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 6. Fiche publique d'une variante (et une vue comptée par jour, sauf pour l'auteur).
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_variant(p_variant uuid)
returns table (
  variant_id uuid, family_id uuid, family_title text, variant_count int, version_id uuid, version_number int,
  status text, official boolean, mine boolean, content jsonb, image_path text, author_pseudo text,
  rating_avg numeric, rating_count int, my_stars int, saved boolean, can_rate boolean, reported boolean,
  published_at timestamptz
)
language plpgsql volatile security definer set search_path = '' as $$
#variable_conflict use_column
declare v_user uuid := (select auth.uid()); v_admin boolean; v_va public.community_variants%rowtype; v_version uuid;
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  v_admin := public.community_is_admin(v_user);
  select * into v_va from public.community_variants where id = p_variant;
  if not found or ((v_va.hidden_at is not null or v_va.public_state = 'NONE')
                   and v_va.author_id is distinct from v_user and not v_admin) then
    raise exception 'not_found';
  end if;
  -- Vérifiée, sinon non vérifiée ; l'auteur et l'administrateur voient aussi la dernière version.
  select x.id into v_version from public.community_versions x
   where x.variant_id = p_variant
     and (x.status in ('VERIFIED', 'UNVERIFIED') or v_va.author_id = v_user or v_admin)
   order by (x.status = 'VERIFIED') desc, (x.status = 'UNVERIFIED') desc, x.number desc limit 1;
  if v_version is null then raise exception 'not_found'; end if;
  if v_va.author_id is distinct from v_user and v_va.hidden_at is null then
    insert into public.community_events (variant_id, user_id, kind) values (p_variant, v_user, 'VIEW')
    on conflict do nothing;
  end if;
  return query
    select v_va.id, f.id, f.title, f.variant_count, v.id, v.number, v.status,
           coalesce(f.official_variant_id = v_va.id, false), coalesce(v_va.author_id = v_user, false),
           v.content, v.image_path, v_va.author_pseudo, v_va.rating_avg, v_va.rating_count,
           (select r.stars from public.community_ratings r where r.variant_id = p_variant and r.user_id = v_user),
           exists (select 1 from public.community_events e
                    where e.variant_id = p_variant and e.user_id = v_user and e.kind = 'SAVE'),
           v_va.author_id is distinct from v_user and exists (
             select 1 from public.community_events e
              where e.variant_id = p_variant and e.user_id = v_user and e.kind in ('SAVE', 'COOK')),
           exists (select 1 from public.community_reports r where r.variant_id = p_variant and r.reporter_id = v_user),
           coalesce(v.decided_at, v.submitted_at)
      from public.community_versions v
      join public.community_families f on f.id = v_va.family_id
     where v.id = v_version;
end $$;
revoke execute on function public.community_variant(uuid) from public, anon;
grant execute on function public.community_variant(uuid) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 7. Variantes d'un plat (fiche publique) et du plat d'une de mes recettes (fiche privée).
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_family_variants(p_family uuid, p_limit int default 50)
returns table (
  family_id uuid, family_title text, variant_id uuid, title text, author_pseudo text, public_state text,
  is_official boolean, is_mine boolean, rating_avg numeric, rating_count int, image_path text,
  thumb_path text, tags text[]
)
language sql stable security definer set search_path = '' as $$
  select f.id, f.title, va.id, v.title, va.author_pseudo, va.public_state,
         coalesce(f.official_variant_id = va.id, false), coalesce(va.author_id = (select auth.uid()), false),
         va.rating_avg, va.rating_count, v.image_path, v.content ->> 'thumb_path', v.tags
    from public.community_families f
    join public.community_variants va on va.family_id = f.id
    join lateral (
      select x.title, x.image_path, x.content, x.tags from public.community_versions x
       where x.variant_id = va.id and x.status in ('VERIFIED', 'UNVERIFIED')
       order by (x.status = 'VERIFIED') desc, x.number desc limit 1) v on true
   where f.id = p_family and va.hidden_at is null and va.public_state <> 'NONE'
   order by coalesce(f.official_variant_id = va.id, false) desc, (va.public_state = 'VERIFIED') desc,
            va.score desc, va.rating_count desc, va.created_at
   limit least(greatest(coalesce(p_limit, 50), 1), 100);
$$;
revoke execute on function public.community_family_variants(uuid, int) from public, anon;
grant execute on function public.community_family_variants(uuid, int) to authenticated;

-- Plat d'une de mes recettes : celui de sa publication, sinon de la variante dont elle est la copie,
-- sinon le plat dont le nom figure (presque) en entier dans son titre.
create or replace function public.community_recipe_variants(p_recipe uuid, p_limit int default 50)
returns table (
  family_id uuid, family_title text, variant_id uuid, title text, author_pseudo text, public_state text,
  is_official boolean, is_mine boolean, rating_avg numeric, rating_count int, image_path text,
  thumb_path text, tags text[]
)
language plpgsql stable security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid()); v_family uuid; v_title text;
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  select va.family_id into v_family from public.community_variants va
   where va.author_id = v_user and va.source_recipe_id = p_recipe;
  if v_family is null then
    select va.family_id into v_family from public.community_saves s
      join public.community_variants va on va.id = s.variant_id
     where s.user_id = v_user and s.recipe_id = p_recipe;
  end if;
  if v_family is null then
    select r.title into v_title from public.recipes r
     where r.id = p_recipe and r.owner_id = v_user and r.deleted_at is null;
    if v_title is null then return; end if;
    select f.id into v_family from public.community_families f
     where f.variant_count > 0
       and extensions.strict_word_similarity(f.title_normalized, public.community_normalize(v_title)) >= 0.8
     order by extensions.strict_word_similarity(f.title_normalized, public.community_normalize(v_title)) desc,
              char_length(f.title_normalized) desc
     limit 1;
  end if;
  if v_family is null then return; end if;
  return query select * from public.community_family_variants(v_family, p_limit);
end $$;

-- ---------------------------------------------------------------------------------------------
-- 8. Découvrir : pour vous (étiquettes les plus présentes dans ma bibliothèque), populaires du
--    jour et de la semaine, nouvelles recettes vérifiées. Vérifiées seulement, une carte par plat.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_discover(p_per_section int default 10)
returns table (
  section text, card_position int, family_id uuid, family_title text, variant_count int, variant_id uuid,
  title text, author_pseudo text, verified boolean, official boolean, rating_avg numeric, rating_count int,
  image_path text, thumb_path text, tags text[], total_time int, difficulty text, rank real
)
language plpgsql stable security definer set search_path = '' as $$
#variable_conflict use_column
declare
  v_user uuid := (select auth.uid());
  v_limit int := least(greatest(coalesce(p_per_section, 10), 1), 20);
  v_tags text[];
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  select coalesce(array_agg(t.tag order by t.n desc, t.tag), '{}') into v_tags
    from (select tag, count(*) as n
            from public.recipes r, unnest(r.tags) tag
           where r.owner_id = v_user and r.deleted_at is null
           group by tag order by count(*) desc, tag limit 6) t;

  -- Pour vous : plats aux étiquettes de ma bibliothèque, hors les miens et ceux que j'ai ajoutés.
  return query
    select 'for_you', (row_number() over (order by b.overlap desc, b.score desc, b.rating_count desc))::int,
           b.family_id, b.family_title, b.variant_count, b.variant_id, b.title, b.author_pseudo, true, b.official,
           b.rating_avg, b.rating_count, b.image_path, b.thumb_path, b.tags, b.total_time, b.difficulty, b.overlap::real
      from (select distinct on (s.family_id) s.*,
                   (select count(*) from unnest(s.tags) t where t = any(v_tags)) as overlap
              from public.community_shown(false) s
             where cardinality(v_tags) > 0 and s.tags && v_tags and s.author_id is distinct from v_user
               and not exists (select 1 from public.community_events e
                                 join public.community_variants va2 on va2.id = e.variant_id
                                where e.user_id = v_user and e.kind = 'SAVE' and va2.family_id = s.family_id)
             order by s.family_id, (select count(*) from unnest(s.tags) t where t = any(v_tags)) desc, s.official desc,
                      s.score desc) b
     order by b.overlap desc, b.score desc, b.rating_count desc
     limit v_limit;

  -- Populaires aujourd'hui, cette semaine (popularité calculée par community_refresh_scores).
  return query
    select 'popular_day', (row_number() over (order by b.popularity_day desc, b.score desc))::int,
           b.family_id, b.family_title, b.variant_count, b.variant_id, b.title, b.author_pseudo, true, b.official,
           b.rating_avg, b.rating_count, b.image_path, b.thumb_path, b.tags, b.total_time, b.difficulty,
           b.popularity_day::real
      from (select distinct on (s.family_id) s.* from public.community_shown(false) s
             where s.popularity_day > 0 order by s.family_id, s.popularity_day desc) b
     order by b.popularity_day desc, b.score desc limit v_limit;
  return query
    select 'popular_week', (row_number() over (order by b.popularity_week desc, b.score desc))::int,
           b.family_id, b.family_title, b.variant_count, b.variant_id, b.title, b.author_pseudo, true, b.official,
           b.rating_avg, b.rating_count, b.image_path, b.thumb_path, b.tags, b.total_time, b.difficulty,
           b.popularity_week::real
      from (select distinct on (s.family_id) s.* from public.community_shown(false) s
             where s.popularity_week > 0 order by s.family_id, s.popularity_week desc) b
     order by b.popularity_week desc, b.score desc limit v_limit;

  -- Nouvelles recettes vérifiées.
  return query
    select 'new', (row_number() over (order by b.decided_at desc nulls last))::int,
           b.family_id, b.family_title, b.variant_count, b.variant_id, b.title, b.author_pseudo, true, b.official,
           b.rating_avg, b.rating_count, b.image_path, b.thumb_path, b.tags, b.total_time, b.difficulty, 0::real
      from (select distinct on (s.family_id) s.* from public.community_shown(false) s
             order by s.family_id, s.decided_at desc nulls last) b
     order by b.decided_at desc nulls last limit v_limit;
end $$;
revoke execute on function public.community_discover(int) from public, anon;
grant execute on function public.community_discover(int) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 9. « À vérifier » : versions en attente que je peux relire (pas les miennes, pas déjà relues).
--    L'auteur n'est pas montré (community.md §3.2).
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_review_queue(p_limit int default 10)
returns table (
  version_id uuid, variant_id uuid, family_title text, version_number int, title text, content jsonb,
  image_path text, ai_score numeric, approve_count int, reject_count int, submitted_at timestamptz
)
language plpgsql stable security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid());
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  if not public.community_can_review(v_user) then raise exception 'not_eligible'; end if;
  return query
    select v.id, va.id, f.title, v.number, v.title, v.content, v.image_path, v.ai_score, v.approve_count,
           v.reject_count, v.submitted_at
      from public.community_versions v
      join public.community_variants va on va.id = v.variant_id
      join public.community_families f on f.id = va.family_id
     where v.status = 'UNVERIFIED' and va.hidden_at is null and va.author_id is distinct from v_user
       and not exists (select 1 from public.community_reviews r where r.version_id = v.id and r.reviewer_id = v_user)
     order by v.approve_count + v.reject_count desc, v.submitted_at
     limit least(greatest(coalesce(p_limit, 10), 1), 30);
end $$;
revoke execute on function public.community_review_queue(int) from public, anon;
grant execute on function public.community_review_queue(int) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 10. Moi : administrateur, relecteur possible, confiance, versions à relire.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_me()
returns table (is_admin boolean, can_review boolean, trust numeric, pseudo text, pending_reviews int)
language plpgsql stable security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid()); v_can boolean;
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  v_can := public.community_can_review(v_user);
  return query
    select public.community_is_admin(v_user), v_can, p.trust, p.pseudo,
           case when v_can then (
             select count(*)::int from public.community_versions v
               join public.community_variants va on va.id = v.variant_id
              where v.status = 'UNVERIFIED' and va.hidden_at is null and va.author_id is distinct from v_user
                and not exists (select 1 from public.community_reviews r
                                 where r.version_id = v.id and r.reviewer_id = v_user))
           else 0 end
      from public.profiles p where p.id = v_user;
end $$;
revoke execute on function public.community_me() from public, anon;
grant execute on function public.community_me() to authenticated;
