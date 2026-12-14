-- 20260301000011_cron.sql
-- Purge physique quotidienne (design §4.5). pg_cron, 03:17 UTC.

create or replace function public.purge_expired() returns void
language plpgsql security definer set search_path = '' as $$
declare v_cutoff timestamptz := now() - interval '90 days';
begin
  perform set_config('smartrecipes.server_write', 'on', true);

  -- Suppression physique des tombstones de plus de 90 jours (enfants d'abord).
  delete from public.ingredients        where deleted_at < v_cutoff;
  delete from public.steps              where deleted_at < v_cutoff;
  delete from public.collection_recipes where deleted_at < v_cutoff;
  delete from public.user_recipe_state  where deleted_at < v_cutoff;
  delete from public.shopping_items     where deleted_at < v_cutoff;
  delete from public.cook_events        where deleted_at < v_cutoff;
  delete from public.collections        where deleted_at < v_cutoff;
  delete from public.shopping_lists     where deleted_at < v_cutoff;
  delete from public.recipes            where deleted_at < v_cutoff;
  delete from public.device_sessions    where deleted_at < v_cutoff;
  delete from public.profiles           where deleted_at < v_cutoff;
  delete from public.user_preferences   where deleted_at < v_cutoff;

  -- Codes appareil de plus de 24 h et quotas de plus de 7 jours.
  delete from public.device_link_codes where created_at < now() - interval '24 hours';
  delete from public.ai_import_quota    where day < (now() at time zone 'utc')::date - 7;

  -- Révocation des montres inactives depuis plus de 90 jours (§4.6, D-19).
  update public.device_sessions
     set revoked_at = now(), updated_at = greatest(now(), updated_at + interval '1 millisecond')
   where revoked_at is null and last_seen_at < v_cutoff;
  delete from auth.sessions s
   using public.device_sessions d
   where d.auth_session_id = s.id and d.revoked_at is not null and d.last_seen_at < v_cutoff;

  perform set_config('smartrecipes.server_write', 'off', true);
end $$;
revoke execute on function public.purge_expired() from public, anon, authenticated;

-- Planification quotidienne (03:17 UTC).
select cron.schedule('smartrecipes-purge', '17 3 * * *', $$select public.purge_expired();$$);
