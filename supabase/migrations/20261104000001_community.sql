-- 20261104000001_community.sql
-- Communauté (V2, .kiro/specs/smart-recipes/community.md) : copies publiques des recettes,
-- familles de variantes, versions vérifiées par l'IA puis par la communauté, avis, étoiles,
-- signalements, événements. Tables jamais synchronisées dans la base locale privée. AUCUNE écriture
-- directe : tout passe par des fonctions security definer (search_path = '') qui appliquent les
-- règles. La bibliothèque privée et ses contraintes V1 (IMPORTED jamais PUBLIC…) ne changent pas.

-- ---------------------------------------------------------------------------------------------
-- 1. Profils : rôle et confiance. Jamais modifiables par l'utilisateur (privilèges par colonne,
--    0013 : seuls pseudo, avatar_url, bio, updated_at sont modifiables).
-- ---------------------------------------------------------------------------------------------
alter table public.profiles
  add column role  text not null default 'user' check (role in ('user', 'admin')),
  add column trust numeric(4, 3) not null default 0.300 check (trust between 0 and 1);

-- ---------------------------------------------------------------------------------------------
-- 2. Configuration : paliers de publication, seuils. Modifiable sans mise à jour de l'app.
-- ---------------------------------------------------------------------------------------------
create table public.community_config (
  key        text primary key,
  value      jsonb not null,
  updated_at timestamptz not null default now()
);
insert into public.community_config (key, value) values
  ('publish_tiers', '[
     {"min_trust": 0,    "max": 5,  "window_hours": 168},
     {"min_trust": 0.4,  "max": 2,  "window_hours": 24},
     {"min_trust": 0.6,  "max": 5,  "window_hours": 24},
     {"min_trust": 0.75, "max": 10, "window_hours": 24},
     {"min_trust": 0.9,  "max": 30, "window_hours": 24}
   ]'),
  ('verification', '{"min_approvals": 3, "weight_ratio": 2, "ai_min_score": 0.6, "report_hide_count": 3}'),
  ('reviewers', '{"min_account_days": 7, "min_own_recipes": 3}');

-- ---------------------------------------------------------------------------------------------
-- 3. Familles, variantes, versions.
-- ---------------------------------------------------------------------------------------------
create table public.community_families (
  id                  uuid primary key default gen_random_uuid(),
  title               text not null check (char_length(title) between 1 and 200),
  title_normalized    text not null,
  tags                text[] not null default '{}',
  official_variant_id uuid null,
  variant_count       int not null default 0 check (variant_count >= 0),
  created_at          timestamptz not null default now(),
  updated_at          timestamptz not null default now()
);
create index community_families_title_trgm
  on public.community_families using gin (title_normalized extensions.gin_trgm_ops);
create index community_families_tags on public.community_families using gin (tags);

create table public.community_variants (
  id                     uuid primary key default gen_random_uuid(),
  family_id              uuid not null references public.community_families(id) on delete cascade,
  -- Compte supprimé : auteur effacé, la variante reste (« Auteur supprimé »).
  author_id              uuid null references auth.users(id) on delete set null,
  author_pseudo          text null,
  -- Recette privée de l'auteur (pas de clé étrangère : elle peut être supprimée sans toucher la copie).
  source_recipe_id       uuid null,
  forked_from_variant_id uuid null references public.community_variants(id) on delete set null,
  current_version_id     uuid null,   -- dernière version VERIFIED (montrée)
  latest_version_id      uuid null,   -- dernière version soumise
  -- État public dénormalisé : la policy des variantes ne lit jamais les versions (pas de récursion).
  public_state           text not null default 'NONE' check (public_state in ('NONE', 'UNVERIFIED', 'VERIFIED')),
  rating_avg             numeric(3, 2) null,
  rating_count           int not null default 0 check (rating_count >= 0),
  score                  numeric(6, 4) not null default 0,
  popularity_day         numeric not null default 0,
  popularity_week        numeric not null default 0,
  hidden_at              timestamptz null,
  created_at             timestamptz not null default now(),
  updated_at             timestamptz not null default now()
);
create unique index community_variants_author_source_uq
  on public.community_variants (author_id, source_recipe_id)
  where author_id is not null and source_recipe_id is not null;
