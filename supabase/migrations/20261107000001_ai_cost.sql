-- 20261107000001_ai_cost.sql
-- Coût de l'IA (demandé le 2026-11-07) :
-- 1. journal de chaque appel IA (fournisseur, modèle, jetons, coût estimé) pour connaître le coût
--    réel par utilisateur et par mois ; lu par le propriétaire (éditeur SQL), jamais par l'app ;
-- 2. limite quotidienne séparée pour les images générées (bien plus chères qu'un appel texte) :
--    au-delà, l'illustration est dessinée en SVG par un modèle texte.

create table public.ai_usage (
  id            bigserial primary key,
  created_at    timestamptz not null default now(),
  user_id       uuid references auth.users (id) on delete cascade,
  fn            text not null check (char_length(fn) <= 40),
  action        text not null check (char_length(action) <= 40),
  provider      text not null check (provider in ('gemini', 'deepseek')),
  model         text not null check (char_length(model) <= 80),
  input_tokens  int not null default 0 check (input_tokens >= 0),
  cached_tokens int not null default 0 check (cached_tokens >= 0),
  output_tokens int not null default 0 check (output_tokens >= 0),
  images        int not null default 0 check (images >= 0),
  cost_usd      numeric(12, 6) not null default 0 check (cost_usd >= 0)
);
create index ai_usage_user_month on public.ai_usage (user_id, created_at);
create index ai_usage_created on public.ai_usage (created_at);
-- RLS sans politique : seul le rôle de service (fonctions Edge) écrit et lit.
alter table public.ai_usage enable row level security;
revoke all on public.ai_usage from anon, authenticated;

-- Coût par utilisateur et par mois (propriétaire, éditeur SQL).
create view public.ai_cost_per_user_month with (security_invoker = true) as
  select date_trunc('month', created_at) as month,
         user_id,
         count(*)                          as calls,
         sum(input_tokens)                 as input_tokens,
         sum(output_tokens)                as output_tokens,
         sum(images)                       as images,
         round(sum(cost_usd), 4)           as cost_usd
    from public.ai_usage
   group by 1, 2;
revoke all on public.ai_cost_per_user_month from anon, authenticated;

-- Images générées du jour, dans la ligne de quota existante.
alter table public.ai_import_quota add column images_used int not null default 0 check (images_used >= 0);

-- Réserve une image générée ; false si la limite du jour est atteinte (administrateur : illimité).
create or replace function public.consume_ai_image(p_user uuid, p_limit int)
returns boolean language plpgsql security definer set search_path = '' as $$
declare v_day date := (now() at time zone 'utc')::date; v_used int;
begin
  if public.community_is_admin(p_user) then return true; end if;
  insert into public.ai_import_quota (user_id, day) values (p_user, v_day) on conflict do nothing;
  select q.images_used into v_used from public.ai_import_quota q
   where q.user_id = p_user and q.day = v_day for update;
  if v_used >= p_limit then return false; end if;
  update public.ai_import_quota set images_used = images_used + 1, updated_at = now()
   where user_id = p_user and day = v_day;
  return true;
end $$;
revoke execute on function public.consume_ai_image(uuid, int) from public, anon, authenticated;

-- Journal gardé 13 mois (comparaison d'une année sur l'autre), purgé chaque nuit.
select cron.schedule(
  'smartrecipes-ai-usage-purge',
  '27 3 * * *',
  $$delete from public.ai_usage where created_at < now() - interval '13 months';$$
);
