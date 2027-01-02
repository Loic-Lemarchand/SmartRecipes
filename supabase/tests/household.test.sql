-- household.test.sql — partage famille / groupe (S28, partage-foyer.md, migration 20261208054442).
-- Alice (A) crée une famille, Bob (B) la rejoint par code ; Chloé (C) reste dehors ; Gaston (G) est invité.
begin;
select plan(49);

insert into auth.users (id, aud, role, email, is_anonymous) values
  ('a5000000-0000-4000-8000-00000000000a', 'authenticated', 'authenticated', 'a@t.dev', false),
  ('b5000000-0000-4000-8000-00000000000b', 'authenticated', 'authenticated', 'b@t.dev', false),
  ('c5000000-0000-4000-8000-00000000000c', 'authenticated', 'authenticated', 'c@t.dev', false),
  ('95000000-0000-4000-8000-000000000009', 'authenticated', 'authenticated', null, true);
update public.profiles set pseudo = 'Alice', updated_at = clock_timestamp() where id = 'a5000000-0000-4000-8000-00000000000a';

-- Mise en place (postgres) : liste d'Alice avec un article, recette d'Alice, liste de Bob.
insert into public.shopping_lists (id, owner_id, name) values
  ('15000000-0000-4000-8000-00000000000a', 'a5000000-0000-4000-8000-00000000000a', 'Courses'),
  ('15000000-0000-4000-8000-00000000000b', 'b5000000-0000-4000-8000-00000000000b', 'Perso Bob');
insert into public.shopping_items (id, list_id, owner_id, name) values
  ('25000000-0000-4000-8000-000000000001', '15000000-0000-4000-8000-00000000000a',
   'a5000000-0000-4000-8000-00000000000a', 'Lait');
insert into public.recipes (id, owner_id, origin, title) values
  ('35000000-0000-4000-8000-00000000000a', 'a5000000-0000-4000-8000-00000000000a', 'CREATED', 'Gratin d''Alice');
insert into public.steps (id, recipe_id, owner_id, position, text)
  values ('45000000-0000-4000-8000-000000000001', '35000000-0000-4000-8000-00000000000a',
          'a5000000-0000-4000-8000-00000000000a', 0, 'Cuire.');

create temp table t (k text primary key, v text);
grant all on t to authenticated;

create function pg_temp.as_user(p uuid, p_anon boolean default false) returns void language sql as $$
  select set_config('request.jwt.claims',
    json_build_object('sub', p, 'role', 'authenticated', 'is_anonymous', p_anon)::text, true);
$$;

set local role authenticated;

-- Invité : refusé.
select pg_temp.as_user('95000000-0000-4000-8000-000000000009', true);
select throws_ok($$select public.create_household('FAMILY', 'X')$$, 'P0001', 'account_required',
  'un invité ne crée pas de famille');

-- Alice crée sa famille : sa liste devient celle de la famille.
select pg_temp.as_user('a5000000-0000-4000-8000-00000000000a');
insert into t select 'fam', public.create_household('FAMILY', '  Les Martin  ');
select is((select name from public.households where id = (select v::uuid from t where k = 'fam')),
  'Les Martin', 'nom nettoyé');
select is((select role from public.household_members where user_id = 'a5000000-0000-4000-8000-00000000000a'),
  'OWNER', 'Alice responsable');
select is((select household_id::text from public.shopping_lists where id = '15000000-0000-4000-8000-00000000000a'),
  (select v from t where k = 'fam'), 'la liste d''Alice devient celle de la famille');
select throws_ok($$select public.create_household('FAMILY', 'Autre')$$, 'P0001', 'already_in_family',
  'une seule famille par compte');
select throws_ok($$select public.create_household('CLUB', 'Autre')$$, 'P0001', 'invalid_kind',
  'sorte inconnue refusée');

