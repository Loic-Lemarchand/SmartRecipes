-- 20260301000010_functions.sql
-- Fonctions de quota IA et de gestion des sessions appareil (design §4.6). Toutes security definer,
-- search_path = ''. consume/refund/redeem réservées au service_role ; revoke/register exposées à
-- authenticated et limitées aux lignes de auth.uid().

-- Réserve un import ; renvoie false si le quota utilisateur ou global est atteint.
create or replace function public.consume_ai_quota(p_user uuid, p_user_limit int, p_global_limit int)
returns table (allowed boolean, used int) language plpgsql security definer set search_path = '' as $$
declare v_day date := (now() at time zone 'utc')::date; v_used int; v_global int;
begin
  insert into public.ai_import_quota (user_id, day) values (p_user, v_day) on conflict do nothing;
  insert into public.ai_global_usage (day) values (v_day) on conflict do nothing;
  select q.used_count into v_used from public.ai_import_quota q
   where q.user_id = p_user and q.day = v_day for update;
  select g.used_count into v_global from public.ai_global_usage g where g.day = v_day for update;
  if v_used >= p_user_limit or v_global >= p_global_limit then
    return query select false, v_used; return;
  end if;
  update public.ai_import_quota set used_count = used_count + 1, updated_at = now()
   where user_id = p_user and day = v_day;
  update public.ai_global_usage set used_count = used_count + 1 where day = v_day;
  return query select true, v_used + 1;
end $$;
revoke execute on function public.consume_ai_quota(uuid, int, int) from public, anon, authenticated;

-- Rembourse un import dont l'appel IA a échoué côté serveur.
create or replace function public.refund_ai_quota(p_user uuid) returns void
language sql security definer set search_path = '' as $$
  update public.ai_import_quota set used_count = greatest(0, used_count - 1), updated_at = now()
   where user_id = p_user and day = (now() at time zone 'utc')::date;
  update public.ai_global_usage set used_count = greatest(0, used_count - 1)
   where day = (now() at time zone 'utc')::date;
$$;
revoke execute on function public.refund_ai_quota(uuid) from public, anon, authenticated;

-- Consomme un code appareil : atomique, usage unique, 60 s. Renvoie l'utilisateur ou null.
create or replace function public.redeem_device_link_code(p_code_hash text, p_node_id text)
returns uuid language plpgsql security definer set search_path = '' as $$
declare v_user uuid;
begin
  update public.device_link_codes set used_at = now()
   where code_hash = p_code_hash and used_at is null and expires_at > now()
     and (target_node_id is null or target_node_id = p_node_id)
  returning user_id into v_user;
  return v_user;     -- null : inconnu, expiré, déjà utilisé ou mauvaise montre
end $$;
revoke execute on function public.redeem_device_link_code(text, text) from public, anon, authenticated;

-- Révocation d'une montre depuis le téléphone (EX-64). Appelable par l'utilisateur lui-même.
create or replace function public.revoke_device_session(p_device_session_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare v_session uuid;
begin
  update public.device_sessions
     set revoked_at = now(), updated_at = greatest(now(), updated_at + interval '1 millisecond')
   where id = p_device_session_id and owner_id = auth.uid() and revoked_at is null
  returning auth_session_id into v_session;
  if v_session is not null then
    delete from auth.sessions where id = v_session and user_id = auth.uid();  -- invalide les refresh tokens
  end if;
end $$;
grant execute on function public.revoke_device_session(uuid) to authenticated;

-- Enregistrement (ou ré-enregistrement) de la montre après verifyOtp. SEULE voie d'insertion
-- dans device_sessions.
create or replace function public.register_device_session(p_device_id uuid, p_device_name text)
returns uuid language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := auth.uid();
        v_sid uuid := ((select auth.jwt()) ->> 'session_id')::uuid;
        v_id  uuid;
begin
  if v_uid is null or v_sid is null then
    raise exception 'unauthorized' using errcode = '42501';
  end if;
  if p_device_id is null or p_device_name is null
     or char_length(btrim(p_device_name)) not between 1 and 80 then
    raise exception 'invalid input' using errcode = '22023';
  end if;
  insert into public.device_sessions
    (id, owner_id, device_id, device_name, auth_session_id, last_seen_at, revoked_at, updated_at)
  values (gen_random_uuid(), v_uid, p_device_id, btrim(p_device_name), v_sid, now(), null, now())
  on conflict (owner_id, device_id) do update
    set auth_session_id = excluded.auth_session_id,
        device_name     = excluded.device_name,
        revoked_at      = null,
        deleted_at      = null,
        last_seen_at    = now(),
        updated_at      = greatest(now(), public.device_sessions.updated_at + interval '1 millisecond')
  returning id into v_id;
  return v_id;
end $$;
revoke execute on function public.register_device_session(uuid, text) from public, anon;
grant execute on function public.register_device_session(uuid, text) to authenticated;
