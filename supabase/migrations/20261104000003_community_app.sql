-- 20261104000003_community_app.sql
-- Communauté, étape C3 (community.md §3.1, §4) : ce dont la fiche d'une recette privée a besoin.
-- 1. `community_set_pseudo` : pseudo public choisi au premier « Publier » (format, mots réservés,
--    unicité sans casse vérifiés sur le serveur, au lieu d'une écriture synchronisée qui pourrait
--    être refusée en silence).
-- 2. `community_my_publication` : état de la publication d'une de mes recettes.
-- 3. `community_recipe_variants` : les variantes publiques du plat d'une de mes recettes (celui de
--    sa publication, sinon le plat dont le nom figure dans son titre).

-- ---------------------------------------------------------------------------------------------
-- 1. Pseudo public.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_set_pseudo(p_pseudo text) returns text
language plpgsql security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid()); v_pseudo text := btrim(coalesce(p_pseudo, ''));
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  -- 3 à 24 caractères : lettres (accents compris), chiffres, « _ », « . », « - » ; au moins une lettre.
  if v_pseudo !~ '^[A-Za-z0-9À-ÖØ-öø-ÿ_.-]{3,24}$' or v_pseudo !~ '[A-Za-zÀ-ÖØ-öø-ÿ]' then
    raise exception 'pseudo_invalid';
  end if;
  if regexp_replace(public.community_normalize(v_pseudo), '[^a-z0-9]', '', 'g')
     in ('admin', 'administrateur', 'administrator', 'moderateur', 'moderator', 'smartrecipes', 'support',
         'auteursupprime', 'anonyme') then
    raise exception 'pseudo_reserved';
  end if;
  if exists (select 1 from public.profiles p where lower(p.pseudo) = lower(v_pseudo) and p.id <> v_user) then
    raise exception 'pseudo_taken';
  end if;
  -- updated_at plus récent que celui en base (qui peut venir d'une horloge de téléphone en avance) :
  -- la règle du dernier écrivain l'accepte et le téléphone le reçoit au prochain pull.
  update public.profiles p
     set pseudo = v_pseudo, updated_at = greatest(clock_timestamp(), p.updated_at + interval '1 millisecond')
   where p.id = v_user;
  if not found then raise exception 'not_found'; end if;
  return v_pseudo;
exception when unique_violation then
  raise exception 'pseudo_taken';
end $$;
revoke execute on function public.community_set_pseudo(text) from public, anon;
grant execute on function public.community_set_pseudo(text) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 2. Ma publication d'une recette privée (aucune ligne si elle n'a jamais été publiée).
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_my_publication(p_recipe uuid)
returns table (
  variant_id uuid, family_id uuid, family_title text, variant_count int, public_state text, hidden boolean,
  current_number int, latest_number int, latest_status text, latest_ai_score numeric, latest_ai_reasons jsonb,
  latest_submitted_at timestamptz, approve_count int, reject_count int, rating_avg numeric, rating_count int,
  -- `updated_at` de la recette privée au moment de la publication (horloge du téléphone).
  latest_source_updated_at text
)
language sql stable security definer set search_path = '' as $$
  select va.id, f.id, f.title, f.variant_count, va.public_state, va.hidden_at is not null,
         cur.number, lat.number, lat.status, lat.ai_score, lat.ai_reasons, lat.submitted_at,
         lat.approve_count, lat.reject_count, va.rating_avg, va.rating_count, lat.content ->> 'source_updated_at'
    from public.community_variants va
    join public.community_families f on f.id = va.family_id
    left join public.community_versions cur on cur.id = va.current_version_id
    left join public.community_versions lat on lat.id = va.latest_version_id
   where va.author_id = (select auth.uid()) and va.source_recipe_id = p_recipe;
$$;
revoke execute on function public.community_my_publication(uuid) from public, anon;
grant execute on function public.community_my_publication(uuid) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 3. Variantes publiques du plat d'une de mes recettes : variante officielle d'abord, puis les
--    vérifiées, puis les non vérifiées (badge dans l'app). Masquées et refusées exclues.
-- ---------------------------------------------------------------------------------------------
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
    select r.title into v_title from public.recipes r
     where r.id = p_recipe and r.owner_id = v_user and r.deleted_at is null;
    if v_title is null then return; end if;
    -- Plat dont le nom figure (presque) en entier dans le titre : « Crêpes » pour « Crêpes de Mamie » ;
    -- le nom le plus long gagne (« Gâteau au yaourt » plutôt que « Gâteau »).
    select f.id into v_family from public.community_families f
     where f.variant_count > 0
       and extensions.strict_word_similarity(f.title_normalized, public.community_normalize(v_title)) >= 0.8
     order by extensions.strict_word_similarity(f.title_normalized, public.community_normalize(v_title)) desc,
              char_length(f.title_normalized) desc
     limit 1;
  end if;
  if v_family is null then return; end if;
  return query
    select f.id, f.title, va.id, v.title, va.author_pseudo, va.public_state,
           coalesce(f.official_variant_id = va.id, false), coalesce(va.author_id = v_user, false),
           va.rating_avg, va.rating_count, v.image_path, v.content ->> 'thumb_path', v.tags
      from public.community_families f
      join public.community_variants va on va.family_id = f.id
      join lateral (
        select x.title, x.image_path, x.content, x.tags from public.community_versions x
         where x.variant_id = va.id and x.status in ('VERIFIED', 'UNVERIFIED')
         order by (x.status = 'VERIFIED') desc, x.number desc limit 1) v on true
     where f.id = v_family and va.hidden_at is null and va.public_state <> 'NONE'
     order by coalesce(f.official_variant_id = va.id, false) desc, (va.public_state = 'VERIFIED') desc,
              va.score desc, va.rating_count desc, va.created_at
     limit least(greatest(coalesce(p_limit, 50), 1), 100);
end $$;
revoke execute on function public.community_recipe_variants(uuid, int) from public, anon;
grant execute on function public.community_recipe_variants(uuid, int) to authenticated;
