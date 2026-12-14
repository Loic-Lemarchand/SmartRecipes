-- 20261208231400_admin_web.sql
-- Console d'administration web (site-web.md §5, demandé le 2026-12-08).
-- Règles :
--   * chaque fonction appelle public.admin_require() : rôle « admin » ET session de niveau aal2 (code
--     à 6 chiffres validé) ; les écrans d'administration de l'application gardent leur contrôle actuel ;
--   * l'administrateur ne voit jamais le contenu des recettes privées (ni titre, ni ingrédients, ni
--     étapes, ni photo) : uniquement des chiffres. Ce qui est public (Communauté) reste visible ;
--   * chaque action est écrite dans admin_audit_log, jamais modifiable.

-- ---------------------------------------------------------------------------------------------
-- 1. Journal des actions d'administration.
-- ---------------------------------------------------------------------------------------------
create table public.admin_audit_log (
  id          bigint generated always as identity primary key,
  admin_id    uuid references auth.users(id) on delete set null,
  action      text not null check (char_length(action) between 1 and 60),
  target_user uuid,                                   -- sans clé étrangère : garde la trace après suppression
  details     jsonb not null default '{}'::jsonb,
  created_at  timestamptz not null default now()
);
create index admin_audit_log_created_idx on public.admin_audit_log (created_at desc);
create index admin_audit_log_target_idx on public.admin_audit_log (target_user, created_at desc);
alter table public.admin_audit_log enable row level security;
-- Aucune politique : lecture par admin_audit(), écriture par admin_log() seulement.
revoke all on public.admin_audit_log from anon, authenticated;

-- Interdit toute modification ou suppression d'une ligne du journal (même par le rôle de service).
create or replace function public.tg_admin_audit_append_only() returns trigger
language plpgsql set search_path = '' as $$
begin
  raise exception 'audit_append_only' using errcode = '42501';
end $$;
create trigger admin_audit_log_append_only before update or delete on public.admin_audit_log
  for each row execute function public.tg_admin_audit_append_only();

-- ---------------------------------------------------------------------------------------------
-- 2. Verrou : administrateur + code à 6 chiffres (aal2).
-- ---------------------------------------------------------------------------------------------
create or replace function public.admin_require() returns uuid
language plpgsql stable security definer set search_path = '' as $$
declare v_uid uuid := (select auth.uid());
begin
  if v_uid is null
     or not public.community_is_admin(v_uid)
     or coalesce((select auth.jwt()) ->> 'aal', '') <> 'aal2'
     or public.is_suspended(v_uid) then
    raise exception 'not_admin' using errcode = '42501';
  end if;
  return v_uid;
end $$;
revoke execute on function public.admin_require() from public, anon;
grant execute on function public.admin_require() to authenticated;

-- Pour l'écran de connexion : administrateur ? (ne dit rien d'autre ; aal lu dans le jeton côté client).
create or replace function public.admin_whoami() returns boolean
language sql stable security definer set search_path = '' as $$
  select coalesce(public.community_is_admin((select auth.uid())), false)
$$;
revoke execute on function public.admin_whoami() from public, anon;
grant execute on function public.admin_whoami() to authenticated;

-- Écrit une ligne du journal. Appelée par les fonctions ci-dessous et par l'Edge Function « admin ».
create or replace function public.admin_log(p_admin uuid, p_action text, p_target uuid, p_details jsonb)
returns void language sql security definer set search_path = '' as $$
  insert into public.admin_audit_log (admin_id, action, target_user, details)
  values (p_admin, p_action, p_target, coalesce(p_details, '{}'::jsonb));
$$;
revoke execute on function public.admin_log(uuid, text, uuid, jsonb) from public, anon, authenticated;
grant execute on function public.admin_log(uuid, text, uuid, jsonb) to service_role;

