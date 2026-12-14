-- community.test.sql — règles de la communauté (community.md §3) : publication, limites, visibilité,
-- avis, étoiles, signalements, protection des profils. Ids au préfixe c0…/d0… (seed.sql : …1).
begin;
select plan(38);

-- Utilisateurs : A auteur récent ; B, C, D relecteurs (compte de 10 jours, 3 recettes) ;
-- E récent sans recette ; ADM administrateur.
insert into auth.users (id, aud, role, email, created_at) values
  ('c0000000-0000-4000-8000-00000000000a', 'authenticated', 'authenticated', 'ca@t.dev', now()),
  ('c0000000-0000-4000-8000-00000000000b', 'authenticated', 'authenticated', 'cb@t.dev', now() - interval '10 days'),
  ('c0000000-0000-4000-8000-00000000000c', 'authenticated', 'authenticated', 'cc@t.dev', now() - interval '10 days'),
  ('c0000000-0000-4000-8000-00000000000d', 'authenticated', 'authenticated', 'cd@t.dev', now() - interval '10 days'),
  ('c0000000-0000-4000-8000-00000000000e', 'authenticated', 'authenticated', 'ce@t.dev', now()),
  ('c0000000-0000-4000-8000-0000000000ad', 'authenticated', 'authenticated', 'cadm@t.dev', now())
on conflict (id) do nothing;
update public.profiles set role = 'admin', updated_at = clock_timestamp() where id = 'c0000000-0000-4000-8000-0000000000ad';
update public.profiles set pseudo = 'alice', updated_at = clock_timestamp() where id = 'c0000000-0000-4000-8000-00000000000a';

insert into public.recipes (id, owner_id, origin, title)
select gen_random_uuid(), u.id, 'CREATED', 'Recette ' || n
  from (values ('c0000000-0000-4000-8000-00000000000b'::uuid), ('c0000000-0000-4000-8000-00000000000c'::uuid),
               ('c0000000-0000-4000-8000-00000000000d'::uuid)) u(id), generate_series(1, 3) n;

create function pg_temp.content(p_title text, p_ingredients int default 3) returns jsonb language sql as $$
  select jsonb_build_object(
    'title', p_title,
    'ingredients', (select jsonb_agg('ingrédient ' || i) from generate_series(1, p_ingredients) i),
    'steps', jsonb_build_array('Mélanger.', 'Cuire.'),
    'tags', jsonb_build_array('dessert'));
$$;

-- (1) Contenu incomplet refusé.
select throws_ok(
  $$select * from public.community_submit_version('c0000000-0000-4000-8000-00000000000a',
     'd0000000-0000-4000-8000-000000000001', null, null, null, pg_temp.content('Trop court', 2), null, 0.9)$$,
  'P0001', 'content_incomplete', 'Moins de 3 ingrédients : refusé');

-- (2) Revue IA passée : non vérifiée, famille créée.
select is(
  (select status from public.community_submit_version('c0000000-0000-4000-8000-00000000000a',
     'd0000000-0000-4000-8000-000000000001', null, null, null, pg_temp.content('Crêpes de Alice'), null, 0.9)),
  'UNVERIFIED', 'Revue IA passée : version non vérifiée');
select is(
  (select public_state from public.community_variants where source_recipe_id = 'd0000000-0000-4000-8000-000000000001'),
  'UNVERIFIED', 'Variante en état public UNVERIFIED');
select is(
  (select author_pseudo from public.community_variants where source_recipe_id = 'd0000000-0000-4000-8000-000000000001'),
  'alice', 'Pseudo de l''auteur recopié');

-- (3) Revue IA ratée.
select is(
  (select status from public.community_submit_version('c0000000-0000-4000-8000-00000000000a',
     'd0000000-0000-4000-8000-000000000002', null, null, null, pg_temp.content('Brouillon raté'), null, 0.3)),
  'AI_REJECTED', 'Score IA < 0,6 : refusée par l''IA');

-- (4) Limite d'un nouveau compte : 5 par 7 jours (déjà 2), la 6e est refusée.
select lives_ok(
  $$select s.status from generate_series(0, 2) n,
      lateral public.community_submit_version('c0000000-0000-4000-8000-00000000000a',
        ('d0000000-0000-4000-8000-00000000001' || n)::uuid, null, null, null, pg_temp.content('Lot ' || n), null, 0.9) s$$,
  'Publications 3 à 5 acceptées');