insert into t select 'code', public.create_household_invitation((select v::uuid from t where k = 'fam'));
select ok((select v ~ '^[ABCDEFGHJKMNPQRSTUVWXYZ2-9]{8}$' from t where k = 'code'), 'code de 8 caractères lisibles');
select is((select count(*)::int from public.household_invitations), 0, 'invitations illisibles directement');

-- Bob rejoint avec le code saisi en minuscules et avec un tiret, dans un lien.
select pg_temp.as_user('b5000000-0000-4000-8000-00000000000b');
select throws_ok($$select public.create_household_invitation((select v::uuid from t where k = 'fam'))$$,
  'P0001', 'not_member', 'pas d''invitation sans être membre');
select is(public.accept_household_invitation(
    'https://faitout.app/rejoindre/' || lower(substr((select v from t where k = 'code'), 1, 4)) || '-'
    || lower(substr((select v from t where k = 'code'), 5))) ->> 'status',
  'OK', 'Bob rejoint par lien');
select is(public.my_family_id()::text, (select v from t where k = 'fam'), 'famille de Bob');
select is((select count(*)::int from public.household_members), 2, 'Bob voit les deux membres');
select is((select pseudo from public.profiles where id = 'a5000000-0000-4000-8000-00000000000a'),
  'Alice', 'Bob lit le pseudo d''Alice');
select is((select count(*)::int from public.shopping_lists where id = '15000000-0000-4000-8000-00000000000a'),
  1, 'Bob voit la liste de la famille');
select is((select count(*)::int from public.shopping_items where list_id = '15000000-0000-4000-8000-00000000000a'),
  1, 'Bob voit les articles d''Alice');
update public.shopping_items set is_checked = true, updated_at = clock_timestamp()
 where id = '25000000-0000-4000-8000-000000000001';
select is((select is_checked from public.shopping_items where id = '25000000-0000-4000-8000-000000000001'),
  true, 'Bob coche un article d''Alice');
insert into public.shopping_items (id, list_id, owner_id, name) values
  ('25000000-0000-4000-8000-000000000002', '15000000-0000-4000-8000-00000000000a',
   'b5000000-0000-4000-8000-00000000000b', 'Pain');
update public.shopping_lists set household_id = null, owner_id = 'b5000000-0000-4000-8000-00000000000b',
  name = 'Courses famille', updated_at = clock_timestamp() where id = '15000000-0000-4000-8000-00000000000a';
select is((select household_id::text || owner_id::text || name from public.shopping_lists
            where id = '15000000-0000-4000-8000-00000000000a'),
  (select v from t where k = 'fam') || 'a5000000-0000-4000-8000-00000000000a' || 'Courses famille',
  'rattachement et auteur protégés, le nom change');
select is((select count(*)::int from public.shopping_lists where id = '15000000-0000-4000-8000-00000000000b'),
  1, 'Bob garde sa liste perso');

-- Planning commun : Bob prévoit la recette d'Alice et peut la lire.
insert into public.meal_plan_entries (id, owner_id, household_id, day, recipe_id, recipe_title, servings)
values ('55000000-0000-4000-8000-000000000001', 'b5000000-0000-4000-8000-00000000000b',
        (select v::uuid from t where k = 'fam'), current_date + 1,
        '35000000-0000-4000-8000-00000000000a', 'Gratin d''Alice', 4);
select is(public.household_recipe('35000000-0000-4000-8000-00000000000a') -> 'recipe' ->> 'title',
  'Gratin d''Alice', 'Bob lit la recette prévue au planning');
select is(public.household_recipe('35000000-0000-4000-8000-00000000000a') ->> 'author',
  'Alice', 'avec son autrice');

