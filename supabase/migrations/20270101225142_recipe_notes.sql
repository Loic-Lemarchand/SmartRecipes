-- Notes d'une recette (demandé par Loïc le 2027-01-01) : conseils, astuces, variantes, conservation.
-- Elles ne font pas partie des étapes et suivent la recette (partage, export, Communauté), contrairement
-- à `user_recipe_state.personal_notes`, privées. Les fonctions de partage renvoient déjà toutes les
-- colonnes (to_jsonb). À appliquer AVANT toute version de l'application ou du site qui lit `notes`.

alter table public.recipes
  add column notes text check (char_length(notes) <= 4000);

comment on column public.recipes.notes is 'Conseils, variantes, conservation : hors des étapes, partagées avec la recette.';