select throws_ok(
  $$select * from public.community_submit_version('c0000000-0000-4000-8000-00000000000a',
     'd0000000-0000-4000-8000-000000000099', null, null, null, pg_temp.content('Une de trop'), null, 0.9)$$,
  'P0001', 'quota_exceeded', '6e publication de la semaine refusée');
select is(
  (select max_count from public.community_publish_quota('c0000000-0000-4000-8000-00000000000a')), 5,
  'Palier nouveau compte : 5');

-- (5) La confiance élève le palier : 0,95 → 30 par jour.
update public.profiles set trust = 0.95, updated_at = clock_timestamp() where id = 'c0000000-0000-4000-8000-00000000000a';
select results_eq(
  $$select max_count, window_hours from public.community_publish_quota('c0000000-0000-4000-8000-00000000000a')$$,
  $$values (30, 24)$$, 'Confiance 0,95 : 30 par 24 h');
update public.profiles set trust = 0.3, updated_at = clock_timestamp() where id = 'c0000000-0000-4000-8000-00000000000a';

-- (6) Administrateur : pas de limite, vérifiée dès la revue IA passée.
select is(
  (select unlimited from public.community_publish_quota('c0000000-0000-4000-8000-0000000000ad')), true,
  'Administrateur sans limite');
select is(
  (select status from public.community_submit_version('c0000000-0000-4000-8000-0000000000ad',
     'd0000000-0000-4000-8000-0000000000a1', null, null, null, pg_temp.content('Tarte de l''admin'), null, 0.8)),
  'VERIFIED', 'Recette de l''administrateur vérifiée tout de suite');
select ok(
  (select f.official_variant_id from public.community_families f
     join public.community_variants va on va.family_id = f.id
    where va.source_recipe_id = 'd0000000-0000-4000-8000-0000000000a1') is not null,
  'Première variante vérifiée = variante officielle de sa famille');

-- (7) Copie d'une recette publique : rejoint la famille d'origine.
create temp table t_fork as
  select * from public.community_submit_version('c0000000-0000-4000-8000-00000000000b',
    'd0000000-0000-4000-8000-0000000000b1',
    (select id from public.community_variants where source_recipe_id = 'd0000000-0000-4000-8000-0000000000a1'),
    null, null, pg_temp.content('Tarte de Bob'), null, 0.9);
select is(
  (select va.family_id from public.community_variants va where va.id = (select variant_id from t_fork)),
  (select family_id from public.community_variants where source_recipe_id = 'd0000000-0000-4000-8000-0000000000a1'),
  'Une copie modifiée rejoint la famille de la recette copiée');

-- ---- En tant que E (connecté, récent) ----
set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-00000000000e","role":"authenticated"}', true);

-- (8) Visibilité : vérifiées et non vérifiées oui, refusées par l'IA non.
select is((select count(*)::int from public.community_versions where title = 'Tarte de l''admin'), 1, 'E voit une vérifiée');
select is((select count(*)::int from public.community_versions where title = 'Crêpes de Alice'), 1, 'E voit une non vérifiée (recherche explicite)');
select is((select count(*)::int from public.community_versions where title = 'Brouillon raté'), 0, 'E ne voit pas une refusée par l''IA');

-- (9) Aucune écriture directe.
select throws_ok(
  $$insert into public.community_families (title, title_normalized) values ('Pirate', 'pirate')$$,
  '42501', null, 'Insertion directe refusée');
select throws_ok(
  $$update public.profiles set role = 'admin' where id = 'c0000000-0000-4000-8000-00000000000e'$$,
  '42501', null, 'Un utilisateur ne peut pas se donner le rôle admin');

-- (10) E (compte récent, sans recette) ne peut pas donner d'avis ; étoiles seulement après ajout.
select is(public.community_i_can_review(), false, 'Compte récent : pas d''avis');
select throws_ok(
  $$select public.community_review((select id from public.community_versions where title = 'Crêpes de Alice'), true)$$,
  'P0001', 'not_eligible', 'Avis refusé pour un compte non éligible');
select throws_ok(
  $$select * from public.community_rate((select id from public.community_variants where author_pseudo = 'alice' limit 1), 4)$$,
  'P0001', 'not_eligible', 'Noter sans avoir ajouté ni cuisiné : refusé');
select is(
  (select content ->> 'title' from public.community_save(
     (select variant_id from public.community_versions where title = 'Tarte de l''admin'))),
  'Tarte de l''admin', 'Ajouter à mes recettes renvoie le contenu à copier');
select is(
  (select rating_avg from public.community_rate(
     (select variant_id from public.community_versions where title = 'Tarte de l''admin'), 4)),
  4.00::numeric, 'Après ajout : note acceptée');

