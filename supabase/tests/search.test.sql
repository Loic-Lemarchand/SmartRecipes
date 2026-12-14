-- search.test.sql — recherche full-text + trigramme (design §4.4).
-- Ids de test au préfixe …9 : seed.sql (appliqué par supabase start / db reset) utilise …1.
begin;
select plan(4);

insert into auth.users (id, aud, role, email)
values ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev')
on conflict (id) do nothing;

-- Crème brûlée + ingrédient Crème fraîche ; INSERT doit réussir (trigger de recherche).
insert into public.recipes (id, owner_id, origin, title)
values ('aaaaaaa9-0000-4000-8000-000000000001',
        '11111111-1111-4111-8111-111111111111', 'CREATED', 'Crème brûlée');
insert into public.ingredients (id, recipe_id, owner_id, position, name)
values ('bbbbbbb9-0000-4000-8000-000000000001', 'aaaaaaa9-0000-4000-8000-000000000001',
        '11111111-1111-4111-8111-111111111111', 0, 'Crème fraîche');
insert into public.recipes (id, owner_id, origin, title)
values ('aaaaaaa9-0000-4000-8000-000000000002',
        '11111111-1111-4111-8111-111111111111', 'CREATED', 'Tarte tatin');

-- Se placer en authenticated (search_recipes est SECURITY INVOKER, soumise à la RLS).
set local role authenticated;
select set_config('request.jwt.claims',
  '{"sub":"11111111-1111-4111-8111-111111111111","role":"authenticated"}', true);

-- (1) « creme » retrouve la crème brûlée (sans accent).
select ok(
  exists(select 1 from public.search_recipes('creme')
          where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
  '« creme » retrouve « Crème brûlée »');

-- (2) « creme fraiche » la retrouve aussi (ingrédient indexé en poids C).
select ok(
  exists(select 1 from public.search_recipes('creme fraiche')
          where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
  '« creme fraiche » retrouve la recette via son ingrédient');

-- (3) Trigramme : faute de frappe « tarte tatn » retrouve « Tarte tatin ».
select ok(
  exists(select 1 from public.search_recipes('tarte tatn')
          where id = 'aaaaaaa9-0000-4000-8000-000000000002'),
  '« tarte tatn » retrouve « Tarte tatin » (trigramme)');

-- (4) Requête vide : résultat vide, sans erreur.
select is((select count(*)::int from public.search_recipes('')), 0,
          'Requête vide : aucun résultat');

select finish();
rollback;