-- Chloé, dehors.
select pg_temp.as_user('c5000000-0000-4000-8000-00000000000c');
select is((select count(*)::int from public.shopping_lists), 0, 'Chloé ne voit aucune liste');
select is((select count(*)::int from public.shopping_items), 0, 'Chloé ne voit aucun article');
select is((select count(*)::int from public.meal_plan_entries), 0, 'Chloé ne voit pas le planning');
select is((select count(*)::int from public.households), 0, 'Chloé ne voit pas la famille');
select is(public.household_recipe('35000000-0000-4000-8000-00000000000a'), null, 'Chloé ne lit pas la recette');
select is(public.accept_household_invitation((select v from t where k = 'code')) ->> 'status',
  'USED', 'code déjà utilisé');
insert into public.meal_plan_entries (id, owner_id, household_id, day, recipe_id, recipe_title, servings)
values ('55000000-0000-4000-8000-000000000002', 'c5000000-0000-4000-8000-00000000000c',
        (select v::uuid from t where k = 'fam'), current_date, gen_random_uuid(), 'Intrusion', 2);
select is((select household_id from public.meal_plan_entries where id = '55000000-0000-4000-8000-000000000002'),
  null, 'rattachement à une famille étrangère ignoré');
select throws_ok($$insert into public.shopping_items (id, list_id, owner_id, name) values
  (gen_random_uuid(), '15000000-0000-4000-8000-00000000000a', 'c5000000-0000-4000-8000-00000000000c', 'Spam')$$,
  '42501', null, 'Chloé n''écrit pas dans la liste de la famille');
select is(public.accept_household_invitation('ZZZZ-ZZZZ') ->> 'status', 'INVALID', 'code inconnu');
select public.accept_household_invitation('ZZZZ-ZZZ' || n) from generate_series(2, 5) n;
select is(public.accept_household_invitation('ZZZZ-ZZZZ') ->> 'status', 'TOO_MANY_ATTEMPTS',
  '5 essais ratés par heure');

-- Groupe : recettes communes seulement.
select pg_temp.as_user('a5000000-0000-4000-8000-00000000000a');
insert into t select 'grp', public.create_household('GROUP', 'Club gratin');
select public.share_recipe_to_group((select v::uuid from t where k = 'grp'), '35000000-0000-4000-8000-00000000000a');
insert into t select 'gcode', public.create_household_invitation((select v::uuid from t where k = 'grp'));
select pg_temp.as_user('b5000000-0000-4000-8000-00000000000b');
select is(public.accept_household_invitation((select v from t where k = 'gcode')) ->> 'kind', 'GROUP',
  'Bob rejoint aussi un groupe');
select is(jsonb_array_length(public.group_recipes_list((select v::uuid from t where k = 'grp'))), 1,
  'Bob voit la recette du groupe');
select throws_ok($$select public.share_recipe_to_group((select v::uuid from t where k = 'grp'),
  '35000000-0000-4000-8000-00000000000a')$$, 'P0001', 'not_owner', 'on ne partage que ses recettes');
select pg_temp.as_user('c5000000-0000-4000-8000-00000000000c');
select throws_ok($$select public.group_recipes_list((select v::uuid from t where k = 'grp'))$$,
  'P0001', 'not_member', 'Chloé ne voit pas le groupe');

-- Bob ne peut pas retirer Alice.
select pg_temp.as_user('b5000000-0000-4000-8000-00000000000b');
select throws_ok($$select public.remove_household_member((select v::uuid from t where k = 'fam'),
  'a5000000-0000-4000-8000-00000000000a')$$, 'P0001', 'not_owner', 'seul le responsable retire');

-- Bob quitte la famille en gardant une copie.
select public.leave_household((select v::uuid from t where k = 'fam'), true);
select is(public.my_family_id(), null, 'Bob n''a plus de famille');
select is((select count(*)::int from public.shopping_lists where id = '15000000-0000-4000-8000-00000000000a'),
  0, 'Bob ne voit plus la liste de la famille');
select is((select string_agg(i.name, ',' order by i.name) from public.shopping_items i
             join public.shopping_lists l on l.id = i.list_id
            where l.owner_id = 'b5000000-0000-4000-8000-00000000000b' and l.household_id is null
              and l.id <> '15000000-0000-4000-8000-00000000000b'),
  'Pain', 'copie des articles à acheter (le lait coché n''est pas repris)');
