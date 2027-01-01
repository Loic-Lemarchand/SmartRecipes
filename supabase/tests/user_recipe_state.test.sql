-- user_recipe_state.test.sql — l'étape 1 d'ENSURE_THEN_PATCH (INSERT ON CONFLICT DO NOTHING)
-- n'écrase jamais une ligne existante (design §7.2).
-- Ids de test au préfixe …9 : seed.sql (appliqué par supabase start / db reset) utilise …1.
begin;
select plan(3);

insert into auth.users (id, aud, role, email)
values ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev')
on conflict (id) do nothing;

insert into public.recipes (id, owner_id, origin, title)
values ('aaaaaaa9-0000-4000-8000-000000000001',
        '11111111-1111-4111-8111-111111111111', 'CREATED', 'R');

-- id déterministe = uuid_generate_v5(owner:recipe).
-- Ligne existante avec des notes personnelles posées sur le téléphone.
insert into public.user_recipe_state (id, owner_id, recipe_id, personal_notes, personal_rating)
values (extensions.uuid_generate_v5('3f6c2a1e-8b4d-4c7a-9e21-5d0b7f9a6c13',
          '11111111-1111-4111-8111-111111111111' || ':' || 'aaaaaaa9-0000-4000-8000-000000000001'),
        '11111111-1111-4111-8111-111111111111', 'aaaaaaa9-0000-4000-8000-000000000001',
        'mes notes', 5);

-- Étape 1 d'ENSURE_THEN_PATCH (depuis la montre) : INSERT ligne par défaut ON CONFLICT DO NOTHING.
insert into public.user_recipe_state (id, owner_id, recipe_id)
values (extensions.uuid_generate_v5('3f6c2a1e-8b4d-4c7a-9e21-5d0b7f9a6c13',
          '11111111-1111-4111-8111-111111111111' || ':' || 'aaaaaaa9-0000-4000-8000-000000000001'),
        '11111111-1111-4111-8111-111111111111', 'aaaaaaa9-0000-4000-8000-000000000001')
on conflict (id) do nothing;

-- Les notes et la note personnelle existantes ne sont PAS écrasées.
select is(
  (select personal_notes from public.user_recipe_state
    where recipe_id = 'aaaaaaa9-0000-4000-8000-000000000001'),
  'mes notes', 'personal_notes conservée (ON CONFLICT DO NOTHING)');
select is(
  (select personal_rating from public.user_recipe_state
    where recipe_id = 'aaaaaaa9-0000-4000-8000-000000000001'),
  5::smallint, 'personal_rating conservée');

-- Épingle « à faire » : écrite seule, sans toucher au reste.
update public.user_recipe_state set pinned_at = '2027-01-01T18:00:00Z', updated_at = now() + interval '1 second'
 where recipe_id = 'aaaaaaa9-0000-4000-8000-000000000001';
select results_eq(
  $$ select pinned_at, personal_notes from public.user_recipe_state
      where recipe_id = 'aaaaaaa9-0000-4000-8000-000000000001' $$,
  $$ values ('2027-01-01T18:00:00Z'::timestamptz, 'mes notes') $$, 'recette épinglée, notes conservées');

select finish();
rollback;
