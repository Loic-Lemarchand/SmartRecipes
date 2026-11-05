-- 20261104000005_community_scores.sql
-- Communauté, étape C6 (community.md §2, §3.5, §4) : tâche planifiée (popularité, score des
-- recettes, variante officielle avec marge, confiance des utilisateurs) et fonctions de
-- l'administrateur (signalements, masquer / rétablir, changer le plat d'une variante).

insert into public.community_config (key, value) values ('scoring', '{
  "popularity": {"VIEW": 1, "SAVE": 5, "COOK": 8, "RATING": 3},
  "bayes_c": 5,
  "bayes_default_mean": 3.5,
  "weights": {"ai": 0.3, "stars": 0.35, "approval": 0.15, "trust": 0.2},
  "report_penalty": 0.1,
  "official_margin": 0.05
}'::jsonb)
on conflict (key) do nothing;

-- ---------------------------------------------------------------------------------------------
-- Recalcul (toutes les heures) : rien n'est écrit quand la valeur ne change pas.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_refresh_scores() returns void
language plpgsql security definer set search_path = '' as $$
declare
  v_cfg jsonb; v_c numeric; v_mean numeric; v_margin numeric; v_rating numeric;
  v_today date := (now() at time zone 'utc')::date;
begin
  select value into v_cfg from public.community_config where key = 'scoring';
  v_c := coalesce((v_cfg ->> 'bayes_c')::numeric, 5);
  v_margin := coalesce((v_cfg ->> 'official_margin')::numeric, 0.05);
  v_rating := coalesce((v_cfg -> 'popularity' ->> 'RATING')::numeric, 3);
  select coalesce(avg(r.stars), (v_cfg ->> 'bayes_default_mean')::numeric, 3.5) into v_mean from public.community_ratings r;

  -- 1. Popularité : ajouts, cuisines, vues et notes, sur 2 jours (« aujourd'hui ») et 7 jours.
  with ev as (
    select e.variant_id,
           sum(coalesce((v_cfg -> 'popularity' ->> e.kind)::numeric, 0)) filter (where e.day >= v_today - 1) as d,
           sum(coalesce((v_cfg -> 'popularity' ->> e.kind)::numeric, 0)) as w
      from public.community_events e where e.day >= v_today - 6 group by e.variant_id
  ), rt as (
    select r.variant_id,
           v_rating * count(*) filter (where r.updated_at > now() - interval '2 days') as d,
           v_rating * count(*) as w
      from public.community_ratings r where r.updated_at > now() - interval '7 days' group by r.variant_id
  ), pop as (
    select va.id, coalesce(ev.d, 0) + coalesce(rt.d, 0) as d, coalesce(ev.w, 0) + coalesce(rt.w, 0) as w
      from public.community_variants va
      left join ev on ev.variant_id = va.id
      left join rt on rt.variant_id = va.id
  )
  update public.community_variants va set popularity_day = pop.d, popularity_week = pop.w
    from pop
   where va.id = pop.id and (va.popularity_day <> pop.d or va.popularity_week <> pop.w);

  -- 2. Score de recette (0–1) : avis de l'IA, moyenne bayésienne des étoiles, approbations
  --    pondérées, confiance de l'auteur, moins les signalements ouverts.
  with s as (
    select va.id,
           round(greatest(0, least(1,
               coalesce((v_cfg -> 'weights' ->> 'ai')::numeric, 0.3) * coalesce(v.ai_score, 0.6)
             + coalesce((v_cfg -> 'weights' ->> 'stars')::numeric, 0.35)
                 * (((v_c * v_mean + coalesce(va.rating_avg * va.rating_count, 0)) / (v_c + va.rating_count)) - 1) / 4
             + coalesce((v_cfg -> 'weights' ->> 'approval')::numeric, 0.15)
                 * case when coalesce(v.approve_weight + v.reject_weight, 0) > 0
                        then v.approve_weight / (v.approve_weight + v.reject_weight) else 0.5 end
             + coalesce((v_cfg -> 'weights' ->> 'trust')::numeric, 0.2) * coalesce(p.trust, 0.3)
             - coalesce((v_cfg ->> 'report_penalty')::numeric, 0.1) * least(coalesce(rep.n, 0), 3)
           )), 4) as score
      from public.community_variants va
      left join public.community_versions v on v.id = coalesce(va.current_version_id, va.latest_version_id)
      left join public.profiles p on p.id = va.author_id
      left join (select r.variant_id, count(*) as n from public.community_reports r
                  where r.status = 'OPEN' group by r.variant_id) rep on rep.variant_id = va.id
  )
  update public.community_variants va set score = s.score from s where va.id = s.id and va.score <> s.score;

  -- 3. Variante officielle : la vérifiée au meilleur score ; elle ne change que si une autre la
  --    dépasse de la marge (ou si elle n'est plus vérifiée / est masquée).
  update public.community_families f set official_variant_id = b.id, updated_at = now()
    from (select distinct on (va.family_id) va.family_id, va.id, va.score
            from public.community_variants va
           where va.public_state = 'VERIFIED' and va.hidden_at is null
           order by va.family_id, va.score desc, va.created_at) b
   where f.id = b.family_id and f.official_variant_id is distinct from b.id
     and (not exists (select 1 from public.community_variants c
                       where c.id = f.official_variant_id and c.family_id = f.id
                         and c.public_state = 'VERIFIED' and c.hidden_at is null)
          or b.score > (select c.score from public.community_variants c where c.id = f.official_variant_id) + v_margin);
  update public.community_families f set official_variant_id = null, updated_at = now()
   where f.official_variant_id is not null
     and not exists (select 1 from public.community_variants c
                      where c.id = f.official_variant_id and c.family_id = f.id
                        and c.public_state = 'VERIFIED' and c.hidden_at is null);

  -- 4. Confiance (0,05–0,95, départ 0,3) : chaque élément est plafonné pour qu'un seul événement
  --    ne fasse pas tout basculer. Colonne du serveur : updated_at du profil inchangé.
  perform set_config('smartrecipes.server_write', 'on', true);
  with a as (
    select va.author_id,
           count(distinct v.variant_id) filter (where v.status = 'VERIFIED') as verified,
           count(*) filter (where v.status = 'REJECTED') as rejected,
           count(*) filter (where v.status = 'AI_REJECTED') as ai_rejected
      from public.community_versions v join public.community_variants va on va.id = v.variant_id
     where va.author_id is not null group by va.author_id
  ), rp as (
    select va.author_id, count(*) as accepted
      from public.community_reports r join public.community_variants va on va.id = r.variant_id
     where r.status = 'ACCEPTED' and va.author_id is not null group by va.author_id
  ), rv as (
    select r.reviewer_id,
           count(*) filter (where (r.approve and v.status = 'VERIFIED') or (not r.approve and v.status = 'REJECTED')) as agree,
           count(*) filter (where (r.approve and v.status = 'REJECTED') or (not r.approve and v.status = 'VERIFIED')) as disagree
      from public.community_reviews r join public.community_versions v on v.id = r.version_id
     group by r.reviewer_id
  ), st as (
    select va.author_id, avg(r.stars) as avg, count(*) as n
      from public.community_ratings r join public.community_variants va on va.id = r.variant_id
     where va.author_id is not null group by va.author_id
  ), t as (
    select u.id,
           round(greatest(0.05, least(0.95,
               0.3
             + least(0.3, 0.04 * coalesce(a.verified, 0))
             - 0.05 * coalesce(a.rejected, 0)
             - least(0.1, 0.01 * coalesce(a.ai_rejected, 0))
             - 0.15 * coalesce(rp.accepted, 0)
             + greatest(-0.1, least(0.15, 0.01 * (coalesce(rv.agree, 0) - coalesce(rv.disagree, 0))))
             + case when coalesce(st.n, 0) >= 3 then greatest(-0.1, least(0.1, (st.avg - 3) / 2 * 0.1)) else 0 end
             + 0.05 * least(1, extract(epoch from now() - u.created_at) / (180 * 86400))
           )), 3) as trust
      from auth.users u
      left join a on a.author_id = u.id
      left join rp on rp.author_id = u.id
      left join rv on rv.reviewer_id = u.id
      left join st on st.author_id = u.id
  )
  update public.profiles p set trust = t.trust from t where p.id = t.id and p.trust <> t.trust;
  perform set_config('smartrecipes.server_write', 'off', true);
end $$;
revoke execute on function public.community_refresh_scores() from public, anon, authenticated;

select cron.schedule('smartrecipes-community-scores', '7 * * * *', $$select public.community_refresh_scores();$$);

-- ---------------------------------------------------------------------------------------------
-- Administrateur.
-- ---------------------------------------------------------------------------------------------

-- File des signalements : variantes signalées (ouverts) ou masquées, les plus signalées d'abord.
create or replace function public.community_admin_reports()
returns table (
  variant_id uuid, family_id uuid, family_title text, title text, author_pseudo text, hidden boolean,
  open_reports int, reasons text[], last_note text, last_report_at timestamptz
)
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.community_is_admin((select auth.uid())) then raise exception 'not_admin'; end if;
  return query
    select va.id, f.id, f.title,
           coalesce((select v.title from public.community_versions v where v.id = coalesce(va.current_version_id, va.latest_version_id)), f.title),
           va.author_pseudo, va.hidden_at is not null,
           (select count(*)::int from public.community_reports r where r.variant_id = va.id and r.status = 'OPEN'),
           coalesce((select array_agg(distinct r.reason) from public.community_reports r
                      where r.variant_id = va.id and r.status = 'OPEN'), '{}'),
           (select r.note from public.community_reports r where r.variant_id = va.id and r.note is not null
             order by r.created_at desc limit 1),
           (select max(r.created_at) from public.community_reports r where r.variant_id = va.id)
      from public.community_variants va
      join public.community_families f on f.id = va.family_id
     where va.hidden_at is not null
        or exists (select 1 from public.community_reports r where r.variant_id = va.id and r.status = 'OPEN')
     order by va.hidden_at is not null desc,
              (select count(*) from public.community_reports r where r.variant_id = va.id and r.status = 'OPEN') desc,
              va.updated_at desc
     limit 100;
end $$;
revoke execute on function public.community_admin_reports() from public, anon;
grant execute on function public.community_admin_reports() to authenticated;

-- Rattacher une variante mal classée à un autre plat (existant au même nom, sinon nouveau).
create or replace function public.community_admin_move_variant(p_variant uuid, p_family_title text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare v_old uuid; v_new uuid; v_title text := btrim(coalesce(p_family_title, ''));
begin
  if not public.community_is_admin((select auth.uid())) then raise exception 'not_admin'; end if;
  if char_length(v_title) not between 1 and 200 then raise exception 'invalid_title'; end if;
  select family_id into v_old from public.community_variants where id = p_variant;
  if v_old is null then raise exception 'not_found'; end if;
  select f.id into v_new from public.community_families f
   where f.title_normalized = public.community_normalize(v_title) order by f.variant_count desc limit 1;
  if v_new is null then
    insert into public.community_families (title, title_normalized, tags)
    select v_title, public.community_normalize(v_title), coalesce(v.tags, '{}')
      from public.community_variants va
      left join public.community_versions v on v.id = coalesce(va.current_version_id, va.latest_version_id)
     where va.id = p_variant
    returning id into v_new;
  end if;
  if v_new = v_old then return v_new; end if;
  update public.community_variants set family_id = v_new, updated_at = now() where id = p_variant;
  update public.community_families set official_variant_id = null where id = v_old and official_variant_id = p_variant;
  perform public.community_refresh_variant(p_variant);
  -- Ancien plat : nouveau compte et nouvelle variante officielle (via une variante restante).
  update public.community_families f
     set variant_count = (select count(*) from public.community_variants va
                           where va.family_id = f.id and va.public_state <> 'NONE' and va.hidden_at is null),
         official_variant_id = (select va.id from public.community_variants va
                                 where va.family_id = f.id and va.public_state = 'VERIFIED' and va.hidden_at is null
                                 order by va.score desc, va.created_at limit 1),
         updated_at = now()
   where f.id = v_old;
  return v_new;
end $$;
revoke execute on function public.community_admin_move_variant(uuid, text) from public, anon;
grant execute on function public.community_admin_move_variant(uuid, text) to authenticated;