select is((select count(*)::int from public.meal_plan_entries where household_id is null
            and recipe_title = 'Gratin d''Alice'), 1, 'copie du planning à venir');
select ok((select deleted_at is not null from public.household_members
            where user_id = 'b5000000-0000-4000-8000-00000000000b' and kind = 'FAMILY'),
  'Bob voit son départ');

-- Alice retrouve ce que Bob a laissé, puis ferme la famille en repartant à vide.
select pg_temp.as_user('a5000000-0000-4000-8000-00000000000a');
select is((select owner_id::text from public.shopping_items where id = '25000000-0000-4000-8000-000000000002'),
  'a5000000-0000-4000-8000-00000000000a', 'l''article de Bob passe à Alice');
select is((select owner_id::text from public.meal_plan_entries where id = '55000000-0000-4000-8000-000000000001'),
  'a5000000-0000-4000-8000-00000000000a', 'le repas prévu par Bob passe à Alice');
select public.leave_household((select v::uuid from t where k = 'fam'), false);
select ok((select deleted_at is not null from public.households where id = (select v::uuid from t where k = 'fam')),
  'dernier départ : famille fermée');
select ok((select deleted_at is not null and household_id is null from public.shopping_lists
            where id = '15000000-0000-4000-8000-00000000000a'), 'repartir à vide : liste effacée');

-- Suppression du compte de la responsable : la famille garde sa liste.
select pg_temp.as_user('c5000000-0000-4000-8000-00000000000c');
insert into t select 'fam2', public.create_household('FAMILY', 'Les Durand');
insert into public.shopping_lists (id, owner_id, household_id, name) values
  ('15000000-0000-4000-8000-00000000000c', 'c5000000-0000-4000-8000-00000000000c',
   (select v::uuid from t where k = 'fam2'), 'Courses Durand');
insert into t select 'code2', public.create_household_invitation((select v::uuid from t where k = 'fam2'));
select pg_temp.as_user('b5000000-0000-4000-8000-00000000000b');
select is(public.accept_household_invitation((select v from t where k = 'code2')) ->> 'status', 'OK',
  'Bob, libre, rejoint une autre famille');
reset role;
delete from auth.users where id = 'c5000000-0000-4000-8000-00000000000c';
select is((select owner_id::text || coalesce(deleted_at::text, '') from public.shopping_lists
            where id = '15000000-0000-4000-8000-00000000000c'),
  'b5000000-0000-4000-8000-00000000000b', 'compte supprimé : la liste passe à Bob');
select is((select role from public.household_members
            where household_id = (select v::uuid from t where k = 'fam2') and deleted_at is null),
  'OWNER', 'Bob devient responsable');

-- Fusion invité → compte : la protection des colonnes laisse passer merge_guest.
insert into public.shopping_lists (id, owner_id, name) values
  ('15000000-0000-4000-8000-000000000009', '95000000-0000-4000-8000-000000000009', 'Invité');
insert into public.meal_plan_entries (id, owner_id, day, recipe_id, recipe_title, servings) values
  ('55000000-0000-4000-8000-000000000009', '95000000-0000-4000-8000-000000000009', current_date,
   gen_random_uuid(), 'Soupe', 2);
select public.merge_guest('95000000-0000-4000-8000-000000000009', 'a5000000-0000-4000-8000-00000000000a');
select is((select owner_id::text from public.shopping_lists where id = '15000000-0000-4000-8000-000000000009'),
  'a5000000-0000-4000-8000-00000000000a', 'merge_guest déplace la liste');
select is((select owner_id::text from public.meal_plan_entries where id = '55000000-0000-4000-8000-000000000009'),
  'a5000000-0000-4000-8000-00000000000a', 'merge_guest déplace le planning');

select * from finish();
rollback;
