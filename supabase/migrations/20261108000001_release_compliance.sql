-- Préparation de la publication sur Google Play (2026-11-08) : preuve d'acceptation des conditions,
-- signalement des résultats de l'IA (règle Google Play sur le contenu généré par IA) et suspension
-- d'un utilisateur par l'administrateur (règle sur le contenu des utilisateurs).

-- ---------------------------------------------------------------------------------------------
-- 1. Acceptation des documents (conditions, règles de la communauté) : version et date, par compte.
-- ---------------------------------------------------------------------------------------------
create table public.legal_acceptances (
  user_id     uuid not null references auth.users(id) on delete cascade,
  document    text not null check (document in ('terms', 'community_rules')),
  version     int  not null check (version between 1 and 1000),
  accepted_at timestamptz not null default now(),
  primary key (user_id, document, version)
);
alter table public.legal_acceptances enable row level security;
create policy legal_acceptances_select_own on public.legal_acceptances
  for select to authenticated using (user_id = (select auth.uid()));

create or replace function public.accept_legal(p_document text, p_version int) returns void
language plpgsql security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid());
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  insert into public.legal_acceptances (user_id, document, version)
  values (v_user, p_document, p_version)
  on conflict do nothing;
end $$;
revoke execute on function public.accept_legal(text, int) from public, anon;
grant execute on function public.accept_legal(text, int) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 2. Signalement d'un résultat de l'IA (illustration, recette inventée, réponse, frigo).
--    Invités autorisés : le signalement porte sur ce que l'IA leur a montré.
-- ---------------------------------------------------------------------------------------------
create table public.ai_reports (
  id          uuid primary key default gen_random_uuid(),
  user_id     uuid references auth.users(id) on delete set null,
  kind        text not null check (kind in ('ILLUSTRATION', 'RECIPE', 'ANSWER', 'FRIDGE', 'OTHER')),
  reason      text not null check (reason in ('OFFENSIVE', 'DANGEROUS', 'WRONG', 'OTHER')),
  recipe_id   uuid,
  excerpt     text check (char_length(excerpt) <= 2000),
  note        text check (char_length(note) <= 500),
  status      text not null default 'OPEN' check (status in ('OPEN', 'DONE')),
  created_at  timestamptz not null default now()
);
create index ai_reports_open_idx on public.ai_reports (created_at desc) where status = 'OPEN';
alter table public.ai_reports enable row level security;
-- Aucune politique : écriture et lecture par les fonctions ci-dessous uniquement.

create or replace function public.report_ai_result(
  p_kind text, p_reason text, p_recipe uuid, p_excerpt text, p_note text
) returns void
language plpgsql security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid());
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  -- Garde-fou contre l'abus : 20 signalements par jour et par utilisateur.
  if (select count(*) from public.ai_reports r
       where r.user_id = v_user and r.created_at > now() - interval '1 day') >= 20 then
    raise exception 'rate_limited' using errcode = 'P0001';
  end if;
  insert into public.ai_reports (user_id, kind, reason, recipe_id, excerpt, note)
  values (v_user, p_kind, p_reason, p_recipe, left(p_excerpt, 2000), left(nullif(btrim(p_note), ''), 500));
end $$;
revoke execute on function public.report_ai_result(text, text, uuid, text, text) from public, anon;
grant execute on function public.report_ai_result(text, text, uuid, text, text) to authenticated;

create or replace function public.admin_ai_reports()
returns table (id uuid, kind text, reason text, excerpt text, note text, created_at timestamptz)
language plpgsql stable security definer set search_path = '' as $$
begin
  if not public.community_is_admin((select auth.uid())) then raise exception 'not_admin'; end if;
  return query
    select r.id, r.kind, r.reason, r.excerpt, r.note, r.created_at
      from public.ai_reports r where r.status = 'OPEN' order by r.created_at desc limit 100;
end $$;
revoke execute on function public.admin_ai_reports() from public, anon;
grant execute on function public.admin_ai_reports() to authenticated;

create or replace function public.admin_close_ai_report(p_report uuid) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if not public.community_is_admin((select auth.uid())) then raise exception 'not_admin'; end if;
  update public.ai_reports set status = 'DONE' where id = p_report;
end $$;
revoke execute on function public.admin_close_ai_report(uuid) from public, anon;
grant execute on function public.admin_close_ai_report(uuid) to authenticated;

-- Signalements purgés après un an.
select cron.schedule('ai-reports-purge', '17 4 * * *',
  $$delete from public.ai_reports where created_at < now() - interval '1 year'$$);

-- ---------------------------------------------------------------------------------------------
-- 3. Suspension d'un utilisateur : ses recettes publiques sont masquées ; il ne peut plus publier,
--    noter, donner un avis ni signaler. La levée de la suspension ne réaffiche rien d'office.
-- ---------------------------------------------------------------------------------------------
alter table public.profiles add column suspended_at timestamptz;

create or replace function public.is_suspended(p_user uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.profiles p where p.id = p_user and p.suspended_at is not null)
$$;
revoke execute on function public.is_suspended(uuid) from public, anon;
grant execute on function public.is_suspended(uuid) to authenticated;

create or replace function public.tg_not_suspended() returns trigger
language plpgsql set search_path = '' as $$
begin
  if public.is_suspended((select auth.uid())) then
    raise exception 'suspended' using errcode = 'P0001';
  end if;
  return new;
end $$;
create trigger community_reviews_not_suspended before insert on public.community_reviews
  for each row execute function public.tg_not_suspended();
create trigger community_ratings_not_suspended before insert or update on public.community_ratings
  for each row execute function public.tg_not_suspended();
create trigger community_reports_not_suspended before insert on public.community_reports
  for each row execute function public.tg_not_suspended();

-- Auteur d'une recette publique, pour la suspension depuis l'écran d'administration.
create or replace function public.community_admin_suspend(p_variant uuid, p_suspend boolean) returns void
language plpgsql security definer set search_path = '' as $$
declare v_author uuid; v_variant uuid;
begin
  if not public.community_is_admin((select auth.uid())) then raise exception 'not_admin'; end if;
  select va.author_id into v_author from public.community_variants va where va.id = p_variant;
  if v_author is null then raise exception 'not_found'; end if;
  if public.community_is_admin(v_author) then raise exception 'not_allowed'; end if;
  perform set_config('smartrecipes.server_write', 'on', true);
  update public.profiles set suspended_at = case when p_suspend then coalesce(suspended_at, now()) end
   where id = v_author;
  if p_suspend then
    for v_variant in
      select va.id from public.community_variants va where va.author_id = v_author and va.hidden_at is null
    loop
      update public.community_variants set hidden_at = now(), updated_at = now() where id = v_variant;
      perform public.community_refresh_variant(v_variant);
    end loop;
  end if;
end $$;
revoke execute on function public.community_admin_suspend(uuid, boolean) from public, anon;
grant execute on function public.community_admin_suspend(uuid, boolean) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 4. Provenance de la photo d'une recette (JSON `{source, author, license, url}`, posé par l'app) :
--    seules les photos de l'utilisateur, libres de droits ou dessinées par l'IA sont publiées.
-- ---------------------------------------------------------------------------------------------
alter table public.recipes add column image_credit text check (char_length(image_credit) <= 1000);
