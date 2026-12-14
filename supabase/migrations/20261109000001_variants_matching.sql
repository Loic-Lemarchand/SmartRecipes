-- 20261109000001_variants_matching.sql
-- Variantes d'une recette privée (signalé le 2026-11-09 : « les variantes ne s'affichent pas alors
-- qu'elles devraient »). Le plat était cherché par une ressemblance de titre (trigrammes) ≥ 0,8 :
-- « Cookies aux éclats de chocolat » (0,64) ne trouvait pas le plat « Cookies aux pépites de
-- chocolat », et un plat découpé en deux (« Risotto », « Risotto aux champignons ») n'en montrait
-- qu'un seul.
-- 1. `community_dish_words` : mots significatifs d'un titre déjà normalisé (sans mots vides ni mots
--    de présentation comme « facile » ou « express », au singulier), en colonne générée sur les plats
--    avec un index GIN.
-- 2. `community_recipe_variants` : même plat si au moins 60 % de ses mots figurent dans le titre de
--    la recette ; plats proches (même premier mot, ou même plat) ensuite, marqués `match_kind =
--    'related'`. Le titre peut venir du téléphone (`p_title`) : recette pas encore envoyée, ou
--    modifiée depuis le dernier envoi.

-- ---------------------------------------------------------------------------------------------
-- 1. Mots du plat.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_dish_words(p_normalized text) returns text[]
language sql immutable parallel safe set search_path = '' as $$
  select coalesce(array_agg(case when char_length(s.t) > 3 and s.t ~ '[sx]$' then left(s.t, -1) else s.t end
                            order by s.n), '{}')
    from regexp_split_to_table(lower(coalesce(p_normalized, '')), '[^a-z0-9]+') with ordinality as s(t, n)
   where s.t <> ''
     and s.t <> all (array[
       -- Mots vides (FR, EN).
       'a', 'au', 'aux', 'd', 'de', 'des', 'du', 'en', 'et', 'l', 'la', 'le', 'les', 'un', 'une', 'ou',
       'sur', 'pour', 'par', 'avec', 'facon', 'style', 'the', 'of', 'with', 'and', 'an', 'in', 'my',
       'mon', 'ma', 'mes',
       -- Mots de présentation, qui ne disent rien du plat.
       'recette', 'recettes', 'recipe', 'recipes', 'vrai', 'vraie', 'vrais', 'vraies', 'meilleur',
       'meilleure', 'meilleurs', 'meilleures', 'best', 'easy', 'simple', 'simples', 'facile', 'faciles',
       'rapide', 'rapides', 'quick', 'express', 'maison', 'homemade', 'ultime', 'ultimes', 'classique',
       'classiques', 'traditionnel', 'traditionnelle', 'traditionnels', 'traditionnelles'
     ]);
$$;

alter table public.community_families
  add column if not exists dish_words text[]
  generated always as (public.community_dish_words(title_normalized)) stored;
create index if not exists community_families_dish_words_idx
  on public.community_families using gin (dish_words);

-- Part des mots du plat présents dans les mots de la recette (0 à 1).
create or replace function public.community_dish_coverage(p_family text[], p_recipe text[]) returns numeric
language sql immutable parallel safe set search_path = '' as $$
  select case when cardinality(p_family) = 0 then 0
              else (select count(*) from unnest(p_family) w where w = any(p_recipe))::numeric / cardinality(p_family)
         end;
$$;

-- ---------------------------------------------------------------------------------------------
-- 2. Variantes du plat d'une de mes recettes, puis des plats proches.
-- ---------------------------------------------------------------------------------------------
-- Colonne ajoutée au résultat : l'ancienne fonction doit disparaître (et non coexister : PostgREST
-- ne saurait pas laquelle appeler). Les anciennes versions de l'app ignorent la nouvelle colonne.
drop function if exists public.community_recipe_variants(uuid, int);

create or replace function public.community_recipe_variants(
  p_recipe uuid, p_limit int default 50, p_title text default null
)
returns table (
  family_id uuid, family_title text, variant_id uuid, title text, author_pseudo text, public_state text,
  is_official boolean, is_mine boolean, rating_avg numeric, rating_count int, image_path text,
  thumb_path text, tags text[], match_kind text
)
language plpgsql stable security definer set search_path = '' as $$
declare
  v_user uuid := (select auth.uid());
  v_family uuid;
  v_title text;
  v_words text[];
  v_related uuid[];
  v_limit int := least(greatest(coalesce(p_limit, 50), 1), 100);
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  -- Plat connu : celui de ma publication, sinon de la variante dont la recette est une copie.
  select va.family_id into v_family from public.community_variants va
   where va.author_id = v_user and va.source_recipe_id = p_recipe;
  if v_family is null then
    select va.family_id into v_family from public.community_saves s
      join public.community_variants va on va.id = s.variant_id
     where s.user_id = v_user and s.recipe_id = p_recipe;
  end if;
  -- Titre : celui du téléphone (le plus récent), sinon celui de MA recette en base. Sans titre et
  -- sans plat connu, rien : la recette privée d'un autre ne révèle rien.
  v_title := nullif(left(btrim(coalesce(p_title, '')), 200), '');
  if v_title is null then
    select r.title into v_title from public.recipes r
     where r.id = p_recipe and r.owner_id = v_user and r.deleted_at is null;
  end if;
  v_words := public.community_dish_words(public.community_normalize(v_title));
  if v_family is null and cardinality(v_words) > 0 then
    select f.id into v_family from public.community_families f
     where f.variant_count > 0 and f.dish_words && v_words
       and public.community_dish_coverage(f.dish_words, v_words) >= 0.6
     order by public.community_dish_coverage(f.dish_words, v_words) desc,
              (select count(*) from unnest(f.dish_words) w where w = any(v_words)) desc,
              cardinality(f.dish_words) desc, f.variant_count desc
     limit 1;
  end if;
  -- Plats proches : même premier mot (« Risotto » pour « Risotto aux champignons »), ou même plat.
  if cardinality(v_words) > 0 then
    select coalesce(array_agg(x.id order by x.rk), '{}') into v_related
      from (
        select f.id, row_number() over (
                 order by public.community_dish_coverage(f.dish_words, v_words) desc, f.variant_count desc) as rk
          from public.community_families f
         where f.variant_count > 0 and f.dish_words && v_words and f.id is distinct from v_family
           and (f.dish_words[1] = v_words[1] or public.community_dish_coverage(f.dish_words, v_words) >= 0.6)
         order by rk
         limit 4) x;
  end if;
  if v_family is null and cardinality(coalesce(v_related, '{}')) = 0 then return; end if;
  return query
    select fv.c_family, fv.c_family_title, fv.c_variant, fv.c_title, fv.c_author, fv.c_state, fv.c_official,
           fv.c_mine, fv.c_rating, fv.c_count, fv.c_image, fv.c_thumb, fv.c_tags,
           case when fam.id = v_family then 'same' else 'related' end
      from unnest(array_prepend(v_family, coalesce(v_related, '{}'))) with ordinality as fam(id, rk)
      cross join lateral public.community_family_variants(fam.id, v_limit) with ordinality as fv(
        c_family, c_family_title, c_variant, c_title, c_author, c_state, c_official, c_mine, c_rating, c_count,
        c_image, c_thumb, c_tags, ord)
     where fam.id is not null
     order by fam.rk, fv.ord
     limit v_limit;
end $$;
revoke execute on function public.community_recipe_variants(uuid, int, text) from public, anon;
grant execute on function public.community_recipe_variants(uuid, int, text) to authenticated;
