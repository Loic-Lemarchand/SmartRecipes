-- community_app.test.sql — étape C3 (20261104000003) : pseudo public, ma publication, variantes
-- du plat d'une recette privée. Ids au préfixe c2…/d2….
begin;
select plan(16);

-- H : auteur ; I : autre auteur ; J : pseudo « Julie » déjà pris.
insert into auth.users (id, aud, role, email, created_at) values
  ('c2000000-0000-4000-8000-00000000000a', 'authenticated', 'authenticated', 'ch@t.dev', now()),
  ('c2000000-0000-4000-8000-00000000000b', 'authenticated', 'authenticated', 'ci@t.dev', now()),
  ('c2000000-0000-4000-8000-00000000000c', 'authenticated', 'authenticated', 'cj@t.dev', now())
on conflict (id) do nothing;
update public.profiles set pseudo = 'Julie', updated_at = clock_timestamp() where id = 'c2000000-0000-4000-8000-00000000000c';
update public.profiles set pseudo = 'henri', updated_at = clock_timestamp() where id = 'c2000000-0000-4000-8000-00000000000a';

insert into public.recipes (id, owner_id, origin, title) values
  ('d2000000-0000-4000-8000-000000000001', 'c2000000-0000-4000-8000-00000000000a', 'CREATED', 'Crêpes de Mamie'),
  ('d2000000-0000-4000-8000-000000000002', 'c2000000-0000-4000-8000-00000000000a', 'CREATED', 'Crêpes à la bière'),
  ('d2000000-0000-4000-8000-000000000003', 'c2000000-0000-4000-8000-00000000000a', 'CREATED', 'Tarte aux pommes'),
  ('d2000000-0000-4000-8000-000000000004', 'c2000000-0000-4000-8000-00000000000b', 'CREATED', 'Crêpes légères');

create function pg_temp.content(p_title text) returns jsonb language sql as $$
  select jsonb_build_object('title', p_title, 'ingredients', jsonb_build_array('a', 'b', 'c'),
                            'steps', jsonb_build_array('Mélanger.', 'Cuire.'), 'tags', jsonb_build_array('dessert'),
                            'thumb_path', 'v/' || md5(p_title) || '_thumb.webp');
$$;

-- Publications : H « Crêpes de Mamie » crée le plat « Crêpes » ; I y ajoute la sienne, une refusée
-- par l'IA et une masquée.
select status from public.community_submit_version('c2000000-0000-4000-8000-00000000000a',
  'd2000000-0000-4000-8000-000000000001', null, null, 'Crêpes', pg_temp.content('Crêpes de Mamie'), 'v/m.webp', 0.9);
select set_config('test.family', (select family_id::text from public.community_variants
  where source_recipe_id = 'd2000000-0000-4000-8000-000000000001'), true);
select status from public.community_submit_version('c2000000-0000-4000-8000-00000000000b',
  'd2000000-0000-4000-8000-000000000004', null, current_setting('test.family')::uuid, null, pg_temp.content('Crêpes légères'), null, 0.8);
select status from public.community_submit_version('c2000000-0000-4000-8000-00000000000b',
  'd2000000-0000-4000-8000-000000000098', null, current_setting('test.family')::uuid, null, pg_temp.content('Crêpes ratées'), null, 0.2);
select status from public.community_submit_version('c2000000-0000-4000-8000-00000000000b',
  'd2000000-0000-4000-8000-000000000099', null, current_setting('test.family')::uuid, null, pg_temp.content('Crêpes masquées'), null, 0.9);
update public.community_variants set hidden_at = now() where source_recipe_id = 'd2000000-0000-4000-8000-000000000099';
-- Comme community_report / community_admin_set_hidden : recompte du plat après masquage.
select public.community_refresh_variant(id) from public.community_variants
 where source_recipe_id = 'd2000000-0000-4000-8000-000000000099';

set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"c2000000-0000-4000-8000-00000000000a","role":"authenticated"}', true);

