-- 20261214070000_play_billing.sql
-- Offre payante « Mijote Premium » (offre-payante.md, décision du propriétaire du 2026-12-14 :
-- un abonnement Google Play, formules mensuelle et annuelle). Le droit à l'IA avancée vient d'ici.
--
-- Une ligne par achat Google Play (jeton d'achat). Seule l'Edge Function `verify-purchase` écrit,
-- après avoir relu l'achat auprès de l'API Google Play Developer (service_role) : aucun client ne
-- peut se donner un droit. Le client lit son état par `my_premium()`, jamais le jeton.

create table public.play_purchases (
  purchase_token text primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  product_id text not null,
  -- État Google traduit (SubscriptionState) : voir `stateOf` dans verify-purchase/play.ts.
  state text not null check (state in (
    'active', 'grace', 'on_hold', 'paused', 'canceled', 'expired', 'pending', 'revoked', 'replaced'
  )),
  expires_at timestamptz,
  auto_renewing boolean not null default false,
  acknowledged boolean not null default false,
  test_purchase boolean not null default false,
  -- Jeton de l'abonnement précédent (réabonnement, changement de formule) : celui-ci est « replaced ».
  linked_purchase_token text,
  verified_at timestamptz not null default now(),
  created_at timestamptz not null default now()
);

create index play_purchases_user_idx on public.play_purchases (user_id);

alter table public.play_purchases enable row level security;
-- Aucune politique : ni lecture ni écriture pour anon et authenticated (service_role seulement).
revoke all on table public.play_purchases from anon, authenticated;

-- Droit en cours : l'accès reste ouvert jusqu'à la fin de la période payée, même résilié
-- (« canceled ») ; période de grâce comprise (paiement en échec, Google réessaie).
create or replace function public.has_premium(p_user uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select public.community_is_admin(p_user) or exists (
    select 1 from public.play_purchases p
     where p.user_id = p_user
       and p.state in ('active', 'grace', 'canceled')
       and p.expires_at > now()
  );
$$;
revoke execute on function public.has_premium(uuid) from public, anon, authenticated;

-- État lu par l'application (écran « Mijote Premium », interrupteur IA avancée).
create or replace function public.my_premium()
returns table (premium boolean, product_id text, state text, expires_at timestamptz, auto_renewing boolean)
language sql stable security definer set search_path = '' as $$
  select public.has_premium(auth.uid()),
         p.product_id, p.state, p.expires_at, p.auto_renewing
    from (select 1) as one
    left join lateral (
      select x.product_id, x.state, x.expires_at, x.auto_renewing
        from public.play_purchases x
       where x.user_id = auth.uid() and x.state <> 'replaced'
       order by x.expires_at desc nulls last
       limit 1
    ) p on true
   where auth.uid() is not null;
$$;
revoke execute on function public.my_premium() from public, anon;
grant execute on function public.my_premium() to authenticated;