create index community_variants_family on public.community_variants (family_id);
create index community_variants_author on public.community_variants (author_id);

create table public.community_versions (
  id             uuid primary key default gen_random_uuid(),
  variant_id     uuid not null references public.community_variants(id) on delete cascade,
  number         int not null check (number >= 1),
  -- Contenu figé : title, description, servings, temps, difficulty, cuisine, tags, diet_flags,
  -- ingredients[], steps[], source_url, source_name, origin, language.
  content        jsonb not null,
  title          text not null check (char_length(title) between 1 and 200),
  tags           text[] not null default '{}',
  image_path     text null check (char_length(image_path) <= 512),
  status         text not null check (status in ('AI_REVIEW', 'AI_REJECTED', 'UNVERIFIED', 'VERIFIED', 'REJECTED', 'HIDDEN')),
  ai_score       numeric(4, 3) null check (ai_score between 0 and 1),
  ai_reasons     jsonb not null default '[]',
  approve_weight numeric not null default 0,
  reject_weight  numeric not null default 0,
  approve_count  int not null default 0,
  reject_count   int not null default 0,
  submitted_at   timestamptz not null default now(),
  decided_at     timestamptz null,
  unique (variant_id, number)
);
create index community_versions_status on public.community_versions (status);
create index community_versions_submitted on public.community_versions (submitted_at);

alter table public.community_variants
  add constraint community_variants_current_fk foreign key (current_version_id)
    references public.community_versions(id) on delete set null,
  add constraint community_variants_latest_fk foreign key (latest_version_id)
    references public.community_versions(id) on delete set null;
alter table public.community_families
  add constraint community_families_official_fk foreign key (official_variant_id)
    references public.community_variants(id) on delete set null;

-- ---------------------------------------------------------------------------------------------
-- 4. Avis, étoiles, signalements, événements.
-- ---------------------------------------------------------------------------------------------
create table public.community_reviews (
  id          uuid primary key default gen_random_uuid(),
  version_id  uuid not null references public.community_versions(id) on delete cascade,
  reviewer_id uuid not null references auth.users(id) on delete cascade,
  approve     boolean not null,
  reasons     text[] not null default '{}' check (cardinality(reasons) <= 6),
  weight      numeric not null check (weight >= 0),
  created_at  timestamptz not null default now(),
  unique (version_id, reviewer_id)
);

create table public.community_ratings (
  variant_id uuid not null references public.community_variants(id) on delete cascade,
  user_id    uuid not null references auth.users(id) on delete cascade,
  stars      int not null check (stars between 1 and 5),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  primary key (variant_id, user_id)
);

create table public.community_reports (
  id          uuid primary key default gen_random_uuid(),
  variant_id  uuid not null references public.community_variants(id) on delete cascade,
  reporter_id uuid not null references auth.users(id) on delete cascade,
  reason      text not null check (reason in ('COPYRIGHT', 'INAPPROPRIATE', 'DANGEROUS', 'SPAM', 'OTHER')),
  note        text null check (char_length(note) <= 500),
  status      text not null default 'OPEN' check (status in ('OPEN', 'ACCEPTED', 'DISMISSED')),
  created_at  timestamptz not null default now(),
  unique (variant_id, reporter_id)
);

-- Un événement par personne, variante, type et jour : popularité et droit de noter.
create table public.community_events (
  variant_id uuid not null references public.community_variants(id) on delete cascade,
  user_id    uuid not null references auth.users(id) on delete cascade,
  kind       text not null check (kind in ('VIEW', 'SAVE', 'COOK')),
  day        date not null default (now() at time zone 'utc')::date,
  primary key (variant_id, user_id, kind, day)
);

-- ---------------------------------------------------------------------------------------------
-- 5. RLS : lecture seule, et seulement ce que chacun peut voir. Aucune policy d'écriture.
-- ---------------------------------------------------------------------------------------------
alter table public.community_config   enable row level security;
alter table public.community_families enable row level security;
alter table public.community_variants enable row level security;
alter table public.community_versions enable row level security;
alter table public.community_reviews  enable row level security;
alter table public.community_ratings  enable row level security;
alter table public.community_reports  enable row level security;
alter table public.community_events   enable row level security;