-- ---------------------------------------------------------------------------------------------
-- 3. Tableau de bord (chiffres seulement).
-- ---------------------------------------------------------------------------------------------
create or replace function public.admin_dashboard() returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare v jsonb;
begin
  perform public.admin_require();
  select jsonb_build_object(
    'users', (select jsonb_build_object(
        'accounts',  count(*) filter (where not u.is_anonymous),
        'guests',    count(*) filter (where u.is_anonymous),
        'new_7d',    count(*) filter (where not u.is_anonymous and u.created_at > now() - interval '7 days'),
        'new_30d',   count(*) filter (where not u.is_anonymous and u.created_at > now() - interval '30 days'),
        'suspended', (select count(*) from public.profiles p where p.suspended_at is not null),
        'active_7d', (select count(distinct s.user_id) from auth.sessions s
                       where s.updated_at > now() - interval '7 days'))
      from auth.users u),
    'signups_30d', (select coalesce(jsonb_agg(jsonb_build_object('day', d.day, 'n', d.n) order by d.day), '[]')
      from (select g::date as day,
                   (select count(*) from auth.users u
                     where not u.is_anonymous and u.created_at >= g and u.created_at < g + interval '1 day') as n
              from generate_series(current_date - 29, current_date, interval '1 day') g) d),
    'recipes', (select jsonb_build_object(
        'total',    count(*),
        'created',  count(*) filter (where r.origin = 'CREATED'),
        'imported', count(*) filter (where r.origin = 'IMPORTED'),
        'forked',   count(*) filter (where r.origin = 'FORKED'),
        'new_7d',   count(*) filter (where r.created_at > now() - interval '7 days'))
      from public.recipes r where r.deleted_at is null),
    'ai', (select jsonb_build_object(
        'calls_today', count(*) filter (where a.created_at >= current_date),
        'calls_30d',   count(*),
        'cost_30d',    coalesce(round(sum(a.cost_usd), 4), 0),
        'images_30d',  coalesce(sum(a.images), 0),
        'open_reports', (select count(*) from public.ai_reports x where x.status = 'OPEN'))
      from public.ai_usage a where a.created_at > now() - interval '30 days'),
    'ai_30d', (select coalesce(jsonb_agg(jsonb_build_object('day', d.day, 'calls', d.calls, 'cost', d.cost)
                                         order by d.day), '[]')
      from (select g::date as day,
                   (select count(*) from public.ai_usage a
                     where a.created_at >= g and a.created_at < g + interval '1 day') as calls,
                   (select coalesce(round(sum(a.cost_usd), 4), 0) from public.ai_usage a
                     where a.created_at >= g and a.created_at < g + interval '1 day') as cost
              from generate_series(current_date - 29, current_date, interval '1 day') g) d),
    'community', jsonb_build_object(
        'variants',     (select count(*) from public.community_variants va where va.hidden_at is null),
        'hidden',       (select count(*) from public.community_variants va where va.hidden_at is not null),
        'open_reports', (select count(*) from public.community_reports r where r.status = 'OPEN'),
        'versions',     (select coalesce(jsonb_object_agg(s.status, s.n), '{}')
                           from (select v.status, count(*) as n from public.community_versions v group by 1) s)),
    'households', jsonb_build_object(
        'families', (select count(*) from public.households h where h.deleted_at is null and h.kind = 'FAMILY'),
        'groups',   (select count(*) from public.households h where h.deleted_at is null and h.kind = 'GROUP'),
        'members',  (select count(*) from public.household_members m where m.deleted_at is null))
  ) into v;
  return v;
end $$;
revoke execute on function public.admin_dashboard() from public, anon;
grant execute on function public.admin_dashboard() to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 4. Utilisateurs.
-- ---------------------------------------------------------------------------------------------
-- p_filter : all | accounts | guests | suspended | admins.
create or replace function public.admin_users(p_search text, p_filter text, p_limit int, p_offset int)
returns table (
  id uuid, email text, pseudo text, role text, is_anonymous boolean, created_at timestamptz,
  last_sign_in_at timestamptz, last_active_at timestamptz, suspended_at timestamptz, banned_until timestamptz,
  recipes int, ai_calls_30d int, total bigint
)
language plpgsql stable security definer set search_path = '' as $$
declare v_search text := nullif(btrim(coalesce(p_search, '')), '');
        v_filter text := coalesce(p_filter, 'all');
