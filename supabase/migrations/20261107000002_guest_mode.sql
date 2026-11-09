-- 20261107000002_guest_mode.sql
-- Application utilisable sans compte (demandé le 2026-11-07) : au premier lancement, l'application
-- crée un utilisateur ANONYME (Supabase) ; toutes les fonctions marchent, avec un quota d'IA réduit.
-- Réservé aux comptes : publier, noter, vérifier, signaler, montre (synchronisation entre appareils).
-- Un invité qui se connecte à un compte existant y fusionne ses données (`merge_guest`).

-- Vrai si la requête vient d'un utilisateur anonyme (claim `is_anonymous` du JWT).
create or replace function public.is_guest() returns boolean
language sql stable set search_path = '' as $$
  select coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false)
$$;

-- Avis, notes et signalements : comptes seulement (même via les fonctions SECURITY DEFINER,
-- qui lisent le JWT de la requête).
create or replace function public.tg_account_required() returns trigger
language plpgsql set search_path = '' as $$
begin
  if public.is_guest() then
    raise exception 'account_required' using errcode = 'P0001';
  end if;
  return new;
end $$;

create trigger community_reviews_account_required before insert on public.community_reviews
  for each row execute function public.tg_account_required();
create trigger community_ratings_account_required before insert or update on public.community_ratings
  for each row execute function public.tg_account_required();
create trigger community_reports_account_required before insert on public.community_reports
  for each row execute function public.tg_account_required();

/*
 * Fusion des données d'un invité dans le compte où il vient de se connecter (fonction Edge
 * `merge-guest`, rôle de service ; les photos sont déplacées par la fonction avant cet appel).
 * Lignes réattribuées sans toucher à updated_at (server_write) : synced_at avance, les appareils
 * du compte les tirent. États de recette : id déterministe recalculé pour le nouveau propriétaire
 * (UUID v5, comme DeterministicIds côté application). Préférences : celles du compte restent ;
 * le frigo de l'invité s'y ajoute. Renvoie le nombre de recettes fusionnées.
 */
create or replace function public.merge_guest(p_guest uuid, p_user uuid)
returns int language plpgsql security definer set search_path = '' as $$
declare v_recipes int;
begin
  if p_guest = p_user then raise exception 'same_user' using errcode = 'P0001'; end if;
  if not exists (select 1 from auth.users where id = p_guest and is_anonymous) then
    raise exception 'not_a_guest' using errcode = 'P0001';
  end if;
  if exists (select 1 from auth.users where id = p_user and is_anonymous) then
    raise exception 'target_is_guest' using errcode = 'P0001';
  end if;
  perform set_config('smartrecipes.server_write', 'on', true);

  update public.recipes set owner_id = p_user,
         image_path = case when image_path like p_guest::text || '/%'
                           then p_user::text || substr(image_path, length(p_guest::text) + 1) else image_path end,
         thumb_path = case when thumb_path like p_guest::text || '/%'
                           then p_user::text || substr(thumb_path, length(p_guest::text) + 1) else thumb_path end
   where owner_id = p_guest;
  get diagnostics v_recipes = row_count;
  update public.ingredients        set owner_id = p_user where owner_id = p_guest;
  update public.steps              set owner_id = p_user where owner_id = p_guest;
  update public.collections        set owner_id = p_user where owner_id = p_guest;
  update public.collection_recipes set owner_id = p_user where owner_id = p_guest;
  update public.shopping_lists     set owner_id = p_user where owner_id = p_guest;
  update public.shopping_items     set owner_id = p_user where owner_id = p_guest;
  update public.cook_events        set owner_id = p_user where owner_id = p_guest;
  update public.user_recipe_state
     set owner_id = p_user,
         id = extensions.uuid_generate_v5(
           '3f6c2a1e-8b4d-4c7a-9e21-5d0b7f9a6c13'::uuid, p_user::text || ':' || recipe_id::text)
   where owner_id = p_guest;

  -- Frigo de l'invité ajouté à celui du compte (200 aliments au plus, sans doublon).
  update public.user_preferences u
     set fridge_items = (
           select coalesce(array_agg(item order by first_seen), '{}')
             from (select item, min(pos) as first_seen
                     from unnest(u.fridge_items || g.fridge_items) with ordinality as t(item, pos)
                    group by item
                    order by min(pos)
                    limit 200) merged
         ),
         updated_at = greatest(now(), u.updated_at + interval '1 millisecond')
    from public.user_preferences g
   where u.owner_id = p_user and g.owner_id = p_guest and cardinality(g.fridge_items) > 0;

  perform set_config('smartrecipes.server_write', 'off', true);
  return v_recipes;
end $$;
revoke execute on function public.merge_guest(uuid, uuid) from public, anon, authenticated;

-- Invités inactifs depuis plus de 180 jours : supprimés (leurs données partent en cascade).
select cron.schedule(
  'smartrecipes-guest-purge',
  '37 3 * * *',
  $$delete from auth.users u
     where u.is_anonymous
       and coalesce(u.last_sign_in_at, u.created_at) < now() - interval '180 days'
       and not exists (
         select 1 from auth.sessions s
          where s.user_id = u.id and coalesce(s.refreshed_at, s.updated_at) > now() - interval '180 days'
       );$$
);
