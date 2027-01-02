-- play_billing.test.sql — 20261214070000 : droit « Faitout Premium » (offre-payante.md).
-- A : abonné ; R : abonnement résilié encore en cours ; E : expiré ; N : sans achat ; ADM : administrateur.
begin;
select plan(11);

insert into auth.users (id, aud, role, email) values
  ('b1000000-0000-4000-8000-00000000000a', 'authenticated', 'authenticated', 'pa@t.dev'),
  ('b1000000-0000-4000-8000-00000000000b', 'authenticated', 'authenticated', 'pr@t.dev'),
  ('b1000000-0000-4000-8000-00000000000c', 'authenticated', 'authenticated', 'pe@t.dev'),
  ('b1000000-0000-4000-8000-00000000000d', 'authenticated', 'authenticated', 'pn@t.dev'),
  ('b1000000-0000-4000-8000-0000000000ad', 'authenticated', 'authenticated', 'padm@t.dev')
on conflict (id) do nothing;
update public.profiles set role = 'admin', updated_at = clock_timestamp()
 where id = 'b1000000-0000-4000-8000-0000000000ad';

insert into public.play_purchases (purchase_token, user_id, product_id, state, expires_at, auto_renewing) values
  ('tok-a', 'b1000000-0000-4000-8000-00000000000a', 'faitout_premium', 'active', now() + interval '30 days', true),
  ('tok-old', 'b1000000-0000-4000-8000-00000000000a', 'faitout_premium', 'replaced', now() + interval '300 days', false),
  ('tok-r', 'b1000000-0000-4000-8000-00000000000b', 'faitout_premium', 'canceled', now() + interval '3 days', false),
  ('tok-e', 'b1000000-0000-4000-8000-00000000000c', 'faitout_premium', 'canceled', now() - interval '1 day', false);

-- (1) has_premium.
select is(public.has_premium('b1000000-0000-4000-8000-00000000000a'), true, 'Abonné actif : droit ouvert');
select is(public.has_premium('b1000000-0000-4000-8000-00000000000b'), true, 'Résilié : droit jusqu''à l''échéance');
select is(public.has_premium('b1000000-0000-4000-8000-00000000000c'), false, 'Échéance passée : plus de droit');
select is(public.has_premium('b1000000-0000-4000-8000-00000000000d'), false, 'Sans achat : pas de droit');
select is(public.has_premium('b1000000-0000-4000-8000-0000000000ad'), true, 'Administrateur : droit sans abonnement');

-- (2) État vu par l'utilisateur : la ligne « replaced » n'est jamais montrée.
set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"b1000000-0000-4000-8000-00000000000a","role":"authenticated"}', true);
select is((select state from public.my_premium()), 'active', 'my_premium : ligne en cours, pas l''ancienne');
select is((select auto_renewing from public.my_premium()), true, 'my_premium : renouvellement automatique');

-- (3) Aucun accès direct à la table ni à has_premium.
select throws_ok($$select * from public.play_purchases$$, '42501', null, 'Table illisible par un client');
select throws_ok(
  $$insert into public.play_purchases (purchase_token, user_id, product_id, state)
    values ('x', 'b1000000-0000-4000-8000-00000000000d', 'faitout_premium', 'active')$$,
  '42501', null, 'Aucun client ne peut se donner un droit');
select throws_ok($$select public.has_premium('b1000000-0000-4000-8000-00000000000a')$$, '42501', null,
  'has_premium réservé au serveur');

select set_config('request.jwt.claims', '{"sub":"b1000000-0000-4000-8000-00000000000d","role":"authenticated"}', true);
select is((select premium from public.my_premium()), false, 'my_premium sans achat : premium faux');

select finish();
rollback;