revoke all on public.community_config, public.community_families, public.community_variants,
  public.community_versions, public.community_reviews, public.community_ratings,
  public.community_reports, public.community_events from anon, authenticated;
grant select on public.community_config, public.community_families, public.community_variants,
  public.community_versions, public.community_reviews, public.community_ratings,
  public.community_reports to authenticated;

create or replace function public.community_is_admin(p_user uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.profiles p where p.id = p_user and p.role = 'admin');
$$;
revoke execute on function public.community_is_admin(uuid) from public, anon;
grant execute on function public.community_is_admin(uuid) to authenticated;

create policy community_config_read on public.community_config for select to authenticated using (true);
create policy community_families_read on public.community_families for select to authenticated using (true);

create policy community_variants_read on public.community_variants for select to authenticated using (
  (hidden_at is null and public_state <> 'NONE')
  or author_id = (select auth.uid())
  or public.community_is_admin((select auth.uid()))
);

create policy community_versions_read on public.community_versions for select to authenticated using (
  (status in ('VERIFIED', 'UNVERIFIED') and exists (
     select 1 from public.community_variants va where va.id = variant_id and va.hidden_at is null))
  or exists (select 1 from public.community_variants va where va.id = variant_id and va.author_id = (select auth.uid()))
  or public.community_is_admin((select auth.uid()))
);

create policy community_reviews_read_own on public.community_reviews for select to authenticated
  using (reviewer_id = (select auth.uid()) or public.community_is_admin((select auth.uid())));
create policy community_ratings_read_own on public.community_ratings for select to authenticated
  using (user_id = (select auth.uid()));
create policy community_reports_read on public.community_reports for select to authenticated
  using (reporter_id = (select auth.uid()) or public.community_is_admin((select auth.uid())));

-- ---------------------------------------------------------------------------------------------
-- 6. Fonctions : règles (community.md §3). Erreurs : exception au message stable (« quota_exceeded »…).
-- ---------------------------------------------------------------------------------------------

-- Titre normalisé d'une famille : minuscules, sans accents, espaces réduits.
create or replace function public.community_normalize(p_text text) returns text
language sql stable set search_path = '' as $$
  select regexp_replace(lower(extensions.unaccent('extensions.unaccent'::regdictionary, coalesce(p_text, ''))), '\s+', ' ', 'g');
$$;

-- Limite de publication selon la confiance (paliers de community_config) ; l'administrateur n'en a pas.
create or replace function public.community_publish_quota(p_user uuid)
returns table (allowed boolean, max_count int, used int, window_hours int, unlimited boolean)
language plpgsql stable security definer set search_path = '' as $$
declare v_trust numeric; v_tier jsonb; v_used int;
begin
  if public.community_is_admin(p_user) then
    return query select true, null::int, 0, null::int, true; return;
  end if;
  select coalesce(p.trust, 0.3) into v_trust from public.profiles p where p.id = p_user;
  v_trust := coalesce(v_trust, 0.3);
  select t into v_tier
    from public.community_config c, jsonb_array_elements(c.value) t
   where c.key = 'publish_tiers' and (t ->> 'min_trust')::numeric <= v_trust
   order by (t ->> 'min_trust')::numeric desc limit 1;
  select count(*)::int into v_used
    from public.community_versions v join public.community_variants va on va.id = v.variant_id
   where va.author_id = p_user
     and v.submitted_at > now() - make_interval(hours => (v_tier ->> 'window_hours')::int);
  return query select v_used < (v_tier ->> 'max')::int, (v_tier ->> 'max')::int, v_used,
                      (v_tier ->> 'window_hours')::int, false;
end $$;
revoke execute on function public.community_publish_quota(uuid) from public, anon, authenticated;

-- Pour l'app : ma limite et ce qu'il en reste.
create or replace function public.community_my_quota()
returns table (allowed boolean, max_count int, used int, window_hours int, unlimited boolean)
language sql stable security definer set search_path = '' as $$
  select * from public.community_publish_quota((select auth.uid()));
$$;
revoke execute on function public.community_my_quota() from public, anon;
grant execute on function public.community_my_quota() to authenticated;

