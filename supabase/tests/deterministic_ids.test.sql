-- deterministic_ids.test.sql — vecteurs UUID v5 identiques à DeterministicIdsTest (design §4.3).
begin;
select plan(3);

-- Contrôle de l'algorithme (vecteur public RFC/connus).
select is(
  extensions.uuid_generate_v5('6ba7b810-9dad-11d1-80b4-00c04fd430c8', 'python.org')::text,
  '886313e1-3b8a-5372-9b90-0c9aee199e5d',
  'uuid_generate_v5(DNS, "python.org") = vecteur public');

-- userRecipeState(owner, recipe) avec l'espace de noms dédié.
select is(
  extensions.uuid_generate_v5('3f6c2a1e-8b4d-4c7a-9e21-5d0b7f9a6c13',
    '11111111-1111-4111-8111-111111111111' || ':' || '22222222-2222-4222-8222-222222222222')::text,
  '4724a2df-7760-581e-b82e-a6c0f464e7ac',
  'userRecipeState : vecteur fixe');

-- collectionRecipe(collection, recipe).
select is(
  extensions.uuid_generate_v5('a7d94e05-2c61-4f3b-8a5e-91c2e6b04d78',
    '33333333-3333-4333-8333-333333333333' || ':' || '22222222-2222-4222-8222-222222222222')::text,
  '3689fe6f-e069-5fb3-8716-3acda2734787',
  'collectionRecipe : vecteur fixe');

select finish();
rollback;
