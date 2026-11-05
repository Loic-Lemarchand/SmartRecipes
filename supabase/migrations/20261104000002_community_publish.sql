-- 20261104000002_community_publish.sql
-- Communauté, étape C2 (community.md §3.1, §6) : ce dont l'Edge Function community-publish a besoin.
-- 1. Bucket public `community-images` : photos des versions publiées, copiées depuis le bucket privé
--    par la fonction (rôle service). Aucune écriture par les clients ; lecture publique par URL.
--    Chemins `v/{uuid}.webp` : aucun lien vers le compte de l'auteur (community.md §3.6).
-- 2. Limite de publication : `next_at`, quand une publication se libère (limite atteinte).
-- 3. Nouvelle version d'une variante : les versions plus anciennes encore en attente d'avis sont
--    remplacées (`SUPERSEDED`), pour ne pas faire relire une version périmée.

-- ---------------------------------------------------------------------------------------------
-- 1. Bucket public.
-- ---------------------------------------------------------------------------------------------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('community-images', 'community-images', true, 2097152, array['image/webp'])
on conflict (id) do nothing;

-- ---------------------------------------------------------------------------------------------
-- 2. Limite : prochaine publication possible.
-- ---------------------------------------------------------------------------------------------
drop function if exists public.community_my_quota();
drop function if exists public.community_publish_quota(uuid);

create function public.community_publish_quota(p_user uuid)
returns table (allowed boolean, max_count int, used int, window_hours int, unlimited boolean, next_at timestamptz)
language plpgsql stable security definer set search_path = '' as $$
declare v_trust numeric; v_tier jsonb; v_used int; v_max int; v_window int; v_next timestamptz;
begin
  if public.community_is_admin(p_user) then
    return query select true, null::int, 0, null::int, true, null::timestamptz; return;
  end if;
  select coalesce(p.trust, 0.3) into v_trust from public.profiles p where p.id = p_user;
  v_trust := coalesce(v_trust, 0.3);
  select t into v_tier
    from public.community_config c, jsonb_array_elements(c.value) t
   where c.key = 'publish_tiers' and (t ->> 'min_trust')::numeric <= v_trust
   order by (t ->> 'min_trust')::numeric desc limit 1;
  v_max := (v_tier ->> 'max')::int;
  v_window := (v_tier ->> 'window_hours')::int;
  select count(*)::int into v_used
    from public.community_versions v join public.community_variants va on va.id = v.variant_id
   where va.author_id = p_user and v.submitted_at > now() - make_interval(hours => v_window);
  if v_used >= v_max then
    -- La publication qui libère une place : la (used - max + 1)-ième plus ancienne de la fenêtre.
    select s.submitted_at + make_interval(hours => v_window) into v_next
      from (select v.submitted_at
              from public.community_versions v join public.community_variants va on va.id = v.variant_id
             where va.author_id = p_user and v.submitted_at > now() - make_interval(hours => v_window)
             order by v.submitted_at
             offset v_used - v_max limit 1) s;
  end if;
  return query select v_used < v_max, v_max, v_used, v_window, false, v_next;
end $$;
revoke execute on function public.community_publish_quota(uuid) from public, anon, authenticated;

create function public.community_my_quota()
returns table (allowed boolean, max_count int, used int, window_hours int, unlimited boolean, next_at timestamptz)
language sql stable security definer set search_path = '' as $$
  select * from public.community_publish_quota((select auth.uid()));
$$;
revoke execute on function public.community_my_quota() from public, anon;
grant execute on function public.community_my_quota() to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 3. Versions remplacées.
-- ---------------------------------------------------------------------------------------------
alter table public.community_versions drop constraint community_versions_status_check;
alter table public.community_versions add constraint community_versions_status_check
  check (status in ('AI_REVIEW', 'AI_REJECTED', 'UNVERIFIED', 'VERIFIED', 'REJECTED', 'HIDDEN', 'SUPERSEDED'));

create or replace function public.community_submit_version(
  p_author uuid, p_source_recipe_id uuid, p_forked_from uuid, p_family_id uuid, p_family_title text,
  p_content jsonb, p_image_path text, p_ai_score numeric, p_ai_reasons jsonb default '[]'
) returns table (variant_id uuid, version_id uuid, status text)
language plpgsql security definer set search_path = '' as $$
declare
  v_cfg jsonb; v_quota record; v_variant uuid; v_family uuid; v_number int; v_status text;
  v_version uuid; v_title text; v_tags text[]; v_admin boolean;
begin
  select value into v_cfg from public.community_config where key = 'verification';
  v_title := btrim(coalesce(p_content ->> 'title', ''));
  if v_title = '' or char_length(v_title) > 200
     or jsonb_array_length(coalesce(p_content -> 'ingredients', '[]')) < 3
     or jsonb_array_length(coalesce(p_content -> 'steps', '[]')) < 2 then
    raise exception 'content_incomplete';
  end if;
  select * into v_quota from public.community_publish_quota(p_author);
  if not v_quota.allowed then raise exception 'quota_exceeded'; end if;

  v_admin := public.community_is_admin(p_author);
  v_tags := coalesce(array(select jsonb_array_elements_text(coalesce(p_content -> 'tags', '[]'))), '{}');

  -- Variante existante de cette recette privée : nouvelle version.
  select va.id, va.family_id into v_variant, v_family from public.community_variants va
   where va.author_id = p_author and va.source_recipe_id = p_source_recipe_id;

  if v_variant is null then
    v_family := p_family_id;
    if v_family is null and p_forked_from is not null then
      select va.family_id into v_family from public.community_variants va where va.id = p_forked_from;
    end if;
    if v_family is null or not exists (select 1 from public.community_families f where f.id = v_family) then
      insert into public.community_families (title, title_normalized, tags)
      values (coalesce(nullif(btrim(p_family_title), ''), v_title),
              public.community_normalize(coalesce(nullif(btrim(p_family_title), ''), v_title)), v_tags)
      returning id into v_family;
    end if;
    insert into public.community_variants (family_id, author_id, author_pseudo, source_recipe_id, forked_from_variant_id)
    values (v_family, p_author, (select p.pseudo from public.profiles p where p.id = p_author),
            p_source_recipe_id, p_forked_from)
    returning id into v_variant;
  end if;

  select coalesce(max(v.number), 0) + 1 into v_number from public.community_versions v where v.variant_id = v_variant;
  v_status := case
    when p_ai_score is null or p_ai_score < (v_cfg ->> 'ai_min_score')::numeric then 'AI_REJECTED'
    when v_admin then 'VERIFIED'
    else 'UNVERIFIED'
  end;
  insert into public.community_versions (variant_id, number, content, title, tags, image_path, status,
                                          ai_score, ai_reasons, decided_at)
  values (v_variant, v_number, p_content, v_title, v_tags, p_image_path, v_status, p_ai_score,
          coalesce(p_ai_reasons, '[]'), case when v_status in ('VERIFIED', 'AI_REJECTED') then now() end)
  returning id into v_version;

  -- Les versions plus anciennes encore en attente ne sont plus à relire (la vérifiée reste montrée).
  update public.community_versions v set status = 'SUPERSEDED', decided_at = now()
   where v.variant_id = v_variant and v.id <> v_version and v.status in ('AI_REVIEW', 'UNVERIFIED');

  update public.community_variants set latest_version_id = v_version, updated_at = now() where id = v_variant;
  perform public.community_refresh_variant(v_variant);
  return query select v_variant, v_version, v_status;
end $$;
revoke execute on function public.community_submit_version(uuid, uuid, uuid, uuid, text, jsonb, text, numeric, jsonb)
  from public, anon, authenticated;
