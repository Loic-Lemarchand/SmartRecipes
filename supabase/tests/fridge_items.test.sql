-- fridge_items.test.sql — « Mon frigo » enregistré dans user_preferences, visible du seul propriétaire.
begin;
select plan(5);

insert into auth.users (id, aud, role, email) values
  ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev'),
  ('22222222-2222-4222-8222-222222222222', 'authenticated', 'authenticated', 'b@t.dev')
on conflict (id) do nothing;

select is(
  (select fridge_items from public.user_preferences where owner_id = '11111111-1111-4111-8111-111111111111'),
  '{}'::text[], 'Frigo vide par défaut');

set local role authenticated;
select set_config('request.jwt.claims',
  '{"sub":"11111111-1111-4111-8111-111111111111","role":"authenticated"}', true);

-- (1) Le propriétaire enregistre son frigo (UPSERT partiel comme l'application).
insert into public.user_preferences (id, owner_id, fridge_items, updated_at)
values ('11111111-1111-4111-8111-111111111111', '11111111-1111-4111-8111-111111111111',
        array['oeufs', 'tomates'], now() + interval '1 min')
on conflict (id) do update set fridge_items = excluded.fridge_items, updated_at = excluded.updated_at;
select is(
  (select fridge_items from public.user_preferences where owner_id = '11111111-1111-4111-8111-111111111111'),
  array['oeufs', 'tomates'], 'Frigo enregistré par son propriétaire');

-- (2) Les autres préférences ne bougent pas.
select is(
  (select unit_system from public.user_preferences where owner_id = '11111111-1111-4111-8111-111111111111'),
  'METRIC', 'Unités inchangées');

-- (3) Plus de 200 aliments refusés.
select throws_ok(
  $$update public.user_preferences
       set fridge_items = array(select 'a' || g from generate_series(1, 201) g),
           updated_at = now() + interval '2 min'
     where owner_id = '11111111-1111-4111-8111-111111111111'$$,
  '23514', null, 'Au plus 200 aliments');

-- (4) Un autre utilisateur ne voit pas ce frigo.
select set_config('request.jwt.claims',
  '{"sub":"22222222-2222-4222-8222-222222222222","role":"authenticated"}', true);
select is(
  (select count(*)::int from public.user_preferences where owner_id = '11111111-1111-4111-8111-111111111111'),
  0, 'Frigo invisible des autres utilisateurs');

select finish();
rollback;
