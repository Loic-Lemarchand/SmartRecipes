-- community_publish.test.sql — étape C2 (20261104000002) : bucket public, prochaine publication
-- possible, versions en attente remplacées par une nouvelle version. Ids au préfixe c1…/d1….
begin;
select plan(10);

-- F : compte récent (5 publications par 7 jours) ; G : relecteur quelconque ; ADM : administrateur.
insert into auth.users (id, aud, role, email, created_at) values
  ('c1000000-0000-4000-8000-00000000000f', 'authenticated', 'authenticated', 'cf@t.dev', now()),
  ('c1000000-0000-4000-8000-000000000001', 'authenticated', 'authenticated', 'cg@t.dev', now() - interval '30 days'),
  ('c1000000-0000-4000-8000-0000000000ad', 'authenticated', 'authenticated', 'cadm2@t.dev', now())
on conflict (id) do nothing;
update public.profiles set role = 'admin', updated_at = clock_timestamp() where id = 'c1000000-0000-4000-8000-0000000000ad';

create function pg_temp.content(p_title text) returns jsonb language sql as $$
  select jsonb_build_object('title', p_title, 'ingredients', jsonb_build_array('a', 'b', 'c'),
                            'steps', jsonb_build_array('Mélanger.', 'Cuire.'), 'tags', jsonb_build_array('plat'));
$$;
create function pg_temp.submit(p_user uuid, p_source uuid, p_title text, p_score numeric default 0.9)
returns text language sql as $$
  select status from public.community_submit_version(p_user, p_source, null, null, null,
                                                     pg_temp.content(p_title), null, p_score);
$$;

-- (1) Bucket public, WebP seulement, 2 Mo.
select results_eq(
  $$select public, allowed_mime_types, file_size_limit from storage.buckets where id = 'community-images'$$,
  $$values (true, array['image/webp'], 2097152::bigint)$$, 'Bucket community-images public, WebP, 2 Mo');

-- (2) Sous la limite : pas de date de prochaine publication.
select is((select next_at from public.community_publish_quota('c1000000-0000-4000-8000-00000000000f')), null,
  'Sous la limite : next_at nul');

-- (3) Limite atteinte : la place se libère 7 jours après la plus ancienne publication de la fenêtre.
select pg_temp.submit('c1000000-0000-4000-8000-00000000000f', ('d1000000-0000-4000-8000-00000000000' || n)::uuid, 'Plat ' || n)
  from generate_series(1, 5) n;
update public.community_versions v set submitted_at = now() - make_interval(days => 6 - va.n)
  from (select va.id, substr(va.source_recipe_id::text, 36)::int as n from public.community_variants va
         where va.author_id = 'c1000000-0000-4000-8000-00000000000f') va
 where v.variant_id = va.id;
select results_eq(
  $$select allowed, used from public.community_publish_quota('c1000000-0000-4000-8000-00000000000f')$$,
  $$values (false, 5)$$, 'Limite atteinte : 5 sur 5');
select is(
  (select next_at from public.community_publish_quota('c1000000-0000-4000-8000-00000000000f')),
  (select min(v.submitted_at) + interval '168 hours' from public.community_versions v
     join public.community_variants va on va.id = v.variant_id
    where va.author_id = 'c1000000-0000-4000-8000-00000000000f'),
  'Prochaine publication : 7 jours après la plus ancienne');
select is((select next_at from public.community_publish_quota('c1000000-0000-4000-8000-0000000000ad')), null,
  'Administrateur : jamais de date d''attente');

-- (4) Nouvelle version : l'ancienne, encore en attente, est remplacée et ne se relit plus.
select pg_temp.submit('c1000000-0000-4000-8000-0000000000ad', 'd1000000-0000-4000-8000-0000000000a1', 'Soupe v1');
update public.profiles set role = 'user', updated_at = clock_timestamp() where id = 'c1000000-0000-4000-8000-0000000000ad';
select pg_temp.submit('c1000000-0000-4000-8000-0000000000ad', 'd1000000-0000-4000-8000-0000000000a1', 'Soupe v2');
select pg_temp.submit('c1000000-0000-4000-8000-0000000000ad', 'd1000000-0000-4000-8000-0000000000a1', 'Soupe v3');
select results_eq(
  $$select title, status from public.community_versions where title like 'Soupe v%' order by number$$,
  $$values ('Soupe v1', 'VERIFIED'), ('Soupe v2', 'SUPERSEDED'), ('Soupe v3', 'UNVERIFIED')$$,
  'v2 remplacée par v3 ; la vérifiée v1 reste');
select is(
  (select v.title from public.community_variants va join public.community_versions v on v.id = va.current_version_id
    where va.source_recipe_id = 'd1000000-0000-4000-8000-0000000000a1'),
  'Soupe v1', 'La version vérifiée reste montrée');
select is(
  (select v.title from public.community_variants va join public.community_versions v on v.id = va.latest_version_id
    where va.source_recipe_id = 'd1000000-0000-4000-8000-0000000000a1'),
  'Soupe v3', 'Dernière version soumise : v3');

-- Id lu avant de changer de rôle : un utilisateur ne voit pas une version remplacée (RLS).
select set_config('test.soupe_v2', (select id::text from public.community_versions where title = 'Soupe v2'), true);
set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"c1000000-0000-4000-8000-000000000001","role":"authenticated"}', true);
select throws_ok(
  $$select public.community_review(current_setting('test.soupe_v2')::uuid, true)$$,
  'P0001', 'not_reviewable', 'Une version remplacée ne se relit plus');

-- (5) Aucun envoi direct dans le bucket public.
select throws_ok(
  $$insert into storage.objects (bucket_id, name) values ('community-images', 'v/essai.webp')$$,
  '42501', null, 'Un client ne dépose rien dans community-images');

select finish();
rollback;
