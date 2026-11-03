-- quota.test.sql — consume_ai_quota / refund_ai_quota (design §4.6).
begin;
select plan(5);

insert into auth.users (id, aud, role, email)
values ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev')
on conflict (id) do nothing;

-- (1) Premier import autorisé, used = 1.
select is(
  (select used from public.consume_ai_quota('11111111-1111-4111-8111-111111111111', 3, 1000)),
  1, 'Premier import : used = 1');

-- (2) Deuxième import autorisé, used = 2.
select is(
  (select used from public.consume_ai_quota('11111111-1111-4111-8111-111111111111', 3, 1000)),
  2, 'Deuxième import : used = 2');

-- (3) Troisième autorisé (limite 3).
select is(
  (select allowed from public.consume_ai_quota('11111111-1111-4111-8111-111111111111', 3, 1000)),
  true, 'Troisième import : autorisé');

-- (4) Quatrième refusé (quota utilisateur atteint).
select is(
  (select allowed from public.consume_ai_quota('11111111-1111-4111-8111-111111111111', 3, 1000)),
  false, 'Quatrième import : refusé (quota utilisateur)');

-- (5) Remboursement : used revient à 3, un nouvel import repasse.
select public.refund_ai_quota('11111111-1111-4111-8111-111111111111');
select is(
  (select allowed from public.consume_ai_quota('11111111-1111-4111-8111-111111111111', 3, 1000)),
  true, 'Après remboursement : import à nouveau autorisé');

select finish();
rollback;
