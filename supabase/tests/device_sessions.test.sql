-- device_sessions.test.sql — register/revoke/re-register (design §4.6).
begin;
select plan(4);

insert into auth.users (id, aud, role, email)
values ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev')
on conflict (id) do nothing;

set local role authenticated;
select set_config('request.jwt.claims',
  '{"sub":"11111111-1111-4111-8111-111111111111","role":"authenticated",'
  || '"session_id":"99999999-9999-4999-8999-999999999999"}', true);

-- (1) Enregistrement de la montre.
select ok(
  (select public.register_device_session(
     'dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'Pixel Watch') is not null),
  'register_device_session crée la session');

-- (2) Ré-enregistrement (même device_id) : une seule ligne, non révoquée.
select public.register_device_session('dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'Pixel Watch 2');
select is(
  (select count(*)::int from public.device_sessions
    where owner_id = '11111111-1111-4111-8111-111111111111'
      and device_id = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd'),
  1, 'Ré-enregistrement : une seule ligne (clé owner_id, device_id)');

-- (3) Révocation par le téléphone.
select public.revoke_device_session(
  (select id from public.device_sessions
    where device_id = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd'));
select ok(
  (select revoked_at is not null from public.device_sessions
    where device_id = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd'),
  'revoke_device_session pose revoked_at');

-- (4) Reconnexion : la ligne est réutilisée et revoked_at remis à null.
select public.register_device_session('dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'Pixel Watch');
select ok(
  (select revoked_at is null from public.device_sessions
    where device_id = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd'),
  'Reconnexion : revoked_at remis à null sur la même ligne');

select finish();
rollback;
