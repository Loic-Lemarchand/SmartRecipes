-- profiles.test.sql — le client ne peut pas INSERT profiles (trigger seul) ; PATCH autorisé (§5.2).
begin;
select plan(3);

insert into auth.users (id, aud, role, email)
values ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev')
on conflict (id) do nothing;

-- Le trigger handle_new_user a créé la ligne profiles.
select is(
  (select count(*)::int from public.profiles where id = '11111111-1111-4111-8111-111111111111'),
  1, 'Profil créé automatiquement par le trigger');

set local role authenticated;
select set_config('request.jwt.claims',
  '{"sub":"11111111-1111-4111-8111-111111111111","role":"authenticated"}', true);

-- (1) INSERT refusé (privilège révoqué).
select throws_ok(
  $$insert into public.profiles (id, pseudo) values
     ('11111111-1111-4111-8111-111111111111', 'dup')$$,
  '42501', null, 'INSERT profiles refusé au client');

-- (2) PATCH des colonnes autorisées accepté.
update public.profiles set pseudo = 'alice', updated_at = now() + interval '1 min'
 where id = '11111111-1111-4111-8111-111111111111';
select is(
  (select pseudo from public.profiles where id = '11111111-1111-4111-8111-111111111111'),
  'alice', 'PATCH pseudo accepté');

select finish();
rollback;
