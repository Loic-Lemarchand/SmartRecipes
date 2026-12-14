-- 20261208054442_household.sql
-- Partage (S28, conception `.kiro/specs/smart-recipes/partage-foyer.md`, décisions du propriétaire du
-- 2026-12-07) : gratuit entre comptes (pas d'invité), deux sortes de cercles.
--   FAMILLE : une par compte, 6 personnes au plus ; liste de courses et planning communs, et les
--             recettes prévues au planning lisibles par tous.
--   GROUPE  : plusieurs par compte, 20 personnes au plus ; recettes communes seulement (partagées une à
--             une, lues en ligne, copiables), rien d'autre.
-- Invitation par code (8 caractères, 7 jours, usage unique) ; le lien d'invitation porte le même code.
-- Départ : on garde la liste et le planning (copie) ou on repart à vide, au choix de la personne.
-- Migration additive : une application plus ancienne continue de marcher (elle ignore household_id).

-- ---------------------------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------------------------

create table public.households (
  id          uuid primary key default gen_random_uuid(),
  kind        text not null check (kind in ('FAMILY', 'GROUP')),
  name        text not null check (char_length(btrim(name)) between 1 and 40),
  created_by  uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger households_sync before insert or update on public.households
  for each row execute function public.tg_sync_columns();
create index households_synced_idx on public.households (synced_at, id);

create table public.household_members (
  id           uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households(id) on delete cascade,
  user_id      uuid not null references auth.users(id) on delete cascade,
  kind         text not null check (kind in ('FAMILY', 'GROUP')),  -- copie de households.kind
  role         text not null default 'MEMBER' check (role in ('OWNER', 'MEMBER')),
  joined_at    timestamptz not null default now(),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger household_members_sync before insert or update on public.household_members
  for each row execute function public.tg_sync_columns();
-- Un départ = deleted_at (gardé : l'appareil de la personne partie doit l'apprendre au sync).
create unique index household_members_active_uq on public.household_members (household_id, user_id)
  where deleted_at is null;
create unique index household_members_one_family_uq on public.household_members (user_id)
  where deleted_at is null and kind = 'FAMILY';
create index household_members_user_idx on public.household_members (user_id);
create index household_members_synced_idx on public.household_members (household_id, synced_at, id);

create table public.household_invitations (
  id           uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households(id) on delete cascade,
  code_hash    text not null unique,            -- sha256 du code ; le code n'est jamais stocké
  created_by   uuid references auth.users(id) on delete set null,
  expires_at   timestamptz not null default now() + interval '7 days',
  used_by      uuid references auth.users(id) on delete set null,
  used_at      timestamptz,
  created_at   timestamptz not null default now()
);
create index household_invitations_household_idx on public.household_invitations (household_id);

-- Essais de code ratés (5 par heure et par compte).
create table public.household_join_attempts (
  user_id uuid not null references auth.users(id) on delete cascade,
  at      timestamptz not null default now()
);
create index household_join_attempts_idx on public.household_join_attempts (user_id, at);

-- Liste de courses d'une famille.
alter table public.shopping_lists
  add column household_id uuid references public.households(id) on delete set null;
create index shopping_lists_household_synced_idx on public.shopping_lists (household_id, synced_at, id)
  where household_id is not null;

-- Planning synchronisé (aussi sans famille : sauvegardé avec le compte).
create table public.meal_plan_entries (
  id           uuid primary key,
  owner_id     uuid not null default auth.uid() references auth.users(id) on delete cascade,  -- auteur
  household_id uuid references public.households(id) on delete set null,
  day          date not null,
  recipe_id    uuid not null,                   -- sans clé étrangère : la recette peut disparaître
  recipe_title text not null check (char_length(btrim(recipe_title)) between 1 and 200),
  servings     int not null check (servings between 1 and 100),
  position     double precision not null default 0,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger meal_plan_entries_sync before insert or update on public.meal_plan_entries
  for each row execute function public.tg_sync_columns();
create index meal_plan_entries_owner_synced_idx on public.meal_plan_entries (owner_id, synced_at, id);
create index meal_plan_entries_household_synced_idx on public.meal_plan_entries (household_id, synced_at, id)
  where household_id is not null;

-- Ce que le planning d'une semaine a mis dans la liste (« la liste suit le planning »).
create table public.meal_plan_weeks (
  id           uuid primary key,
  owner_id     uuid not null default auth.uid() references auth.users(id) on delete cascade,
  household_id uuid references public.households(id) on delete set null,
  monday       date not null,
  list_id      uuid,
  contribution jsonb not null default '{}' check (pg_column_size(contribution) <= 65536),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
create trigger meal_plan_weeks_sync before insert or update on public.meal_plan_weeks
  for each row execute function public.tg_sync_columns();
create index meal_plan_weeks_owner_synced_idx on public.meal_plan_weeks (owner_id, synced_at, id);
create index meal_plan_weeks_household_synced_idx on public.meal_plan_weeks (household_id, synced_at, id)
  where household_id is not null;

-- Recettes partagées dans un groupe (lues en ligne par les membres, jamais synchronisées).
create table public.group_recipes (
  id         uuid primary key default gen_random_uuid(),
  group_id   uuid not null references public.households(id) on delete cascade,
  recipe_id  uuid not null references public.recipes(id) on delete cascade,
  shared_by  uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);
create unique index group_recipes_uq on public.group_recipes (group_id, recipe_id);
create index group_recipes_recipe_idx on public.group_recipes (recipe_id);

-- ---------------------------------------------------------------------------------------------
-- Fonctions d'aide
-- ---------------------------------------------------------------------------------------------

-- Famille active de l'utilisateur connecté, ou null.
create or replace function public.my_family_id() returns uuid
language sql stable security definer set search_path = '' as $$
  select m.household_id from public.household_members m
   where m.user_id = (select auth.uid()) and m.kind = 'FAMILY' and m.deleted_at is null
   limit 1
$$;

-- Vrai si l'utilisateur connecté est membre actif de [p_household].
create or replace function public.is_household_member(p_household uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.household_members m
                  where m.household_id = p_household and m.user_id = (select auth.uid())
                    and m.deleted_at is null)
$$;

-- Liste à moi, ou liste de ma famille.
create or replace function public.can_access_list(p_list uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.shopping_lists l
                  where l.id = p_list
                    and (l.owner_id = (select auth.uid())
                         or (l.household_id is not null and l.household_id = public.my_family_id())))
$$;

-- Compte connecté (ni anonyme, ni absent), sinon exception.
create or replace function public.require_account() returns uuid
language plpgsql stable set search_path = '' as $$
declare v_uid uuid := auth.uid();
begin
  if v_uid is null then
    raise exception 'not_authenticated' using errcode = 'P0001';
  end if;
  if public.is_guest() then
    raise exception 'account_required' using errcode = 'P0001';
  end if;
  return v_uid;
end $$;

-- Code d'invitation : 8 caractères sans 0/O/1/I/L.
create or replace function public.household_new_code() returns text
language plpgsql volatile set search_path = '' as $$
declare
  v_alphabet constant text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  v_bytes bytea := extensions.gen_random_bytes(8);
  v_code text := '';
begin
  for i in 0..7 loop
    v_code := v_code || substr(v_alphabet, 1 + (get_byte(v_bytes, i) % length(v_alphabet)), 1);
  end loop;
  return v_code;
end $$;

-- Code saisi (tirets, espaces, minuscules, lien complet) → forme canonique.
create or replace function public.household_code_hash(p_code text) returns text
language sql immutable set search_path = '' as $$
  select encode(extensions.digest(
    upper(regexp_replace(regexp_replace(coalesce(p_code, ''), '^.*/', ''), '[^A-Za-z0-9]', '', 'g')),
    'sha256'), 'hex')
$$;

-- ---------------------------------------------------------------------------------------------
-- Colonnes protégées : seules les fonctions ci-dessous changent l'auteur ou le rattachement.
-- ---------------------------------------------------------------------------------------------

create or replace function public.tg_household_columns_protect() returns trigger
language plpgsql set search_path = '' as $$
begin
  if coalesce(current_setting('smartrecipes.household_write', true), '') = 'on'
     or coalesce(current_setting('smartrecipes.server_write', true), '') = 'on' then  -- merge_guest
    return new;
  end if;
  new.owner_id := old.owner_id;
  new.household_id := old.household_id;
  return new;
end $$;
create trigger shopping_lists_household_protect before update on public.shopping_lists
  for each row execute function public.tg_household_columns_protect();
create trigger meal_plan_entries_household_protect before update on public.meal_plan_entries
  for each row execute function public.tg_household_columns_protect();
create trigger meal_plan_weeks_household_protect before update on public.meal_plan_weeks
  for each row execute function public.tg_household_columns_protect();

-- Création : rattachée à ma famille ou à personne. Une écriture en attente d'avant un départ
-- (famille quittée) devient personnelle au lieu de bloquer la file de synchronisation.
create or replace function public.tg_household_insert_check() returns trigger
language plpgsql set search_path = '' as $$
begin
  if new.household_id is not null
     and coalesce(current_setting('smartrecipes.household_write', true), '') <> 'on'
     and new.household_id is distinct from public.my_family_id() then
    new.household_id := null;
  end if;
  return new;
end $$;
create trigger shopping_lists_household_insert before insert on public.shopping_lists
  for each row execute function public.tg_household_insert_check();
create trigger meal_plan_entries_household_insert before insert on public.meal_plan_entries
  for each row execute function public.tg_household_insert_check();
create trigger meal_plan_weeks_household_insert before insert on public.meal_plan_weeks
  for each row execute function public.tg_household_insert_check();

-- Un article ne change ni d'auteur ni de liste.
create or replace function public.tg_shopping_items_protect() returns trigger
language plpgsql set search_path = '' as $$
begin
  if coalesce(current_setting('smartrecipes.household_write', true), '') = 'on'
     or coalesce(current_setting('smartrecipes.server_write', true), '') = 'on' then  -- merge_guest
    return new;
  end if;
  new.owner_id := old.owner_id;
  new.list_id := old.list_id;
  return new;
end $$;
create trigger shopping_items_protect before update on public.shopping_items
  for each row execute function public.tg_shopping_items_protect();

-- Limite de membres (6 par famille, 20 par groupe), sous verrou du cercle.
create or replace function public.tg_household_members_limit() returns trigger
language plpgsql set search_path = '' as $$
declare v_count int; v_max int;
begin
  perform 1 from public.households where id = new.household_id for update;
  select count(*) into v_count from public.household_members
   where household_id = new.household_id and deleted_at is null;
  v_max := case new.kind when 'FAMILY' then 6 else 20 end;
  if v_count >= v_max then
    raise exception 'household_full' using errcode = 'P0001';
  end if;
  return new;
end $$;
create trigger household_members_limit before insert on public.household_members
  for each row execute function public.tg_household_members_limit();

-- ---------------------------------------------------------------------------------------------
-- Règles d'accès
-- ---------------------------------------------------------------------------------------------

alter table public.households enable row level security;
alter table public.household_members enable row level security;
alter table public.household_invitations enable row level security;
alter table public.household_join_attempts enable row level security;
alter table public.meal_plan_entries enable row level security;
alter table public.meal_plan_weeks enable row level security;
alter table public.group_recipes enable row level security;

-- Cercles : ceux dont je suis ou ai été membre (un départ doit être reçu).
create policy households_select_member on public.households for select to authenticated
  using (exists (select 1 from public.household_members m
                  where m.household_id = households.id and m.user_id = (select auth.uid())));

-- Membres : ma propre ligne (même partie) et les membres des cercles dont je suis membre actif.
create policy household_members_select on public.household_members for select to authenticated
  using (user_id = (select auth.uid()) or public.is_household_member(household_id));

-- Invitations, essais, recettes de groupe : aucune lecture ni écriture directe (fonctions).

-- Listes de courses : en plus des règles « _own », celles de ma famille.
create policy shopping_lists_select_family on public.shopping_lists for select to authenticated
  using (household_id is not null and household_id = public.my_family_id());
create policy shopping_lists_update_family on public.shopping_lists for update to authenticated
  using (household_id is not null and household_id = public.my_family_id())
  with check (household_id is not null and household_id = public.my_family_id());

-- Articles : ceux des listes de ma famille (l'auteur reste celui qui les a ajoutés).
create policy shopping_items_select_family on public.shopping_items for select to authenticated
  using (public.can_access_list(list_id));
create policy shopping_items_insert_family on public.shopping_items for insert to authenticated
  with check (owner_id = (select auth.uid()) and public.can_access_list(list_id));
create policy shopping_items_update_family on public.shopping_items for update to authenticated
  using (public.can_access_list(list_id))
  with check (public.can_access_list(list_id));

-- Planning : le mien (hors famille) et celui de ma famille.
create policy meal_plan_entries_select on public.meal_plan_entries for select to authenticated
  using ((owner_id = (select auth.uid()) and household_id is null)
         or (household_id is not null and household_id = public.my_family_id()));
create policy meal_plan_entries_insert on public.meal_plan_entries for insert to authenticated
  with check (owner_id = (select auth.uid())
              and (household_id is null or household_id = public.my_family_id()));
create policy meal_plan_entries_update on public.meal_plan_entries for update to authenticated
  using ((owner_id = (select auth.uid()) and household_id is null)
         or (household_id is not null and household_id = public.my_family_id()))
  with check ((owner_id = (select auth.uid()) and household_id is null)
              or (household_id is not null and household_id = public.my_family_id()));

create policy meal_plan_weeks_select on public.meal_plan_weeks for select to authenticated
  using ((owner_id = (select auth.uid()) and household_id is null)
         or (household_id is not null and household_id = public.my_family_id()));
create policy meal_plan_weeks_insert on public.meal_plan_weeks for insert to authenticated
  with check (owner_id = (select auth.uid())
              and (household_id is null or household_id = public.my_family_id()));
create policy meal_plan_weeks_update on public.meal_plan_weeks for update to authenticated
  using ((owner_id = (select auth.uid()) and household_id is null)
         or (household_id is not null and household_id = public.my_family_id()))
  with check ((owner_id = (select auth.uid()) and household_id is null)
              or (household_id is not null and household_id = public.my_family_id()));

-- Pseudos des membres de mes cercles (affichés « Partagée avec Marie et Paul »).
create policy profiles_select_household on public.profiles for select to authenticated
  using (exists (
    select 1 from public.household_members other
     where other.user_id = profiles.id and other.deleted_at is null
       and public.is_household_member(other.household_id)));

grant select on public.households, public.household_members to authenticated;
grant select, insert, update on public.meal_plan_entries, public.meal_plan_weeks to authenticated;

-- ---------------------------------------------------------------------------------------------
-- Fonctions appelées par l'application
-- ---------------------------------------------------------------------------------------------

/*
 * Crée une famille ou un groupe dont l'appelant est responsable. Famille : refusée s'il en a déjà
 * une ; sa liste de courses la plus récente et son planning à venir deviennent ceux de la famille.
 */
create or replace function public.create_household(p_kind text, p_name text)
returns uuid language plpgsql security definer set search_path = '' as $$
declare
  v_uid uuid := public.require_account();
  v_id uuid;
  v_name text := btrim(coalesce(p_name, ''));
begin
  if p_kind not in ('FAMILY', 'GROUP') then
    raise exception 'invalid_kind' using errcode = 'P0001';
  end if;
  if v_name = '' then
    v_name := case p_kind when 'FAMILY' then 'Ma famille' else 'Mon groupe' end;
  end if;
  if p_kind = 'FAMILY' and public.my_family_id() is not null then
    raise exception 'already_in_family' using errcode = 'P0001';
  end if;
  insert into public.households (kind, name, created_by) values (p_kind, left(v_name, 40), v_uid)
    returning id into v_id;
  insert into public.household_members (household_id, user_id, kind, role)
    values (v_id, v_uid, p_kind, 'OWNER');
  if p_kind = 'FAMILY' then
    perform set_config('smartrecipes.household_write', 'on', true);
    update public.shopping_lists set household_id = v_id, updated_at = clock_timestamp()
     where id = (select id from public.shopping_lists
                  where owner_id = v_uid and deleted_at is null
                  order by updated_at desc limit 1);
    update public.meal_plan_entries set household_id = v_id, updated_at = clock_timestamp()
     where owner_id = v_uid and household_id is null and deleted_at is null and day >= current_date - 7;
    update public.meal_plan_weeks set household_id = v_id, updated_at = clock_timestamp()
     where owner_id = v_uid and household_id is null and deleted_at is null and monday >= current_date - 14;
    perform set_config('smartrecipes.household_write', 'off', true);
  end if;
  return v_id;
end $$;

-- Nouveau code d'invitation (membre actif ; 10 invitations valides au plus par cercle).
create or replace function public.create_household_invitation(p_household uuid)
returns text language plpgsql security definer set search_path = '' as $$
declare
  v_uid uuid := public.require_account();
  v_code text;
begin
  if not public.is_household_member(p_household) then
    raise exception 'not_member' using errcode = 'P0001';
  end if;
  if (select count(*) from public.household_invitations
       where household_id = p_household and used_at is null and expires_at > now()) >= 10 then
    raise exception 'too_many_invitations' using errcode = 'P0001';
  end if;
  loop
    v_code := public.household_new_code();
    begin
      insert into public.household_invitations (household_id, code_hash, created_by)
        values (p_household, public.household_code_hash(v_code), v_uid);
      exit;
    exception when unique_violation then
      -- code déjà tiré : on en tire un autre
    end;
  end loop;
  return v_code;
end $$;

/*
 * Rejoint le cercle d'un code (ou d'un lien qui le contient). Ne lève pas d'exception pour un code
 * refusé (l'essai raté doit être compté) : renvoie {"status": …} avec OK, INVALID, EXPIRED, USED,
 * FULL, ALREADY_MEMBER, ALREADY_IN_FAMILY ou TOO_MANY_ATTEMPTS, et household_id / kind si OK.
 */
create or replace function public.accept_household_invitation(p_code text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  v_uid uuid := public.require_account();
  v_inv public.household_invitations;
  v_kind text;
begin
  if (select count(*) from public.household_join_attempts
       where user_id = v_uid and at > now() - interval '1 hour') >= 5 then
    return jsonb_build_object('status', 'TOO_MANY_ATTEMPTS');
  end if;
  select * into v_inv from public.household_invitations
   where code_hash = public.household_code_hash(p_code) for update;
  if v_inv.id is null then
    insert into public.household_join_attempts (user_id) values (v_uid);
    return jsonb_build_object('status', 'INVALID');
  end if;
  select kind into v_kind from public.households where id = v_inv.household_id and deleted_at is null;
  if v_kind is null then
    return jsonb_build_object('status', 'INVALID');
  end if;
  if public.is_household_member(v_inv.household_id) then
    return jsonb_build_object('status', 'ALREADY_MEMBER', 'household_id', v_inv.household_id, 'kind', v_kind);
  end if;
  if v_inv.used_at is not null then
    return jsonb_build_object('status', 'USED');
  end if;
  if v_inv.expires_at <= now() then
    return jsonb_build_object('status', 'EXPIRED');
  end if;
  if v_kind = 'FAMILY' and public.my_family_id() is not null then
    return jsonb_build_object('status', 'ALREADY_IN_FAMILY');
  end if;
  begin
    insert into public.household_members (household_id, user_id, kind, role)
      values (v_inv.household_id, v_uid, v_kind, 'MEMBER');
  exception when others then
    if sqlerrm = 'household_full' then
      return jsonb_build_object('status', 'FULL');
    end if;
    raise;
  end;
  update public.household_invitations set used_by = v_uid, used_at = now() where id = v_inv.id;
  return jsonb_build_object('status', 'OK', 'household_id', v_inv.household_id, 'kind', v_kind);
end $$;

/*
 * Départ de [p_user] du cercle [p_household] (lui-même, ou retiré par le responsable). Famille, avec
 * [p_keep] : la personne garde une copie de la liste (articles à acheter) et du planning à venir ;
 * sans : elle repart à vide. Dernier membre : le cercle est fermé et ce qu'il partageait lui revient
 * (ou est effacé sans [p_keep]). Sinon la responsabilité et la liste passent au membre le plus ancien.
 */
create or replace function public.household_remove(p_household uuid, p_user uuid, p_keep boolean)
returns void language plpgsql security definer set search_path = '' as $$
declare
  v_member public.household_members;
  v_kind text;
  v_next uuid;
  v_list uuid;
  v_copy uuid;
  v_now timestamptz := clock_timestamp();
begin
  select * into v_member from public.household_members
   where household_id = p_household and user_id = p_user and deleted_at is null for update;
  if v_member.id is null then
    raise exception 'not_member' using errcode = 'P0001';
  end if;
  v_kind := v_member.kind;
  update public.household_members set deleted_at = v_now, updated_at = v_now where id = v_member.id;

  select user_id into v_next from public.household_members
   where household_id = p_household and deleted_at is null
   order by (role = 'OWNER') desc, joined_at, id limit 1;

  perform set_config('smartrecipes.household_write', 'on', true);
  if v_kind = 'GROUP' then
    if v_next is null then
      update public.households set deleted_at = v_now, updated_at = v_now where id = p_household;
    else
      -- Ses recettes restent dans le groupe tant qu'il y est : il part, elles partent.
      delete from public.group_recipes where group_id = p_household and shared_by = p_user;
      if v_member.role = 'OWNER' then
        update public.household_members set role = 'OWNER', updated_at = v_now
         where household_id = p_household and user_id = v_next and deleted_at is null;
      end if;
    end if;
    perform set_config('smartrecipes.household_write', 'off', true);
    return;
  end if;

  select id into v_list from public.shopping_lists
   where household_id = p_household and deleted_at is null order by updated_at desc limit 1;

  if v_next is null then
    -- Dernier membre : la famille est fermée, sa liste et son planning lui reviennent.
    update public.households set deleted_at = v_now, updated_at = v_now where id = p_household;
    update public.shopping_lists set household_id = null, owner_id = p_user, updated_at = v_now
     where household_id = p_household;
    update public.meal_plan_entries set household_id = null, owner_id = p_user, updated_at = v_now
     where household_id = p_household;
    update public.meal_plan_weeks set household_id = null, owner_id = p_user, updated_at = v_now
     where household_id = p_household;
    -- clock_timestamp() : ces lignes viennent d'être écrites avec v_now (même updated_at = ignoré).
    if not coalesce(p_keep, true) then
      update public.shopping_lists set deleted_at = v_now, updated_at = clock_timestamp()
       where owner_id = p_user and deleted_at is null and id = v_list;
      update public.meal_plan_entries set deleted_at = v_now, updated_at = clock_timestamp()
       where owner_id = p_user and household_id is null and deleted_at is null and day >= current_date;
    end if;
  else
    if v_member.role = 'OWNER' then
      update public.household_members set role = 'OWNER', updated_at = v_now
       where household_id = p_household and user_id = v_next and deleted_at is null;
    end if;
    -- La liste et le planning de la famille ne doivent pas disparaître avec son compte.
    update public.shopping_lists set owner_id = v_next, updated_at = v_now
     where household_id = p_household and owner_id = p_user;
    update public.meal_plan_entries set owner_id = v_next, updated_at = v_now
     where household_id = p_household and owner_id = p_user;
    update public.meal_plan_weeks set owner_id = v_next, updated_at = v_now
     where household_id = p_household and owner_id = p_user;
    update public.shopping_items i set owner_id = v_next, updated_at = v_now
      from public.shopping_lists l
     where l.id = i.list_id and l.household_id = p_household and i.owner_id = p_user;
    if coalesce(p_keep, true) then
      -- Copie pour la personne qui part : articles à acheter, repas à venir.
      if v_list is not null then
        v_copy := gen_random_uuid();
        insert into public.shopping_lists (id, owner_id, name, position, recipe_selection, created_at, updated_at)
          select v_copy, p_user, name, position, recipe_selection, v_now, v_now
            from public.shopping_lists where id = v_list;
        insert into public.shopping_items (id, list_id, owner_id, name, normalized_key, quantity, unit, aisle,
                                           is_checked, in_pantry, is_manual, source_recipe_ids, note, position,
                                           created_at, updated_at)
          select gen_random_uuid(), v_copy, p_user, name, normalized_key, quantity, unit, aisle,
                 false, in_pantry, is_manual, source_recipe_ids, note, position, v_now, v_now
            from public.shopping_items
           where list_id = v_list and deleted_at is null and not is_checked;
      end if;
      insert into public.meal_plan_entries (id, owner_id, household_id, day, recipe_id, recipe_title, servings,
                                            position, created_at, updated_at)
        select gen_random_uuid(), p_user, null, day, recipe_id, recipe_title, servings, position, v_now, v_now
          from public.meal_plan_entries
         where household_id = p_household and deleted_at is null and day >= current_date;
    end if;
  end if;
  perform set_config('smartrecipes.household_write', 'off', true);
end $$;
revoke execute on function public.household_remove(uuid, uuid, boolean) from public, anon, authenticated;

-- Quitter un cercle.
create or replace function public.leave_household(p_household uuid, p_keep boolean default true)
returns void language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.require_account();
begin
  perform public.household_remove(p_household, v_uid, p_keep);
end $$;

-- Retirer un membre (responsable seulement). La personne retirée garde une copie.
create or replace function public.remove_household_member(p_household uuid, p_user uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.require_account();
begin
  if not exists (select 1 from public.household_members
                  where household_id = p_household and user_id = v_uid and role = 'OWNER'
                    and deleted_at is null) then
    raise exception 'not_owner' using errcode = 'P0001';
  end if;
  if p_user = v_uid then
    raise exception 'use_leave' using errcode = 'P0001';
  end if;
  perform public.household_remove(p_household, p_user, true);
end $$;

-- Renommer un cercle (responsable).
create or replace function public.rename_household(p_household uuid, p_name text)
returns void language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.require_account();
begin
  if not exists (select 1 from public.household_members
                  where household_id = p_household and user_id = v_uid and role = 'OWNER'
                    and deleted_at is null) then
    raise exception 'not_owner' using errcode = 'P0001';
  end if;
  if char_length(btrim(coalesce(p_name, ''))) not between 1 and 40 then
    raise exception 'invalid_name' using errcode = 'P0001';
  end if;
  update public.households set name = btrim(p_name), updated_at = clock_timestamp() where id = p_household;
end $$;

-- Suppression d'un compte (fonction delete-account ou tableau de bord) : il quitte d'abord ses
-- cercles, sinon la cascade sur owner_id effacerait la liste et le planning de sa famille.
create or replace function public.tg_household_leave_all() returns trigger
language plpgsql security definer set search_path = '' as $$
declare v_household uuid;
begin
  for v_household in select household_id from public.household_members
                      where user_id = old.id and deleted_at is null loop
    perform public.household_remove(v_household, old.id, false);
  end loop;
  return old;
end $$;
revoke execute on function public.tg_household_leave_all() from public, anon, authenticated;
create trigger on_auth_user_deleted_leave_households before delete on auth.users
  for each row execute function public.tg_household_leave_all();

-- Recette complète (recette, ingrédients, étapes) en JSON.
create or replace function public.household_recipe_json(p_recipe uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
  select jsonb_build_object(
    'recipe', to_jsonb(r) - 'search_document',
    'ingredients', coalesce((select jsonb_agg(to_jsonb(i) order by i.position)
                               from public.ingredients i where i.recipe_id = r.id and i.deleted_at is null), '[]'),
    'steps', coalesce((select jsonb_agg(to_jsonb(s) order by s.position)
                         from public.steps s where s.recipe_id = r.id and s.deleted_at is null), '[]'),
    'author', (select p.pseudo from public.profiles p where p.id = r.owner_id))
  from public.recipes r where r.id = p_recipe and r.deleted_at is null
$$;
revoke execute on function public.household_recipe_json(uuid) from public, anon, authenticated;

/*
 * Recette d'un autre membre, lisible si elle est prévue au planning de ma famille ou partagée dans un
 * de mes groupes ; null sinon.
 */
create or replace function public.household_recipe(p_recipe uuid)
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare v_uid uuid := public.require_account();
begin
  if exists (select 1 from public.meal_plan_entries e
              where e.recipe_id = p_recipe and e.deleted_at is null
                and e.household_id is not null and e.household_id = public.my_family_id())
     or exists (select 1 from public.group_recipes g
                 where g.recipe_id = p_recipe and public.is_household_member(g.group_id)) then
    return public.household_recipe_json(p_recipe);
  end if;
  return null;
end $$;

-- Partager une de mes recettes dans un de mes groupes (idempotent).
create or replace function public.share_recipe_to_group(p_group uuid, p_recipe uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.require_account();
begin
  if not exists (select 1 from public.households h
                  where h.id = p_group and h.kind = 'GROUP' and h.deleted_at is null)
     or not public.is_household_member(p_group) then
    raise exception 'not_member' using errcode = 'P0001';
  end if;
  if not exists (select 1 from public.recipes
                  where id = p_recipe and owner_id = v_uid and deleted_at is null) then
    raise exception 'not_owner' using errcode = 'P0001';
  end if;
  insert into public.group_recipes (group_id, recipe_id, shared_by) values (p_group, p_recipe, v_uid)
    on conflict (group_id, recipe_id) do nothing;
end $$;

-- Retirer une recette d'un groupe (la personne qui l'a partagée, ou le responsable).
create or replace function public.unshare_recipe_from_group(p_group uuid, p_recipe uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.require_account();
begin
  delete from public.group_recipes g
   where g.group_id = p_group and g.recipe_id = p_recipe
     and (g.shared_by = v_uid
          or exists (select 1 from public.household_members m
                      where m.household_id = p_group and m.user_id = v_uid and m.role = 'OWNER'
                        and m.deleted_at is null));
end $$;

-- Recettes d'un groupe (titre, photo, temps, auteur), les plus récentes d'abord.
create or replace function public.group_recipes_list(p_group uuid)
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare v_uid uuid := public.require_account();
begin
  if not public.is_household_member(p_group) then
    raise exception 'not_member' using errcode = 'P0001';
  end if;
  return coalesce((
    select jsonb_agg(jsonb_build_object(
             'recipe_id', r.id, 'title', r.title, 'image_path', r.image_path,
             'total_time', r.total_time, 'servings', r.servings,
             'shared_by', g.shared_by, 'author', p.pseudo, 'shared_at', g.created_at,
             'mine', g.shared_by = v_uid)
           order by g.created_at desc)
      from public.group_recipes g
      join public.recipes r on r.id = g.recipe_id and r.deleted_at is null
      left join public.profiles p on p.id = g.shared_by
     where g.group_id = p_group), '[]'::jsonb);
end $$;

revoke execute on function public.create_household(text, text), public.create_household_invitation(uuid),
  public.accept_household_invitation(text), public.leave_household(uuid, boolean),
  public.remove_household_member(uuid, uuid), public.rename_household(uuid, text),
  public.household_recipe(uuid), public.share_recipe_to_group(uuid, uuid),
  public.unshare_recipe_from_group(uuid, uuid), public.group_recipes_list(uuid) from public, anon;
grant execute on function public.create_household(text, text), public.create_household_invitation(uuid),
  public.accept_household_invitation(text), public.leave_household(uuid, boolean),
  public.remove_household_member(uuid, uuid), public.rename_household(uuid, text),
  public.household_recipe(uuid), public.share_recipe_to_group(uuid, uuid),
  public.unshare_recipe_from_group(uuid, uuid), public.group_recipes_list(uuid) to authenticated;

-- Fusion invité → compte (20261107000002) : le planning de l'invité suit aussi. Seul ajout : meal_plan_entries
-- (meal_plan_weeks, simple mémoire de ce que le planning a mis dans la liste, part avec l'invité).
create or replace function public.merge_guest(p_guest uuid, p_user uuid)
returns int language plpgsql security definer set search_path = '' as $$
declare v_recipes int;
begin
  if p_guest = p_user then raise exception 'same_user' using errcode = 'P0001'; end if;
  if not exists (select 1 from auth.users where id = p_guest and is_anonymous) then
    raise exception 'not_a_guest' using errcode = 'P0001';
  end if;
  if exists (select 1 from auth.users where id = p_user and is_anonymous) then
    raise exception 'target_is_guest' using errcode = 'P0001';
  end if;
  perform set_config('smartrecipes.server_write', 'on', true);

  update public.recipes set owner_id = p_user,
         image_path = case when image_path like p_guest::text || '/%'
                           then p_user::text || substr(image_path, length(p_guest::text) + 1) else image_path end,
         thumb_path = case when thumb_path like p_guest::text || '/%'
                           then p_user::text || substr(thumb_path, length(p_guest::text) + 1) else thumb_path end
   where owner_id = p_guest;
  get diagnostics v_recipes = row_count;
  update public.ingredients        set owner_id = p_user where owner_id = p_guest;
  update public.steps              set owner_id = p_user where owner_id = p_guest;
  update public.collections        set owner_id = p_user where owner_id = p_guest;
  update public.collection_recipes set owner_id = p_user where owner_id = p_guest;
  update public.shopping_lists     set owner_id = p_user where owner_id = p_guest;
  update public.shopping_items     set owner_id = p_user where owner_id = p_guest;
  update public.cook_events        set owner_id = p_user where owner_id = p_guest;
  update public.meal_plan_entries  set owner_id = p_user where owner_id = p_guest;
  update public.user_recipe_state
     set owner_id = p_user,
         id = extensions.uuid_generate_v5(
           '3f6c2a1e-8b4d-4c7a-9e21-5d0b7f9a6c13'::uuid, p_user::text || ':' || recipe_id::text)
   where owner_id = p_guest;

  -- Frigo de l'invité ajouté à celui du compte (200 aliments au plus, sans doublon).
  update public.user_preferences u
     set fridge_items = (
           select coalesce(array_agg(item order by first_seen), '{}')
             from (select item, min(pos) as first_seen
                     from unnest(u.fridge_items || g.fridge_items) with ordinality as t(item, pos)
                    group by item
                    order by min(pos)
                    limit 200) merged
         ),
         updated_at = greatest(now(), u.updated_at + interval '1 millisecond')
    from public.user_preferences g
   where u.owner_id = p_user and g.owner_id = p_guest and cardinality(g.fridge_items) > 0;

  perform set_config('smartrecipes.server_write', 'off', true);
  return v_recipes;
end $$;
revoke execute on function public.merge_guest(uuid, uuid) from public, anon, authenticated;
