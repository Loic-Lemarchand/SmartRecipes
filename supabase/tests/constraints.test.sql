-- constraints.test.sql — contraintes métier recipes (design §3.2, §4.2).
begin;
select plan(6);

insert into auth.users (id, aud, role, email)
values ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev')
on conflict (id) do nothing;

-- (1) V1 : visibility doit être PRIVATE (recipes_v1_private_only).
select throws_ok(
  $$insert into public.recipes (id, owner_id, origin, visibility, title)
     values ('aaaaaaa1-0000-4000-8000-000000000010',
             '11111111-1111-4111-8111-111111111111', 'CREATED', 'UNLISTED', 'X')$$,
  '23514', null, 'V1 : visibility non PRIVATE refusée');

-- (2) IMPORTED + PUBLIC refusé (recipes_imported_never_public). On teste la contrainte dédiée en
-- désactivant temporairement la contrainte V1 n'est pas possible simplement ; on vérifie plutôt
-- que la combinaison échoue (les deux contraintes CHECK s'appliquent).
select throws_ok(
  $$insert into public.recipes (id, owner_id, origin, visibility, title)
     values ('aaaaaaa1-0000-4000-8000-000000000011',
             '11111111-1111-4111-8111-111111111111', 'IMPORTED', 'PUBLIC', 'X')$$,
  '23514', null, 'IMPORTED + PUBLIC refusé');

-- (3) Création PRIVATE valide.
insert into public.recipes (id, owner_id, origin, visibility, title)
values ('aaaaaaa1-0000-4000-8000-000000000012',
        '11111111-1111-4111-8111-111111111111', 'IMPORTED', 'PRIVATE', 'Importée');
select is(
  (select visibility from public.recipes where id = 'aaaaaaa1-0000-4000-8000-000000000012'),
  'PRIVATE', 'Recette importée PRIVATE créée');

-- (4) origin immuable (tg_recipes_protect, P0001).
select throws_ok(
  $$update public.recipes set origin = 'CREATED', updated_at = now() + interval '1 min'
     where id = 'aaaaaaa1-0000-4000-8000-000000000012'$$,
  'P0001', 'origin is immutable', 'origin immuable');

-- (5) title vide refusé.
select throws_ok(
  $$insert into public.recipes (id, owner_id, origin, title)
     values ('aaaaaaa1-0000-4000-8000-000000000013',
             '11111111-1111-4111-8111-111111111111', 'CREATED', '   ')$$,
  '23514', null, 'title vide refusé');

-- (6) notes de la recette trop longues refusées (recipes_notes_check).
select throws_ok(
  $$update public.recipes set notes = repeat('n', 4001), updated_at = now() + interval '1 min'
     where id = 'aaaaaaa1-0000-4000-8000-000000000012'$$,
  '23514', null, 'notes de plus de 4000 caractères refusées');

select finish();
rollback;
