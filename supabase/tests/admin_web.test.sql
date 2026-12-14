-- admin_web.test.sql — console d'administration web (site-web.md §5, migration 20261208231400).
-- Ada (A) est administratrice ; Ugo (U) est un utilisateur ; Zoé (Z) une autre administratrice.
begin;
select plan(22);

insert into auth.users (id, aud, role, email, is_anonymous) values
  ('ad000000-0000-4000-8000-0000000000a1', 'authenticated', 'authenticated', 'ada@t.dev', false),
  ('ad000000-0000-4000-8000-0000000000b2', 'authenticated', 'authenticated', 'ugo@t.dev', false),
  ('ad000000-0000-4000-8000-0000000000c3', 'authenticated', 'authenticated', 'zoe@t.dev', false),
  ('ad000000-0000-4000-8000-0000000000d4', 'authenticated', 'authenticated', null, true);
update public.profiles set role = 'admin', pseudo = 'Ada', updated_at = clock_timestamp()
 where id = 'ad000000-0000-4000-8000-0000000000a1';
update public.profiles set role = 'admin', pseudo = 'Zoe', updated_at = clock_timestamp()
 where id = 'ad000000-0000-4000-8000-0000000000c3';
insert into public.recipes (id, owner_id, origin, title) values
  ('ad000000-0000-4000-8000-0000000000e5', 'ad000000-0000-4000-8000-0000000000b2', 'CREATED', 'Tarte secrète d''Ugo');
insert into public.ai_import_quota (user_id, day, used_count, images_used)
  values ('ad000000-0000-4000-8000-0000000000b2', (now() at time zone 'utc')::date, 7, 2);

create function pg_temp.as_user(p uuid, p_aal text) returns void language sql as $$
  select set_config('request.jwt.claims',
    json_build_object('sub', p, 'role', 'authenticated', 'aal', p_aal)::text, true);
$$;

set local role authenticated;

-- 1. Verrous.
select pg_temp.as_user('ad000000-0000-4000-8000-0000000000a1', 'aal1');
select throws_ok($$select public.admin_dashboard()$$, '42501', 'not_admin',
  'administratrice sans code à 6 chiffres (aal1) : refusée');
select is(public.admin_whoami(), true, 'admin_whoami dit oui à l''administratrice, même en aal1');

select pg_temp.as_user('ad000000-0000-4000-8000-0000000000b2', 'aal2');
select throws_ok($$select public.admin_dashboard()$$, '42501', 'not_admin', 'utilisateur en aal2 : refusé');
select throws_ok($$select * from public.admin_users(null, 'all', 50, 0)$$, '42501', 'not_admin',
  'utilisateur : pas de liste des comptes');
select is(public.admin_whoami(), false, 'admin_whoami dit non à un utilisateur');
select throws_ok($$select * from public.admin_audit_log$$, '42501', null, 'journal illisible en direct');
select throws_ok($$select public.admin_log('ad000000-0000-4000-8000-0000000000b2', 'x', null, '{}')$$,
  '42501', null, 'admin_log inaccessible aux utilisateurs');

-- 2. Administratrice en aal2.
select pg_temp.as_user('ad000000-0000-4000-8000-0000000000a1', 'aal2');
select ok((public.admin_dashboard() -> 'users' ->> 'accounts')::int >= 3, 'tableau de bord : comptes');
select ok((public.admin_dashboard() -> 'users' ->> 'guests')::int >= 1, 'tableau de bord : invités');
select is(jsonb_array_length(public.admin_dashboard() -> 'signups_30d'), 30, 'inscriptions sur 30 jours');
select is((select count(*)::int from public.admin_users('ugo@', 'all', 50, 0)), 1, 'recherche par e-mail');
select is((select recipes from public.admin_users('ugo@', 'all', 50, 0)), 1, 'nombre de recettes d''Ugo');
select is((select count(*)::int from public.admin_users(null, 'guests', 50, 0) where is_anonymous),
  (select count(*)::int from public.admin_users(null, 'guests', 50, 0)), 'filtre invités');
select ok(position('secrète' in public.admin_user('ad000000-0000-4000-8000-0000000000b2')::text) = 0,
  'fiche : jamais le titre d''une recette privée');
select is((public.admin_user('ad000000-0000-4000-8000-0000000000b2') -> 'counts' ->> 'recipes')::int, 1,
  'fiche : nombre de recettes');

-- 3. Actions.
select lives_ok($$select public.admin_set_suspended('ad000000-0000-4000-8000-0000000000b2', true, 'spam')$$,
  'suspendre Ugo');
select isnt((select suspended_at from public.admin_users('ugo@', 'all', 50, 0)), null, 'Ugo est suspendu');
select throws_ok($$select public.admin_set_suspended('ad000000-0000-4000-8000-0000000000c3', true, null)$$,
  'P0001', 'not_allowed', 'jamais une administratrice');
select lives_ok($$select public.admin_reset_ai_quota('ad000000-0000-4000-8000-0000000000b2')$$, 'quota remis à zéro');
select throws_ok($$select public.admin_set_community_config('verification', '[1]')$$, 'P0001', 'invalid_value',
  'réglage Communauté : type différent refusé');
select is((select count(*)::int from public.admin_audit(100, null)
            where target_user = 'ad000000-0000-4000-8000-0000000000b2'), 2, 'deux actions journalisées');

-- 4. Journal non modifiable, même par le propriétaire de la base.
reset role;
select throws_ok($$update public.admin_audit_log set action = 'x'$$, '42501', 'audit_append_only',
  'journal : aucune modification');

select * from finish();
rollback;
