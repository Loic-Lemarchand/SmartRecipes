-- rls_isolation.test.sql — isolation RLS entre utilisateurs (design §5.2, Ex. 38.3).
-- Ids de test au préfixe …9 : seed.sql (appliqué par supabase start / db reset) utilise …1.
begin;
select plan(4);

-- Deux utilisateurs.
insert into auth.users (id, aud, role, email) values
  ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev'),
  ('22222222-2222-4222-8222-222222222222', 'authenticated', 'authenticated', 'b@t.dev')
on conflict (id) do nothing;

-- Alice crée une recette (en tant que postgres, RLS contournée pour la mise en place).
insert into public.recipes (id, owner_id, origin, title)
values ('aaaaaaa9-0000-4000-8000-000000000001',
        '11111111-1111-4111-8111-111111111111', 'CREATED', 'Secret d''Alice');

-- Se faire passer pour Bob (rôle authenticated + claim sub).
set local role authenticated;
select set_config('request.jwt.claims',
  '{"sub":"22222222-2222-4222-8222-222222222222","role":"authenticated"}', true);

-- Bob ne voit pas la recette d'Alice.
select is(
  (select count(*)::int from public.recipes where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
  0, 'Bob ne lit pas la recette d''Alice');

-- Bob ne peut pas insérer une recette au nom d'Alice (42501).
select throws_ok(
  $$insert into public.recipes (id, owner_id, origin, title)
     values ('aaaaaaa9-0000-4000-8000-000000000099',
             '11111111-1111-4111-8111-111111111111', 'CREATED', 'Usurpation')$$,
  '42501', null, 'INSERT au nom d''Alice refusé (42501)');

-- Bob ne peut pas mettre à jour la recette d'Alice : la ligne reste invisible et inchangée.
update public.recipes set title = 'Détournée', updated_at = now()
 where id = 'aaaaaaa9-0000-4000-8000-000000000001';
select is(
  (select count(*)::int from public.recipes
    where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
  0, 'UPDATE de la recette d''Alice ne voit aucune ligne');

-- Bob crée sa propre recette : autorisé.
insert into public.recipes (id, owner_id, origin, title)
values ('bbbbbbb9-0000-4000-8000-000000000001',
        '22222222-2222-4222-8222-222222222222', 'CREATED', 'Recette de Bob');
select is(
  (select count(*)::int from public.recipes where id = 'bbbbbbb9-0000-4000-8000-000000000001'),
  1, 'Bob lit sa propre recette');

select finish();
rollback;