-- Peut donner un avis : administrateur, ou compte d'au moins N jours avec au moins M recettes.
create or replace function public.community_can_review(p_user uuid) returns boolean
language plpgsql stable security definer set search_path = '' as $$
declare v_cfg jsonb; v_created timestamptz; v_recipes int;
begin
  if p_user is null then return false; end if;
  if public.community_is_admin(p_user) then return true; end if;
  select value into v_cfg from public.community_config where key = 'reviewers';
  select u.created_at into v_created from auth.users u where u.id = p_user;
  select count(*)::int into v_recipes from public.recipes r where r.owner_id = p_user and r.deleted_at is null;
  return v_created is not null
     and v_created <= now() - make_interval(days => (v_cfg ->> 'min_account_days')::int)
     and v_recipes >= (v_cfg ->> 'min_own_recipes')::int;
end $$;
revoke execute on function public.community_can_review(uuid) from public, anon, authenticated;

create or replace function public.community_i_can_review() returns boolean
language sql stable security definer set search_path = '' as $$
  select public.community_can_review((select auth.uid()));
$$;
revoke execute on function public.community_i_can_review() from public, anon;
grant execute on function public.community_i_can_review() to authenticated;

-- Familles proches d'un titre (similarité trigramme), pour le rattachement par l'IA (Edge Function).
create or replace function public.community_family_candidates(p_title text, p_limit int default 5)
returns table (id uuid, title text, similarity real, variant_count int)
language sql stable security definer set search_path = '' as $$
  select f.id, f.title, extensions.similarity(f.title_normalized, public.community_normalize(p_title)), f.variant_count
    from public.community_families f
   where f.title_normalized operator(extensions.%) public.community_normalize(p_title)
   order by 3 desc limit least(greatest(p_limit, 1), 20);
$$;
revoke execute on function public.community_family_candidates(text, int) from public, anon, authenticated;