begin
  perform public.admin_require();
  if v_filter not in ('all', 'accounts', 'guests', 'suspended', 'admins') then raise exception 'invalid_filter'; end if;
  return query
    with base as (
      select u.id, u.email::text as email, p.pseudo, coalesce(p.role, 'user') as role, u.is_anonymous,
             u.created_at, u.last_sign_in_at, p.suspended_at, u.banned_until
        from auth.users u
        left join public.profiles p on p.id = u.id
       where (v_search is null
              or u.email ilike '%' || v_search || '%'
              or p.pseudo ilike '%' || v_search || '%'
              or u.id::text = v_search)
         and case v_filter
               when 'accounts'  then not u.is_anonymous
               when 'guests'    then u.is_anonymous
               when 'suspended' then p.suspended_at is not null or u.banned_until > now()
               when 'admins'    then p.role = 'admin'
               else true end
    )
    select b.id, b.email, b.pseudo, b.role, b.is_anonymous, b.created_at, b.last_sign_in_at,
           (select max(s.updated_at) from auth.sessions s where s.user_id = b.id),
           b.suspended_at, b.banned_until,
           (select count(*)::int from public.recipes r where r.owner_id = b.id and r.deleted_at is null),
           (select count(*)::int from public.ai_usage a
             where a.user_id = b.id and a.created_at > now() - interval '30 days'),
           count(*) over ()
      from base b
     order by b.created_at desc
     limit least(greatest(coalesce(p_limit, 50), 1), 200)
     offset greatest(coalesce(p_offset, 0), 0);
end $$;
revoke execute on function public.admin_users(text, text, int, int) from public, anon;
grant execute on function public.admin_users(text, text, int, int) to authenticated;

-- Fiche d'un utilisateur : chiffres, jamais de contenu de recette privée.
create or replace function public.admin_user(p_user uuid) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare v jsonb;
begin
  perform public.admin_require();
  select jsonb_build_object(
    'id', u.id, 'email', u.email, 'pseudo', p.pseudo, 'role', coalesce(p.role, 'user'),
    'is_anonymous', u.is_anonymous, 'created_at', u.created_at, 'last_sign_in_at', u.last_sign_in_at,
    'email_confirmed_at', u.email_confirmed_at, 'banned_until', u.banned_until,
    'suspended_at', p.suspended_at,
    'providers', coalesce(u.raw_app_meta_data -> 'providers', '[]'::jsonb),
    'last_active_at', (select max(s.updated_at) from auth.sessions s where s.user_id = u.id),
    'sessions', (select count(*) from auth.sessions s where s.user_id = u.id),
    'language', (select pr.language from public.user_preferences pr where pr.owner_id = u.id),
    'counts', jsonb_build_object(
      'recipes',       (select count(*) from public.recipes r where r.owner_id = u.id and r.deleted_at is null),
      'imported',      (select count(*) from public.recipes r where r.owner_id = u.id and r.deleted_at is null
                          and r.origin = 'IMPORTED'),
      'collections',   (select count(*) from public.collections c where c.owner_id = u.id and c.deleted_at is null),
      'shopping_items',(select count(*) from public.shopping_items s where s.owner_id = u.id and s.deleted_at is null),
      'cooked',        (select count(*) from public.cook_events e where e.owner_id = u.id),
      'devices',       (select count(*) from public.device_sessions d where d.owner_id = u.id and d.revoked_at is null),
      'community_variants', (select count(*) from public.community_variants va where va.author_id = u.id),
      'reports_against',    (select count(*) from public.community_reports r
                               join public.community_variants va on va.id = r.variant_id
                              where va.author_id = u.id and r.status = 'OPEN'),
      'families', (select count(*) from public.household_members m where m.user_id = u.id
                     and m.deleted_at is null and m.kind = 'FAMILY'),
      'groups',   (select count(*) from public.household_members m where m.user_id = u.id
                     and m.deleted_at is null and m.kind = 'GROUP')),
    'ai', jsonb_build_object(
      'today',     (select coalesce(q.used_count, 0) from public.ai_import_quota q
                     where q.user_id = u.id and q.day = (now() at time zone 'utc')::date),
      'images_today', (select coalesce(q.images_used, 0) from public.ai_import_quota q
                     where q.user_id = u.id and q.day = (now() at time zone 'utc')::date),
      'calls_30d', (select count(*) from public.ai_usage a
                     where a.user_id = u.id and a.created_at > now() - interval '30 days'),
      'cost_30d',  (select coalesce(round(sum(a.cost_usd), 4), 0) from public.ai_usage a
                     where a.user_id = u.id and a.created_at > now() - interval '30 days'),
      'cost_total',(select coalesce(round(sum(a.cost_usd), 4), 0) from public.ai_usage a where a.user_id = u.id)),
    'audit', (select coalesce(jsonb_agg(jsonb_build_object('action', l.action, 'at', l.created_at,
                                                             'details', l.details) order by l.created_at desc), '[]')
                from (select * from public.admin_audit_log l where l.target_user = u.id
                       order by l.created_at desc limit 20) l)
  ) into v
  from auth.users u left join public.profiles p on p.id = u.id
  where u.id = p_user;
  if v is null then raise exception 'not_found'; end if;
  return v;