-- ---- Relecteurs ----
-- (11) L'auteur ne relit pas sa recette.
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-00000000000a","role":"authenticated"}', true);
select throws_ok(
  $$select public.community_review((select id from public.community_versions where title = 'Crêpes de Alice'), true)$$,
  'P0001', 'own_recipe', 'L''auteur ne relit pas sa recette');

-- (12) 2 approbations : toujours non vérifiée ; la 3e la vérifie.
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-00000000000b","role":"authenticated"}', true);
select is(public.community_review((select id from public.community_versions where title = 'Crêpes de Alice'), true),
  'UNVERIFIED', '1re approbation');
select throws_ok(
  $$select public.community_review((select id from public.community_versions where title = 'Crêpes de Alice'), true)$$,
  'P0001', 'already_reviewed', 'Un seul avis par version');
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-00000000000c","role":"authenticated"}', true);
select is(public.community_review((select id from public.community_versions where title = 'Crêpes de Alice'), true),
  'UNVERIFIED', '2e approbation');
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-00000000000d","role":"authenticated"}', true);
select is(public.community_review((select id from public.community_versions where title = 'Crêpes de Alice'), true),
  'VERIFIED', '3e approbation : vérifiée');

-- (13) Une nouvelle version en cours de vérification ne cache pas la version vérifiée.
reset role;
select is(
  (select status from public.community_submit_version('c0000000-0000-4000-8000-0000000000ad',
     'd0000000-0000-4000-8000-0000000000a2', null, null, null, pg_temp.content('Gratin admin'), null, 0.8)),
  'VERIFIED', 'Préparation : recette vérifiée');
update public.profiles set role = 'user', updated_at = clock_timestamp() where id = 'c0000000-0000-4000-8000-0000000000ad';
select is(
  (select status from public.community_submit_version('c0000000-0000-4000-8000-0000000000ad',
     'd0000000-0000-4000-8000-0000000000a2', null, null, null, pg_temp.content('Gratin admin v2'), null, 0.8)),
  'UNVERIFIED', 'Nouvelle version (compte devenu normal) : non vérifiée');
select is(
  (select v.title from public.community_variants va join public.community_versions v on v.id = va.current_version_id
    where va.source_recipe_id = 'd0000000-0000-4000-8000-0000000000a2'),
  'Gratin admin', 'La version vérifiée reste montrée pendant la vérification de la nouvelle');
update public.profiles set role = 'admin', updated_at = clock_timestamp() where id = 'c0000000-0000-4000-8000-0000000000ad';

-- (14) L'avis de l'administrateur tranche.
set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-0000000000ad","role":"authenticated"}', true);
select is(public.community_review((select id from public.community_versions where title = 'Tarte de Bob'), false),
  'REJECTED', 'Refus de l''administrateur : refusée tout de suite');

-- (15) Signalement « droits d'auteur » : masquée tout de suite ; l'administrateur la rétablit.
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-00000000000e","role":"authenticated"}', true);
select is(public.community_report((select variant_id from public.community_versions where title = 'Crêpes de Alice'),
  'COPYRIGHT', 'Recopiée d''un livre'), true, 'Signalement droits d''auteur : masquée');
select is((select count(*)::int from public.community_versions where title = 'Crêpes de Alice'), 0,
  'Une variante masquée n''est plus visible');
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-0000000000ad","role":"authenticated"}', true);
select lives_ok(
  $$select public.community_admin_set_hidden((select variant_id from public.community_versions where title = 'Crêpes de Alice'), false)$$,
  'L''administrateur rétablit la variante');

-- (16 bis) Rattachement : familles proches d'un titre (sans accents ni casse) ; ma limite.
reset role;
select is(
  (select title from public.community_family_candidates('CREPES DE ALICE', 3) limit 1),
  'Crêpes de Alice', 'Famille la plus proche d''un titre, sans accents ni casse');
set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"c0000000-0000-4000-8000-00000000000e","role":"authenticated"}', true);
select results_eq(
  $$select max_count, used, unlimited from public.community_my_quota()$$,
  $$values (5, 0, false)$$, 'Ma limite : 5, aucune publication');

-- (16) Le pseudo suit le profil.
reset role;
update public.profiles set pseudo = 'alice_cuisine', updated_at = clock_timestamp() where id = 'c0000000-0000-4000-8000-00000000000a';
select is(
  (select author_pseudo from public.community_variants where source_recipe_id = 'd0000000-0000-4000-8000-000000000001'),
  'alice_cuisine', 'Changement de pseudo répercuté sur les variantes');

select finish();
rollback;
