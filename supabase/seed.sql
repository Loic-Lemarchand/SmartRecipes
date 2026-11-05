-- seed.sql — données de développement local (supabase db reset applique ce fichier).
-- Deux utilisateurs de test et quelques recettes. NE PAS utiliser en production.

-- Utilisateurs de test (le trigger handle_new_user crée profil + préférences).
-- Mot de passe : « password123 » (hash bcrypt fixe pour le dev local).
insert into auth.users (id, instance_id, aud, role, email, encrypted_password,
                        email_confirmed_at, created_at, updated_at,
                        raw_app_meta_data, raw_user_meta_data)
values
  ('11111111-1111-4111-8111-111111111111', '00000000-0000-0000-0000-000000000000',
   'authenticated', 'authenticated', 'alice@example.com',
   crypt('password123', gen_salt('bf')), now(), now(), now(),
   '{"provider":"email","providers":["email"]}', '{}'),
  ('22222222-2222-4222-8222-222222222222', '00000000-0000-0000-0000-000000000000',
   'authenticated', 'authenticated', 'bob@example.com',
   crypt('password123', gen_salt('bf')), now(), now(), now(),
   '{"provider":"email","providers":["email"]}', '{}')
on conflict (id) do nothing;

-- GoTrue lit ces jetons comme du texte : laissés à NULL, la connexion échoue (« Scan error »,
-- erreur 500) et l'app répond « E-mail ou mot de passe incorrect ».
update auth.users
   set confirmation_token = coalesce(confirmation_token, ''),
       recovery_token = coalesce(recovery_token, ''),
       email_change_token_new = coalesce(email_change_token_new, ''),
       email_change_token_current = coalesce(email_change_token_current, ''),
       email_change = coalesce(email_change, ''),
       phone_change = coalesce(phone_change, ''),
       phone_change_token = coalesce(phone_change_token, ''),
       reauthentication_token = coalesce(reauthentication_token, '')
 where id in ('11111111-1111-4111-8111-111111111111', '22222222-2222-4222-8222-222222222222');

-- Pseudos (PATCH autorisé par la RLS ; ici en tant que postgres, la RLS est contournée).
update public.profiles set pseudo = 'alice' where id = '11111111-1111-4111-8111-111111111111';
update public.profiles set pseudo = 'bob'   where id = '22222222-2222-4222-8222-222222222222';

-- Recettes d'Alice.
insert into public.recipes (id, owner_id, origin, title, description, servings,
                            prep_time, cook_time, total_time, difficulty, tags, diet_flags, language)
values
  ('aaaaaaa1-0000-4000-8000-000000000001', '11111111-1111-4111-8111-111111111111',
   'CREATED', 'Crème brûlée', 'Dessert classique', 4, 20, 50, 70, 'MEDIUM',
   array['dessert','classique'], array['VEGETARIAN'], 'fr'),
  ('aaaaaaa1-0000-4000-8000-000000000002', '11111111-1111-4111-8111-111111111111',
   'IMPORTED', 'Tarte tatin', 'Tarte aux pommes renversée', 6, 30, 45, 75, 'MEDIUM',
   array['dessert','pomme'], array['VEGETARIAN'], 'fr')
on conflict (id) do nothing;

insert into public.ingredients (id, recipe_id, owner_id, position, name, normalized_name, quantity, unit)
values
  ('bbbbbbb1-0000-4000-8000-000000000001', 'aaaaaaa1-0000-4000-8000-000000000001',
   '11111111-1111-4111-8111-111111111111', 0, 'Crème fraîche', 'creme fraiche', 500, 'ML'),
  ('bbbbbbb1-0000-4000-8000-000000000002', 'aaaaaaa1-0000-4000-8000-000000000001',
   '11111111-1111-4111-8111-111111111111', 1, 'Sucre', 'sucre', 100, 'G')
on conflict (id) do nothing;

insert into public.steps (id, recipe_id, owner_id, position, text)
values
  ('ccccccc1-0000-4000-8000-000000000001', 'aaaaaaa1-0000-4000-8000-000000000001',
   '11111111-1111-4111-8111-111111111111', 0, 'Préchauffer le four à 150°C.')
on conflict (id) do nothing;

-- Recette de Bob (isolation RLS : invisible pour Alice).
insert into public.recipes (id, owner_id, origin, title, servings, total_time, difficulty, language)
values
  ('ddddddd1-0000-4000-8000-000000000001', '22222222-2222-4222-8222-222222222222',
   'CREATED', 'Pâtes carbonara', 2, 25, 'EASY', 'fr')
on conflict (id) do nothing;
