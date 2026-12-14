-- 20260301000013_rls.sql
-- Policies RLS (design §5.1, §5.2). La RLS est activée dès la création de chaque table ; ce fichier
-- ne contient que les policies et les privilèges de colonnes. Une policy par opération, rôle
-- authenticated uniquement (anon n'a aucun accès). Pas de policy DELETE (soft delete obligatoire).

-- ---------------------------------------------------------------------------
-- recipes
-- ---------------------------------------------------------------------------
create policy recipes_select_own on public.recipes for select to authenticated
  using (owner_id = (select auth.uid()));
create policy recipes_insert_own on public.recipes for insert to authenticated
  with check (owner_id = (select auth.uid()));
create policy recipes_update_own on public.recipes for update to authenticated
  using (owner_id = (select auth.uid())) with check (owner_id = (select auth.uid()));

-- ---------------------------------------------------------------------------
-- ingredients (parent : recipes)
-- ---------------------------------------------------------------------------
create policy ingredients_select_own on public.ingredients for select to authenticated
  using (owner_id = (select auth.uid()));
create policy ingredients_insert_own on public.ingredients for insert to authenticated
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));
create policy ingredients_update_own on public.ingredients for update to authenticated
  using (owner_id = (select auth.uid()))
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));

-- ---------------------------------------------------------------------------
-- steps (parent : recipes)
-- ---------------------------------------------------------------------------
create policy steps_select_own on public.steps for select to authenticated
  using (owner_id = (select auth.uid()));
create policy steps_insert_own on public.steps for insert to authenticated
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));
create policy steps_update_own on public.steps for update to authenticated
  using (owner_id = (select auth.uid()))
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));

-- ---------------------------------------------------------------------------
-- collections
-- ---------------------------------------------------------------------------
create policy collections_select_own on public.collections for select to authenticated
  using (owner_id = (select auth.uid()));
create policy collections_insert_own on public.collections for insert to authenticated
  with check (owner_id = (select auth.uid()));
create policy collections_update_own on public.collections for update to authenticated
  using (owner_id = (select auth.uid())) with check (owner_id = (select auth.uid()));

-- ---------------------------------------------------------------------------
-- collection_recipes (parents : collections ET recipes)
-- ---------------------------------------------------------------------------
create policy collection_recipes_select_own on public.collection_recipes for select to authenticated
  using (owner_id = (select auth.uid()));
create policy collection_recipes_insert_own on public.collection_recipes for insert to authenticated
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.collections c where c.id = collection_id and c.owner_id = (select auth.uid()))
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));
create policy collection_recipes_update_own on public.collection_recipes for update to authenticated
  using (owner_id = (select auth.uid()))
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.collections c where c.id = collection_id and c.owner_id = (select auth.uid()))
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));

-- ---------------------------------------------------------------------------
-- shopping_lists
-- ---------------------------------------------------------------------------
create policy shopping_lists_select_own on public.shopping_lists for select to authenticated
  using (owner_id = (select auth.uid()));
create policy shopping_lists_insert_own on public.shopping_lists for insert to authenticated
  with check (owner_id = (select auth.uid()));
create policy shopping_lists_update_own on public.shopping_lists for update to authenticated
  using (owner_id = (select auth.uid())) with check (owner_id = (select auth.uid()));

-- ---------------------------------------------------------------------------
-- shopping_items (parent : shopping_lists)
-- ---------------------------------------------------------------------------
create policy shopping_items_select_own on public.shopping_items for select to authenticated
  using (owner_id = (select auth.uid()));
create policy shopping_items_insert_own on public.shopping_items for insert to authenticated
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.shopping_lists l where l.id = list_id and l.owner_id = (select auth.uid())));
create policy shopping_items_update_own on public.shopping_items for update to authenticated
  using (owner_id = (select auth.uid()))
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.shopping_lists l where l.id = list_id and l.owner_id = (select auth.uid())));

-- ---------------------------------------------------------------------------
-- user_recipe_state (parent : recipes)
-- ---------------------------------------------------------------------------
create policy user_recipe_state_select_own on public.user_recipe_state for select to authenticated
  using (owner_id = (select auth.uid()));
create policy user_recipe_state_insert_own on public.user_recipe_state for insert to authenticated
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));
create policy user_recipe_state_update_own on public.user_recipe_state for update to authenticated
  using (owner_id = (select auth.uid()))
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));

-- ---------------------------------------------------------------------------
-- cook_events (parent : recipes)
-- ---------------------------------------------------------------------------
create policy cook_events_select_own on public.cook_events for select to authenticated
  using (owner_id = (select auth.uid()));
create policy cook_events_insert_own on public.cook_events for insert to authenticated
  with check (owner_id = (select auth.uid())
    and exists (select 1 from public.recipes r where r.id = recipe_id and r.owner_id = (select auth.uid())));
create policy cook_events_update_own on public.cook_events for update to authenticated
  using (owner_id = (select auth.uid()))
  with check (owner_id = (select auth.uid()));

-- ---------------------------------------------------------------------------
-- user_preferences
-- ---------------------------------------------------------------------------
create policy user_preferences_select_own on public.user_preferences for select to authenticated
  using (owner_id = (select auth.uid()));
create policy user_preferences_insert_own on public.user_preferences for insert to authenticated
  with check (owner_id = (select auth.uid()));
create policy user_preferences_update_own on public.user_preferences for update to authenticated
  using (owner_id = (select auth.uid())) with check (owner_id = (select auth.uid()));

-- ---------------------------------------------------------------------------
-- profiles : lecture et PATCH de sa ligne ; insertion par trigger uniquement (jamais d'UPSERT).
-- ---------------------------------------------------------------------------
create policy profiles_select_own on public.profiles for select to authenticated
  using (id = (select auth.uid()));
create policy profiles_update_own on public.profiles for update to authenticated
  using (id = (select auth.uid())) with check (id = (select auth.uid()));
revoke insert, update on public.profiles from authenticated;
grant update (pseudo, avatar_url, bio, updated_at) on public.profiles to authenticated;

-- ---------------------------------------------------------------------------
-- device_sessions : insertion/ré-enregistrement via register_device_session() uniquement ;
-- la montre peut seulement mettre à jour last_seen_at / s'auto-révoquer sur SA ligne.
-- ---------------------------------------------------------------------------
create policy device_sessions_select_own on public.device_sessions for select to authenticated
  using (owner_id = (select auth.uid()));
create policy device_sessions_update_self on public.device_sessions for update to authenticated
  using (owner_id = (select auth.uid()) and revoked_at is null
    and auth_session_id = ((select auth.jwt()) ->> 'session_id')::uuid)
  with check (owner_id = (select auth.uid()));
revoke insert, update on public.device_sessions from authenticated;
grant update (last_seen_at, revoked_at, updated_at) on public.device_sessions to authenticated;

-- Tables serveur : RLS activée en 0008 sans policy => inaccessibles aux clients (service_role seul).
