-- 20260301000012_realtime.sql
-- Publication Realtime (design §4.7). Les événements respectent la RLS (l'abonné ne reçoit que ses
-- lignes). profiles n'est PAS publié (rafraîchi au pull).

alter publication supabase_realtime add table public.recipes, public.ingredients, public.steps,
  public.collections, public.collection_recipes, public.shopping_lists, public.shopping_items,
  public.user_recipe_state, public.cook_events, public.user_preferences, public.device_sessions;