-- Recalcule l'état public d'une variante et le nombre de variantes publiques de sa famille.
create or replace function public.community_refresh_variant(p_variant uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare v_family uuid; v_current uuid; v_state text;
begin
  select v.id into v_current from public.community_versions v
   where v.variant_id = p_variant and v.status = 'VERIFIED' order by v.number desc limit 1;
  if v_current is not null then
    v_state := 'VERIFIED';
  elsif exists (select 1 from public.community_versions v where v.variant_id = p_variant and v.status = 'UNVERIFIED') then
    v_state := 'UNVERIFIED';
  else
    v_state := 'NONE';
  end if;
  update public.community_variants
     set current_version_id = v_current, public_state = v_state, updated_at = now()
   where id = p_variant
  returning family_id into v_family;
  update public.community_families f
     set variant_count = (select count(*) from public.community_variants va
                           where va.family_id = f.id and va.public_state <> 'NONE' and va.hidden_at is null),
         official_variant_id = coalesce(
           (select va.id from public.community_variants va
             where va.id = f.official_variant_id and va.public_state = 'VERIFIED' and va.hidden_at is null),
           (select va.id from public.community_variants va
             where va.family_id = f.id and va.public_state = 'VERIFIED' and va.hidden_at is null
             order by va.score desc, va.created_at limit 1)),
         updated_at = now()
   where f.id = v_family;
end $$;
revoke execute on function public.community_refresh_variant(uuid) from public, anon, authenticated;

-- Soumet une version (appelée par l'Edge Function community-publish après la revue IA, service_role).
-- Contrôle la limite et le contenu ; crée la famille et la variante au besoin. Une recette de
-- l'administrateur dont la revue IA passe est vérifiée tout de suite (démarrage, community.md §8).
create or replace function public.community_submit_version(
  p_author uuid, p_source_recipe_id uuid, p_forked_from uuid, p_family_id uuid, p_family_title text,
  p_content jsonb, p_image_path text, p_ai_score numeric, p_ai_reasons jsonb default '[]'
) returns table (variant_id uuid, version_id uuid, status text)
language plpgsql security definer set search_path = '' as $$
declare
  v_cfg jsonb; v_quota record; v_variant uuid; v_family uuid; v_number int; v_status text;
  v_version uuid; v_title text; v_tags text[]; v_admin boolean;
begin
  select value into v_cfg from public.community_config where key = 'verification';
  v_title := btrim(coalesce(p_content ->> 'title', ''));
  if v_title = '' or char_length(v_title) > 200
     or jsonb_array_length(coalesce(p_content -> 'ingredients', '[]')) < 3
     or jsonb_array_length(coalesce(p_content -> 'steps', '[]')) < 2 then
    raise exception 'content_incomplete';
  end if;
  select * into v_quota from public.community_publish_quota(p_author);
  if not v_quota.allowed then raise exception 'quota_exceeded'; end if;

  v_admin := public.community_is_admin(p_author);
  v_tags := coalesce(array(select jsonb_array_elements_text(coalesce(p_content -> 'tags', '[]'))), '{}');

  -- Variante existante de cette recette privée : nouvelle version.
  select va.id, va.family_id into v_variant, v_family from public.community_variants va
   where va.author_id = p_author and va.source_recipe_id = p_source_recipe_id;

  if v_variant is null then
    v_family := p_family_id;
    if v_family is null and p_forked_from is not null then
      select va.family_id into v_family from public.community_variants va where va.id = p_forked_from;
    end if;
    if v_family is null or not exists (select 1 from public.community_families f where f.id = v_family) then
      insert into public.community_families (title, title_normalized, tags)
      values (coalesce(nullif(btrim(p_family_title), ''), v_title),
              public.community_normalize(coalesce(nullif(btrim(p_family_title), ''), v_title)), v_tags)
      returning id into v_family;
    end if;
    insert into public.community_variants (family_id, author_id, author_pseudo, source_recipe_id, forked_from_variant_id)
    values (v_family, p_author, (select p.pseudo from public.profiles p where p.id = p_author),
            p_source_recipe_id, p_forked_from)
    returning id into v_variant;
  end if;

  select coalesce(max(v.number), 0) + 1 into v_number from public.community_versions v where v.variant_id = v_variant;
  v_status := case
    when p_ai_score is null or p_ai_score < (v_cfg ->> 'ai_min_score')::numeric then 'AI_REJECTED'
    when v_admin then 'VERIFIED'
    else 'UNVERIFIED'
  end;
  insert into public.community_versions (variant_id, number, content, title, tags, image_path, status,
                                          ai_score, ai_reasons, decided_at)
  values (v_variant, v_number, p_content, v_title, v_tags, p_image_path, v_status, p_ai_score,
          coalesce(p_ai_reasons, '[]'), case when v_status in ('VERIFIED', 'AI_REJECTED') then now() end)
  returning id into v_version;

  update public.community_variants set latest_version_id = v_version, updated_at = now() where id = v_variant;
  perform public.community_refresh_variant(v_variant);
  return query select v_variant, v_version, v_status;
end $$;
revoke execute on function public.community_submit_version(uuid, uuid, uuid, uuid, text, jsonb, text, numeric, jsonb)
  from public, anon, authenticated;

-- Avis sur une version non vérifiée (section « À vérifier »). Renvoie le nouveau statut.
-- L'avis de l'administrateur tranche (démarrage) ; sinon : vérifiée à N approbations avec un poids
-- d'approbation au moins `weight_ratio` fois celui des refus, refusée symétriquement.
create or replace function public.community_review(p_version uuid, p_approve boolean, p_reasons text[] default '{}')
returns text language plpgsql security definer set search_path = '' as $$
declare
  v_user uuid := (select auth.uid()); v_cfg jsonb; v_row public.community_versions%rowtype;
  v_author uuid; v_hidden timestamptz; v_weight numeric; v_admin boolean; v_status text;
  v_min int; v_ratio numeric;
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  select * into v_row from public.community_versions where id = p_version for update;
  if not found then raise exception 'not_found'; end if;
  select va.author_id, va.hidden_at into v_author, v_hidden from public.community_variants va where va.id = v_row.variant_id;
  if v_row.status <> 'UNVERIFIED' or v_hidden is not null then raise exception 'not_reviewable'; end if;
  if v_author = v_user then raise exception 'own_recipe'; end if;
  if not public.community_can_review(v_user) then raise exception 'not_eligible'; end if;

  v_admin := public.community_is_admin(v_user);
  select coalesce(p.trust, 0.3) into v_weight from public.profiles p where p.id = v_user;
  v_weight := coalesce(v_weight, 0.3);
  begin
    insert into public.community_reviews (version_id, reviewer_id, approve, reasons, weight)
    values (p_version, v_user, p_approve, coalesce(p_reasons[1:6], '{}'), v_weight);
  exception when unique_violation then
    raise exception 'already_reviewed';
  end;

  select value into v_cfg from public.community_config where key = 'verification';
  v_min := (v_cfg ->> 'min_approvals')::int;
  v_ratio := (v_cfg ->> 'weight_ratio')::numeric;

  update public.community_versions v
     set approve_count  = v.approve_count + case when p_approve then 1 else 0 end,
         reject_count   = v.reject_count + case when p_approve then 0 else 1 end,
         approve_weight = v.approve_weight + case when p_approve then v_weight else 0 end,
         reject_weight  = v.reject_weight + case when p_approve then 0 else v_weight end
   where v.id = p_version
  returning * into v_row;

  v_status := case
    when v_admin and p_approve then 'VERIFIED'
    when v_admin then 'REJECTED'
    when v_row.approve_count >= v_min and v_row.approve_weight >= v_ratio * v_row.reject_weight then 'VERIFIED'
    when v_row.reject_count >= v_min and v_row.reject_weight >= v_ratio * v_row.approve_weight then 'REJECTED'
    else 'UNVERIFIED'
  end;
  if v_status <> 'UNVERIFIED' then
    update public.community_versions set status = v_status, decided_at = now() where id = p_version;
    perform public.community_refresh_variant(v_row.variant_id);
  end if;
  return v_status;
end $$;
revoke execute on function public.community_review(uuid, boolean, text[]) from public, anon;
grant execute on function public.community_review(uuid, boolean, text[]) to authenticated;

-- Événement (vue, ajout, cuisine), une fois par jour et par type.
create or replace function public.community_record(p_variant uuid, p_kind text) returns void
language plpgsql security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid());
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  if p_kind not in ('VIEW', 'SAVE', 'COOK') then raise exception 'invalid_kind'; end if;
  if not exists (select 1 from public.community_variants va
                  where va.id = p_variant and va.hidden_at is null and va.public_state <> 'NONE') then
    raise exception 'not_found';
  end if;
  insert into public.community_events (variant_id, user_id, kind) values (p_variant, v_user, p_kind)
  on conflict do nothing;
end $$;
revoke execute on function public.community_record(uuid, text) from public, anon;
grant execute on function public.community_record(uuid, text) to authenticated;

-- « Ajouter à mes recettes » : enregistre l'ajout et renvoie le contenu de la version montrée
-- (vérifiée, sinon non vérifiée), que l'app copie dans la bibliothèque privée (origin FORKED).
create or replace function public.community_save(p_variant uuid)
returns table (version_id uuid, content jsonb, image_path text, author_pseudo text)
language plpgsql security definer set search_path = '' as $$
begin
  perform public.community_record(p_variant, 'SAVE');
  return query
    select v.id, v.content, v.image_path, va.author_pseudo
      from public.community_variants va
      join public.community_versions v on v.variant_id = va.id
     where va.id = p_variant and v.status in ('VERIFIED', 'UNVERIFIED')
     order by (v.status = 'VERIFIED') desc, v.number desc limit 1;
end $$;
revoke execute on function public.community_save(uuid) from public, anon;
grant execute on function public.community_save(uuid) to authenticated;

-- Étoiles : après avoir ajouté ou cuisiné la variante, jamais la sienne. Renvoie la nouvelle moyenne.
create or replace function public.community_rate(p_variant uuid, p_stars int)
returns table (rating_avg numeric, rating_count int)
language plpgsql security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid());
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  if p_stars is null or p_stars not between 1 and 5 then raise exception 'invalid_stars'; end if;
  if exists (select 1 from public.community_variants va where va.id = p_variant and va.author_id = v_user) then
    raise exception 'own_recipe';
  end if;
  if not exists (select 1 from public.community_events e
                  where e.variant_id = p_variant and e.user_id = v_user and e.kind in ('SAVE', 'COOK')) then
    raise exception 'not_eligible';
  end if;
  insert into public.community_ratings (variant_id, user_id, stars) values (p_variant, v_user, p_stars)
  on conflict (variant_id, user_id) do update set stars = excluded.stars, updated_at = now();
  update public.community_variants va
     set rating_avg = (select round(avg(r.stars)::numeric, 2) from public.community_ratings r where r.variant_id = va.id),
         rating_count = (select count(*) from public.community_ratings r where r.variant_id = va.id),
         updated_at = now()
   where va.id = p_variant;
  return query select va.rating_avg, va.rating_count from public.community_variants va where va.id = p_variant;