end $$;
revoke execute on function public.admin_user(uuid) from public, anon;
grant execute on function public.admin_user(uuid) to authenticated;

-- Suspendre de la Communauté (masque ses publications) ou rétablir. Jamais un administrateur.
create or replace function public.admin_set_suspended(p_user uuid, p_suspend boolean, p_note text)
returns void language plpgsql security definer set search_path = '' as $$
declare v_admin uuid := public.admin_require(); v_variant uuid;
begin
  if not exists (select 1 from public.profiles p where p.id = p_user) then raise exception 'not_found'; end if;
  if public.community_is_admin(p_user) then raise exception 'not_allowed'; end if;
  perform set_config('smartrecipes.server_write', 'on', true);
  update public.profiles set suspended_at = case when p_suspend then coalesce(suspended_at, now()) end,
                             updated_at = now()
   where id = p_user;
  if p_suspend then
    for v_variant in
      select va.id from public.community_variants va where va.author_id = p_user and va.hidden_at is null
    loop
      update public.community_variants set hidden_at = now(), updated_at = now() where id = v_variant;
      perform public.community_refresh_variant(v_variant);
    end loop;
  end if;
  perform public.admin_log(v_admin, case when p_suspend then 'user.suspend' else 'user.unsuspend' end, p_user,
                           jsonb_build_object('note', left(p_note, 500)));
end $$;
revoke execute on function public.admin_set_suspended(uuid, boolean, text) from public, anon;
grant execute on function public.admin_set_suspended(uuid, boolean, text) to authenticated;

