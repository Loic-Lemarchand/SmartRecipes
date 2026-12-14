-- community_browse.test.sql — étapes C4 à C6 (20261104000004, 20261104000005) : recherche,
-- catégories, fiche publique, ajout, variantes, Découvrir, « À vérifier », scores, confiance,
-- variante officielle avec marge, administration. Ids au préfixe c3…/d3….
begin;
select plan(30);

-- ADM : administrateur (ses recettes sont vérifiées) ; A : auteur ; R : relecteur (10 jours,
-- 3 recettes) ; E : nouveau compte dont la bibliothèque parle de desserts ; X, Y : notes.
insert into auth.users (id, aud, role, email, created_at) values
  ('c3000000-0000-4000-8000-0000000000ad', 'authenticated', 'authenticated', 'b-adm@t.dev', now()),
  ('c3000000-0000-4000-8000-00000000000a', 'authenticated', 'authenticated', 'b-a@t.dev', now()),
  ('c3000000-0000-4000-8000-00000000000b', 'authenticated', 'authenticated', 'b-r@t.dev', now() - interval '10 days'),
  ('c3000000-0000-4000-8000-00000000000e', 'authenticated', 'authenticated', 'b-e@t.dev', now()),
  ('c3000000-0000-4000-8000-0000000000f1', 'authenticated', 'authenticated', 'b-x@t.dev', now()),
  ('c3000000-0000-4000-8000-0000000000f2', 'authenticated', 'authenticated', 'b-y@t.dev', now())
on conflict (id) do nothing;
update public.profiles set role = 'admin', pseudo = 'chef_b', updated_at = clock_timestamp()
 where id = 'c3000000-0000-4000-8000-0000000000ad';
update public.profiles set pseudo = 'auteur_b', updated_at = clock_timestamp() where id = 'c3000000-0000-4000-8000-00000000000a';
insert into public.recipes (id, owner_id, origin, title, tags)
select gen_random_uuid(), 'c3000000-0000-4000-8000-00000000000b', 'CREATED', 'Recette ' || n, '{}'
  from generate_series(1, 3) n;
insert into public.recipes (id, owner_id, origin, title, tags) values
  ('d3000000-0000-4000-8000-0000000000e1', 'c3000000-0000-4000-8000-00000000000e', 'CREATED', 'Mon gâteau', array['dessert']);

create function pg_temp.content(p_title text, p_tags jsonb, p_total int) returns jsonb language sql as $$
  select jsonb_build_object('title', p_title, 'tags', p_tags, 'total_time', p_total,
    'ingredients', jsonb_build_array(jsonb_build_object('name', 'farine'), jsonb_build_object('name', 'lait'),
                                     jsonb_build_object('name', case when p_tags ? 'dessert' then 'beurre' else 'sel' end)),
    'steps', jsonb_build_array(jsonb_build_object('text', 'Mélanger.'), jsonb_build_object('text', 'Cuire.')));
$$;
create function pg_temp.publish(p_user uuid, p_source uuid, p_title text, p_family_title text, p_tags jsonb, p_total int,
                                p_family uuid default null) returns uuid language sql as $$
  select variant_id from public.community_submit_version(p_user, p_source, null, p_family, p_family_title,
    pg_temp.content(p_title, p_tags, p_total), 'v/' || md5(p_title) || '.webp', 0.9);
$$;
create function pg_temp.variant(p_title text) returns uuid language sql as $$
  select variant_id from public.community_versions where title = p_title limit 1;
$$;
create function pg_temp.as_user(p_user text) returns void language sql as $$
  select set_config('request.jwt.claims', json_build_object('sub', p_user, 'role', 'authenticated')::text, true);
$$;

select pg_temp.publish('c3000000-0000-4000-8000-0000000000ad', 'd3000000-0000-4000-8000-000000000001',
  'Crêpes au sucre', 'Crêpes', '["dessert", "œufs"]', 25);
select pg_temp.publish('c3000000-0000-4000-8000-00000000000a', 'd3000000-0000-4000-8000-000000000002',
  'Crêpes salées', null, '["plat"]', 30, (select family_id from public.community_variants where id = pg_temp.variant('Crêpes au sucre')));