end $$;
revoke execute on function public.community_rate(uuid, int) from public, anon;
grant execute on function public.community_rate(uuid, int) to authenticated;

-- Signalement : « droits d'auteur » masque tout de suite (décision de l'administrateur) ; les autres
-- masquent à partir de N signalements ouverts de comptes distincts. Renvoie vrai si masquée.
create or replace function public.community_report(p_variant uuid, p_reason text, p_note text default null)
returns boolean language plpgsql security definer set search_path = '' as $$
declare v_user uuid := (select auth.uid()); v_cfg jsonb; v_open int; v_hide boolean := false;
begin
  if v_user is null then raise exception 'not_authenticated'; end if;
  if not exists (select 1 from public.community_variants va where va.id = p_variant) then
    raise exception 'not_found';
  end if;
  insert into public.community_reports (variant_id, reporter_id, reason, note)
  values (p_variant, v_user, p_reason, left(p_note, 500))
  on conflict (variant_id, reporter_id) do update set reason = excluded.reason, note = excluded.note;
  select value into v_cfg from public.community_config where key = 'verification';
  select count(*)::int into v_open from public.community_reports r where r.variant_id = p_variant and r.status = 'OPEN';
  v_hide := p_reason = 'COPYRIGHT' or v_open >= (v_cfg ->> 'report_hide_count')::int;
  if v_hide then
    update public.community_variants set hidden_at = coalesce(hidden_at, now()), updated_at = now() where id = p_variant;
    perform public.community_refresh_variant(p_variant);
  end if;
  return v_hide;
