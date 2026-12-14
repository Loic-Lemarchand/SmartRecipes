-- 20261209120000_sign_in_hint.sql
-- Une adresse = un compte (tasks.md N24, demandé le 2026-12-09) : quand une connexion ou une création
-- de compte par e-mail échoue, l'écran dit clairement si l'adresse appartient à un compte créé avec
-- Google (sans mot de passe). Auth répond « invalid_credentials » dans les deux cas : l'application ne
-- peut pas faire la différence seule.
--
-- Ne renvoie que 'google' (compte Google sans mot de passe) ou null : rien sur les comptes à mot de
-- passe, rien d'autre sur l'utilisateur. Choix du propriétaire : un message clair plutôt que de cacher
-- qu'un compte Google existe pour cette adresse.

create or replace function public.sign_in_hint(p_email text)
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select 'google'
  from auth.users u
  where lower(u.email) = lower(btrim(p_email))
    and coalesce(u.is_anonymous, false) = false
    and u.deleted_at is null
    and coalesce(u.encrypted_password, '') = ''
    and exists (select 1 from auth.identities i where i.user_id = u.id and i.provider = 'google')
  limit 1;
$$;

comment on function public.sign_in_hint(text) is
  'Écran de connexion : ''google'' si l''adresse appartient à un compte créé avec Google sans mot de passe, sinon null.';

revoke all on function public.sign_in_hint(text) from public;
-- L'application ouvre toujours une session (invité anonyme) : rôle authenticated ; anon pour le site.
grant execute on function public.sign_in_hint(text) to anon, authenticated;