select pg_temp.publish('c3000000-0000-4000-8000-0000000000ad', 'd3000000-0000-4000-8000-000000000003',
  'Poulet rôti', 'Poulet rôti', '["plat", "poulet"]', 70);
select pg_temp.publish('c3000000-0000-4000-8000-0000000000ad', 'd3000000-0000-4000-8000-000000000004',
  'Tarte cachée', 'Tarte', '["dessert"]', 40);
update public.community_variants set hidden_at = now() where id = pg_temp.variant('Tarte cachée');
select public.community_refresh_variant(pg_temp.variant('Tarte cachée'));
select set_config('test.crepes', pg_temp.variant('Crêpes au sucre')::text, true);
select set_config('test.salees', pg_temp.variant('Crêpes salées')::text, true);
select set_config('test.tarte', pg_temp.variant('Tarte cachée')::text, true);

set local role authenticated;
select pg_temp.as_user('c3000000-0000-4000-8000-00000000000e');

-- (1) Recherche : préfixe, accents, ingrédients, une carte par plat, vérifiées par défaut.
select results_eq($$select title, verified from public.community_search('crep')$$,
  $$values ('Crêpes au sucre'::text, true)$$, 'Préfixe « crep » : la vérifiée seulement');
select results_eq($$select family_title, variant_count from public.community_search('CRÊPE', p_include_unverified => true)$$,
  $$values ('Crêpes'::text, 2)$$, 'Avec les non vérifiées : toujours une carte par plat');
select is((select count(*)::int from public.community_search('beurre lait')), 1, 'Par ingrédients (beurre : desserts seulement)');
select results_eq($$select title from public.community_search(p_tag => 'poulet')$$, $$values ('Poulet rôti'::text)$$,
  'Filtre étiquette');
select results_eq($$select title from public.community_search(p_max_minutes => 30)$$, $$values ('Crêpes au sucre'::text)$$,
  'Filtre temps : 30 min au plus');
select is((select count(*)::int from public.community_search('tarte')), 0, 'Variante masquée jamais trouvée');

-- (2) Catégories de l'accueil : seulement les non vides.
select results_eq(
  $$select category_key, title from public.community_browse() order by category_position, card_position$$,
  $$values ('plats'::text, 'Poulet rôti'::text), ('desserts', 'Crêpes au sucre'), ('poulet', 'Poulet rôti'),
           ('oeufs', 'Crêpes au sucre')$$,
  'Catégories non vides, dans l''ordre de la configuration');

-- (3) Découvrir avant l'ajout : « pour vous » d'après mes étiquettes ; nouveautés vérifiées.
select results_eq($$select title from public.community_discover() where section = 'for_you'$$,
  $$values ('Crêpes au sucre'::text)$$, 'Pour vous : desserts de ma bibliothèque');
select is((select count(*)::int from public.community_discover() where section = 'new'), 2,
  'Nouveautés : 2 plats vérifiés visibles');

-- (4) Fiche publique : contenu, vue comptée, pas de note avant l'ajout ; masquée introuvable.
select results_eq(
  $$select content ->> 'title', status, saved, can_rate, mine from public.community_variant(current_setting('test.crepes')::uuid)$$,
  $$values ('Crêpes au sucre'::text, 'VERIFIED'::text, false, false, false)$$, 'Fiche publique avant l''ajout');
select throws_ok($$select * from public.community_variant(current_setting('test.tarte')::uuid)$$,
  'P0001', 'not_found', 'Variante masquée : introuvable');
select throws_ok($$select public.community_rate(current_setting('test.crepes')::uuid, 5)$$,
  'P0001', 'not_eligible', 'Pas de note sans ajout ni cuisine');

-- (5) Ajout : lien avec la copie privée, note possible, variantes du plat de la copie.
select is((select content ->> 'title' from public.community_save(current_setting('test.crepes')::uuid,
  'd3000000-0000-4000-8000-0000000000e2')), 'Crêpes au sucre', 'Ajout : contenu de la version montrée');
select results_eq(
  $$select saved, can_rate from public.community_variant(current_setting('test.crepes')::uuid)$$,
  $$values (true, true)$$, 'Après l''ajout : notable');
select results_eq(
  $$select title, is_official from public.community_recipe_variants('d3000000-0000-4000-8000-0000000000e2')$$,
  $$values ('Crêpes au sucre'::text, true), ('Crêpes salées'::text, false)$$,
  'Variantes du plat de la copie (lien d''ajout), officielle d''abord');
