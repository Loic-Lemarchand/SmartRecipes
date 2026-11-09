-- 20261109000002_ai_usage_mammouth.sql
-- Mammouth AI (2026-11-09) devient le fournisseur par défaut des tâches texte : le journal du coût
-- de l'IA (`ai_usage`) doit accepter ce fournisseur, sinon les appels ne sont plus comptés.

alter table public.ai_usage drop constraint if exists ai_usage_provider_check;
alter table public.ai_usage
  add constraint ai_usage_provider_check check (provider in ('gemini', 'deepseek', 'mammouth'));
