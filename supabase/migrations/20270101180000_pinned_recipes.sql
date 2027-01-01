-- Recettes épinglées « à faire » (demandé par Loïc le 2027-01-01) : date de l'épingle, null = pas épinglée.
-- État personnel, comme le favori : jamais partagé avec la famille ni les groupes.
-- À appliquer AVANT toute version de l'application ou du site qui lit `pinned_at`.

alter table public.user_recipe_state
  add column pinned_at timestamptz;

comment on column public.user_recipe_state.pinned_at is 'Recette épinglée « à faire » depuis cette date ; null : pas épinglée.';
