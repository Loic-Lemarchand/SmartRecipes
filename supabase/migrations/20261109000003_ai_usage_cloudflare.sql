-- 20261109000003_ai_usage_cloudflare.sql
-- Cloudflare Workers AI (2026-11-09) devient le dernier secours des tâches texte : le journal du coût
-- de l'IA (`ai_usage`) doit accepter ce fournisseur (appels gratuits, coût 0), sinon ils ne sont pas comptés.

alter table public.ai_usage drop constraint if exists ai_usage_provider_check;
alter table public.ai_usage
  add constraint ai_usage_provider_check check (provider in ('gemini', 'deepseek', 'mammouth', 'cloudflare'));