end $$;
revoke execute on function public.community_report(uuid, text, text) from public, anon;
grant execute on function public.community_report(uuid, text, text) to authenticated;

-- Administrateur : masquer ou rétablir une variante (clôt ses signalements ouverts).
create or replace function public.community_admin_set_hidden(p_variant uuid, p_hidden boolean) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if not public.community_is_admin((select auth.uid())) then raise exception 'not_admin'; end if;
  update public.community_variants
     set hidden_at = case when p_hidden then coalesce(hidden_at, now()) end, updated_at = now()
   where id = p_variant;
  update public.community_reports set status = case when p_hidden then 'ACCEPTED' else 'DISMISSED' end
   where variant_id = p_variant and status = 'OPEN';
  perform public.community_refresh_variant(p_variant);
end $$;
revoke execute on function public.community_admin_set_hidden(uuid, boolean) from public, anon;
grant execute on function public.community_admin_set_hidden(uuid, boolean) to authenticated;

-- ---------------------------------------------------------------------------------------------
-- 7. Pseudo : la copie dénormalisée suit le profil ; compte supprimé → plus de pseudo.
-- ---------------------------------------------------------------------------------------------
create or replace function public.community_tg_profile_pseudo() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if new.pseudo is distinct from old.pseudo then
    update public.community_variants set author_pseudo = new.pseudo where author_id = new.id;
  end if;
  return new;
end $$;
create trigger community_profile_pseudo after update of pseudo on public.profiles
  for each row execute function public.community_tg_profile_pseudo();

create or replace function public.community_tg_author_removed() returns trigger
language plpgsql set search_path = '' as $$
begin
  if new.author_id is null and old.author_id is not null then new.author_pseudo := null; end if;
  return new;
end $$;
create trigger community_author_removed before update of author_id on public.community_variants
  for each row execute function public.community_tg_author_removed();