select is((select count(*)::int from public.community_discover() where section = 'for_you'), 0,
  'Pour vous : plus le plat déjà ajouté');
select lives_ok($$select public.community_report(current_setting('test.crepes')::uuid, 'OTHER', 'Trop sucré ?')$$,
  'Signalement');

-- (6) « À vérifier » et « moi ».
select results_eq($$select is_admin, can_review from public.community_me()$$, $$values (false, false)$$,
  'Nouveau compte : ni administrateur ni relecteur');
select throws_ok($$select * from public.community_review_queue()$$, 'P0001', 'not_eligible', 'File refusée au nouveau compte');
select pg_temp.as_user('c3000000-0000-4000-8000-00000000000b');
select results_eq($$select title from public.community_review_queue()$$, $$values ('Crêpes salées'::text)$$,
  'Relecteur : la version en attente');
select results_eq($$select can_review, pending_reviews from public.community_me()$$, $$values (true, 1)$$,
  'Relecteur : 1 version à relire');

-- (7) Tâche planifiée : popularité, score, confiance, variante officielle avec marge.
reset role;
select public.community_refresh_scores();
select ok((select popularity_week >= 6 and popularity_day >= 6 from public.community_variants
            where id = current_setting('test.crepes')::uuid), 'Popularité : vue (1) + ajout (5)');
select ok((select bool_and(score > 0 and score <= 1) from public.community_variants), 'Scores entre 0 et 1');
select ok((select trust > 0.3 from public.profiles where id = 'c3000000-0000-4000-8000-0000000000ad'),
  'Confiance : l''auteur de recettes vérifiées monte');
select is((select trust from public.profiles where id = 'c3000000-0000-4000-8000-00000000000e'), 0.300,
  'Confiance : sans activité, reste 0,3');

select set_config('test.poulet2', pg_temp.publish('c3000000-0000-4000-8000-0000000000ad', 'd3000000-0000-4000-8000-000000000005',
  'Poulet rôti au thym', null, '["plat", "poulet"]', 70,
  (select family_id from public.community_variants where id = pg_temp.variant('Poulet rôti')))::text, true);
select public.community_refresh_scores();
select is((select official_variant_id from public.community_families f join public.community_variants va on va.family_id = f.id
            where va.id = current_setting('test.poulet2')::uuid), pg_temp.variant('Poulet rôti'),
  'Score égal : la variante officielle ne change pas');
insert into public.community_ratings (variant_id, user_id, stars) values
  (pg_temp.variant('Poulet rôti'), 'c3000000-0000-4000-8000-0000000000f1', 1),
  (current_setting('test.poulet2')::uuid, 'c3000000-0000-4000-8000-0000000000f2', 5);
update public.community_variants set rating_avg = 1, rating_count = 1 where id = pg_temp.variant('Poulet rôti');
update public.community_variants set rating_avg = 5, rating_count = 1 where id = current_setting('test.poulet2')::uuid;
select public.community_refresh_scores();
select is((select official_variant_id from public.community_families f join public.community_variants va on va.family_id = f.id
            where va.id = current_setting('test.poulet2')::uuid), current_setting('test.poulet2')::uuid,
  'Écart au-delà de la marge : nouvelle variante officielle');

-- (8) Administration : file des signalements, changement de plat.
set local role authenticated;
select pg_temp.as_user('c3000000-0000-4000-8000-0000000000ad');
select results_eq($$select title, hidden, open_reports from public.community_admin_reports() order by title$$,
  $$values ('Crêpes au sucre'::text, false, 1), ('Tarte cachée'::text, true, 0)$$, 'File : signalée et masquée');
select lives_ok($$select public.community_admin_move_variant(current_setting('test.salees')::uuid, 'Crêpes salées')$$,
  'Variante rattachée à un autre plat');
select results_eq(
  $$select f.title, f.variant_count from public.community_families f
     where f.id in (select family_id from public.community_variants where id in (current_setting('test.salees')::uuid,
                    current_setting('test.crepes')::uuid)) order by f.title$$,
  $$values ('Crêpes'::text, 1), ('Crêpes salées'::text, 1)$$, 'Comptes des deux plats à jour');

select finish();
rollback;