-- (1) Pseudo : format, mots réservés, unicité sans casse, puis succès répercuté sur les variantes.
select throws_ok($$select public.community_set_pseudo('ab')$$, 'P0001', 'pseudo_invalid', 'Trop court');
select throws_ok($$select public.community_set_pseudo('___')$$, 'P0001', 'pseudo_invalid', 'Au moins une lettre');
select throws_ok($$select public.community_set_pseudo('Ad-min')$$, 'P0001', 'pseudo_reserved', 'Mot réservé');
select throws_ok($$select public.community_set_pseudo('JULIE')$$, 'P0001', 'pseudo_taken', 'Déjà pris (sans casse)');
reset role;
-- Profil modifié depuis un téléphone à l'horloge en avance (accepté jusqu'à 5 min) : le pseudo passe quand même.
update public.profiles set bio = 'Cuisine', updated_at = now() + interval '3 minutes'
 where id = 'c2000000-0000-4000-8000-00000000000a';
set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"c2000000-0000-4000-8000-00000000000a","role":"authenticated"}', true);
select is(public.community_set_pseudo('  Henri_Cuisine '), 'Henri_Cuisine', 'Pseudo enregistré (espaces retirés, horloge en avance)');
select is((select author_pseudo from public.community_variants where source_recipe_id = 'd2000000-0000-4000-8000-000000000001'),
  'Henri_Cuisine', 'Le nouveau pseudo suit sur les variantes');

-- (2) Ma publication.
select results_eq(
  $$select latest_status, family_title, variant_count, latest_number from public.community_my_publication('d2000000-0000-4000-8000-000000000001')$$,
  $$values ('UNVERIFIED'::text, 'Crêpes'::text, 2, 1)$$, 'Publication : en attente, plat « Crêpes », 2 variantes visibles');
select is((select count(*)::int from public.community_my_publication('d2000000-0000-4000-8000-000000000003')), 0,
  'Recette jamais publiée : aucune ligne');

-- (3) Variantes du plat : les 2 visibles, la mienne marquée ; refusée et masquée exclues.
select results_eq(
  $$select title, is_mine from public.community_recipe_variants('d2000000-0000-4000-8000-000000000001') order by title$$,
  $$values ('Crêpes de Mamie'::text, true), ('Crêpes légères'::text, false)$$, 'Variantes visibles du plat');
select is((select thumb_path from public.community_recipe_variants('d2000000-0000-4000-8000-000000000001') where is_mine),
  'v/' || md5('Crêpes de Mamie') || '_thumb.webp', 'Miniature publique renvoyée');
select is((select count(*)::int from public.community_recipe_variants('d2000000-0000-4000-8000-000000000002')), 2,
  'Recette non publiée « Crêpes à la bière » : variantes du plat « Crêpes »');
select is((select count(*)::int from public.community_recipe_variants('d2000000-0000-4000-8000-000000000003')), 0,
  'Aucun plat pour « Tarte aux pommes »');

-- (4) La recette privée d'un autre ne révèle rien.
select is((select count(*)::int from public.community_my_publication('d2000000-0000-4000-8000-000000000004'))
        + (select count(*)::int from public.community_recipe_variants('d2000000-0000-4000-8000-000000000004')), 0,
  'Recette d''un autre : rien');

-- (5) Correspondance par mots (20261109000001) : plats proches, titre envoyé par le téléphone.
reset role;
select status from public.community_submit_version('c2000000-0000-4000-8000-00000000000b',
  'd2000000-0000-4000-8000-000000000097', null, null, 'Crêpes Suzette', pg_temp.content('Crêpes Suzette'), null, 0.9);
set local role authenticated;
select set_config('request.jwt.claims', '{"sub":"c2000000-0000-4000-8000-00000000000a","role":"authenticated"}', true);
select is(public.community_dish_words('les vraies cookies ultimes aux eclats de chocolat'),
  array['cookie', 'eclat', 'chocolat'], 'Mots du plat : mots vides et de présentation retirés, singulier');
select results_eq(
  $$select match_kind, count(*)::int from public.community_recipe_variants('d2000000-0000-4000-8000-000000000002')
     group by match_kind order by match_kind$$,
  $$values ('related'::text, 1), ('same'::text, 2)$$,
  '« Crêpes à la bière » : plat « Crêpes », puis « Crêpes Suzette » en plat proche');
select is((select count(*)::int from public.community_recipe_variants('d2000000-0000-4000-8000-000000000003',
            p_title => 'Les vraies crêpes faciles') where match_kind = 'same'), 2,
  'Titre du téléphone (recette pas encore envoyée ou renommée) : plat « Crêpes »');

select finish();
rollback;
