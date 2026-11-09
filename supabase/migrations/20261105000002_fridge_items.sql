-- 20261105000002_fridge_items.sql
-- « Mon frigo » suit le compte (demandé le 2026-11-05) : la liste était gardée sur le téléphone
-- seulement. Elle est effacée de l'appareil à la déconnexion et retrouvée à la connexion suivante.
-- Colonne distincte de pantry_staples : celle-ci exclut des produits des listes de courses, ce que le
-- contenu du frigo ne doit pas faire. Les policies de user_preferences (0013) couvrent la colonne.

alter table public.user_preferences
  add column fridge_items text[] not null default '{}'
    check (cardinality(fridge_items) <= 200)
    check (char_length(array_to_string(fridge_items, '')) <= 16000);