-- Remet à zéro le quota IA du jour (texte et images).
create or replace function public.admin_reset_ai_quota(p_user uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare v_admin uuid := public.admin_require();
begin
  update public.ai_import_quota set used_count = 0, images_used = 0, updated_at = now()
   where user_id = p_user and day = (now() at time zone 'utc')::date;
  perform public.admin_log(v_admin, 'user.reset_ai_quota', p_user, '{}'::jsonb);
end $$;
revoke execute on function public.admin_reset_ai_quota(uuid) from public, anon;
grant execute on function public.admin_reset_ai_quota(uuid) to authenticated;

-- Déconnecte l'utilisateur de tous ses appareils (téléphone, montre, web).
create or replace function public.admin_sign_out_user(p_user uuid) returns int
language plpgsql security definer set search_path = '' as $$
declare v_admin uuid := public.admin_require(); v_n int;
begin
  if p_user = v_admin then raise exception 'not_allowed'; end if;
  delete from auth.sessions where user_id = p_user;
  get diagnostics v_n = row_count;
  perform public.admin_log(v_admin, 'user.sign_out', p_user, jsonb_build_object('sessions', v_n));
  return v_n;
end $$;
revoke execute on function public.admin_sign_out_user(uuid) from public, anon;
grant execute on function public.admin_sign_out_user(uuid) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 5. Communauté (contenu public) : mêmes actions que l'écran de l'application, journalisées.
-- ---------------------------------------------------------------------------------------------
create or replace function public.admin_community_reports()
returns table (
  variant_id uuid, family_id uuid, family_title text, title text, author_pseudo text, hidden boolean,
  open_reports int, reasons text[], last_note text, last_report_at timestamptz
)
language plpgsql stable security definer set search_path = '' as $$
begin
  perform public.admin_require();
  return query select * from public.community_admin_reports();
end $$;
revoke execute on function public.admin_community_reports() from public, anon;
grant execute on function public.admin_community_reports() to authenticated;

create or replace function public.admin_community_set_hidden(p_variant uuid, p_hidden boolean) returns void
language plpgsql security definer set search_path = '' as $$
declare v_admin uuid := public.admin_require();
begin
  perform public.community_admin_set_hidden(p_variant, p_hidden);
  perform public.admin_log(v_admin, case when p_hidden then 'community.hide' else 'community.unhide' end,
                           (select va.author_id from public.community_variants va where va.id = p_variant),
                           jsonb_build_object('variant', p_variant));
end $$;
revoke execute on function public.admin_community_set_hidden(uuid, boolean) from public, anon;
grant execute on function public.admin_community_set_hidden(uuid, boolean) to authenticated;

-- Réglages de la Communauté (clés existantes seulement).
create or replace function public.admin_community_config() returns jsonb
language plpgsql stable security definer set search_path = '' as $$
begin
  perform public.admin_require();
  return (select coalesce(jsonb_object_agg(c.key, c.value), '{}') from public.community_config c);
end $$;
revoke execute on function public.admin_community_config() from public, anon;
grant execute on function public.admin_community_config() to authenticated;

create or replace function public.admin_set_community_config(p_key text, p_value jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare v_admin uuid := public.admin_require(); v_old jsonb;
begin
  select c.value into v_old from public.community_config c where c.key = p_key;
  if v_old is null then raise exception 'not_found'; end if;
  if jsonb_typeof(p_value) is distinct from jsonb_typeof(v_old) then raise exception 'invalid_value'; end if;
  update public.community_config set value = p_value, updated_at = now() where key = p_key;
  perform public.admin_log(v_admin, 'community.config', null,
                           jsonb_build_object('key', p_key, 'old', v_old, 'new', p_value));
end $$;
revoke execute on function public.admin_set_community_config(text, jsonb) from public, anon;
grant execute on function public.admin_set_community_config(text, jsonb) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 6. IA : usage et signalements de réponses (l'extrait signalé est envoyé volontairement par l'utilisateur).
-- ---------------------------------------------------------------------------------------------
create or replace function public.admin_ai_usage(p_days int)
returns table (day date, provider text, fn text, calls bigint, images bigint, cost_usd numeric)
language plpgsql stable security definer set search_path = '' as $$
begin
  perform public.admin_require();
  return query
    select a.created_at::date, a.provider, a.fn, count(*), coalesce(sum(a.images), 0)::bigint,
           round(sum(a.cost_usd), 4)
      from public.ai_usage a
     where a.created_at > now() - make_interval(days => least(greatest(coalesce(p_days, 30), 1), 365))
     group by 1, 2, 3
     order by 1 desc, 6 desc;
end $$;
revoke execute on function public.admin_ai_usage(int) from public, anon;
grant execute on function public.admin_ai_usage(int) to authenticated;

create or replace function public.admin_ai_reports(p_status text)
returns table (id uuid, user_id uuid, kind text, reason text, excerpt text, note text, status text,
               created_at timestamptz)
language plpgsql stable security definer set search_path = '' as $$
begin
  perform public.admin_require();
  return query
    select r.id, r.user_id, r.kind, r.reason, r.excerpt, r.note, r.status, r.created_at
      from public.ai_reports r
     where p_status is null or r.status = p_status
     order by r.created_at desc
     limit 200;
end $$;
revoke execute on function public.admin_ai_reports(text) from public, anon;
grant execute on function public.admin_ai_reports(text) to authenticated;

create or replace function public.admin_ai_report_done(p_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare v_admin uuid := public.admin_require(); v_user uuid;
begin
  update public.ai_reports set status = 'DONE' where id = p_id returning user_id into v_user;
  if not found then raise exception 'not_found'; end if;
  perform public.admin_log(v_admin, 'ai.report_done', v_user, jsonb_build_object('report', p_id));
end $$;
revoke execute on function public.admin_ai_report_done(uuid) from public, anon;
grant execute on function public.admin_ai_report_done(uuid) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 7. Journal.
-- ---------------------------------------------------------------------------------------------
create or replace function public.admin_audit(p_limit int, p_before bigint)
returns table (id bigint, created_at timestamptz, admin_email text, action text, target_user uuid,
               target_email text, details jsonb)
language plpgsql stable security definer set search_path = '' as $$
begin
  perform public.admin_require();
  return query
    select l.id, l.created_at, a.email::text, l.action, l.target_user, t.email::text, l.details
      from public.admin_audit_log l
      left join auth.users a on a.id = l.admin_id
      left join auth.users t on t.id = l.target_user
     where p_before is null or l.id < p_before
     order by l.id desc
     limit least(greatest(coalesce(p_limit, 100), 1), 500);
end $$;
revoke execute on function public.admin_audit(int, bigint) from public, anon;
grant execute on function public.admin_audit(int, bigint) to authenticated;
