-- ai_quota_admin.test.sql — 20261105000001 : pas de limite IA pour l'administrateur.
begin;
select plan(5);

-- ADM : administrateur ; U : utilisateur ordinaire.
insert into auth.users (id, aud, role, email) values
  ('e1000000-0000-4000-8000-0000000000ad', 'authenticated', 'authenticated', 'qadm@t.dev'),
  ('e1000000-0000-4000-8000-000000000001', 'authenticated', 'authenticated', 'qu@t.dev')
on conflict (id) do nothing;
update public.profiles set role = 'admin', updated_at = clock_timestamp()
 where id = 'e1000000-0000-4000-8000-0000000000ad';

-- (1) Administrateur : limite 1, trois appels passent, tous comptés.
select public.consume_ai_quota('e1000000-0000-4000-8000-0000000000ad', 1, 1000);
select public.consume_ai_quota('e1000000-0000-4000-8000-0000000000ad', 1, 1000);
select is(
  (select allowed from public.consume_ai_quota('e1000000-0000-4000-8000-0000000000ad', 1, 1000)),
  true, 'Administrateur : pas de limite par utilisateur');
select is(
  (select used_count from public.ai_import_quota
    where user_id = 'e1000000-0000-4000-8000-0000000000ad' and day = (now() at time zone 'utc')::date),
  3, 'Administrateur : ses appels restent comptés');

-- (2) Garde-fou global atteint : l'administrateur passe, l'utilisateur ordinaire non.
select is(
  (select allowed from public.consume_ai_quota('e1000000-0000-4000-8000-0000000000ad', 1, 0)),
  true, 'Administrateur : pas bloqué par le garde-fou global');
select is(
  (select allowed from public.consume_ai_quota('e1000000-0000-4000-8000-000000000001', 20, 0)),
  false, 'Utilisateur : bloqué par le garde-fou global');

-- (3) Utilisateur ordinaire : limite inchangée.
select public.consume_ai_quota('e1000000-0000-4000-8000-000000000001', 1, 1000);
select is(
  (select allowed from public.consume_ai_quota('e1000000-0000-4000-8000-000000000001', 1, 1000)),
  false, 'Utilisateur : limite quotidienne toujours appliquée');

select finish();
rollback;
