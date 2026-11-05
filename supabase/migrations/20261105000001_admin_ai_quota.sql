-- 20261105000001_admin_ai_quota.sql
-- Pas de limite IA pour l'administrateur (demandé le 2026-11-05). Ses appels sont toujours comptés
-- (suivi de l'usage, remboursement en cas d'échec), mais ni la limite quotidienne par utilisateur ni
-- le garde-fou global ne le bloquent. Les autres utilisateurs gardent les mêmes limites.

create or replace function public.consume_ai_quota(p_user uuid, p_user_limit int, p_global_limit int)
returns table (allowed boolean, used int) language plpgsql security definer set search_path = '' as $$
declare v_day date := (now() at time zone 'utc')::date; v_used int; v_global int;
        v_admin boolean := public.community_is_admin(p_user);
begin
  insert into public.ai_import_quota (user_id, day) values (p_user, v_day) on conflict do nothing;
  insert into public.ai_global_usage (day) values (v_day) on conflict do nothing;
  select q.used_count into v_used from public.ai_import_quota q
   where q.user_id = p_user and q.day = v_day for update;
  select g.used_count into v_global from public.ai_global_usage g where g.day = v_day for update;
  if not v_admin and (v_used >= p_user_limit or v_global >= p_global_limit) then
    return query select false, v_used; return;
  end if;
  update public.ai_import_quota set used_count = used_count + 1, updated_at = now()
   where user_id = p_user and day = v_day;
  update public.ai_global_usage set used_count = used_count + 1 where day = v_day;
  return query select true, v_used + 1;
end $$;
revoke execute on function public.consume_ai_quota(uuid, int, int) from public, anon, authenticated;
