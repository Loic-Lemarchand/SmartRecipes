-- lww_trigger.test.sql — last-write-wins du trigger tg_sync_columns (design §4.2).
-- Ids de test au préfixe …9 : seed.sql (appliqué par supabase start / db reset) utilise …1.
begin;
select plan(5);

insert into auth.users (id, aud, role, email)
values ('11111111-1111-4111-8111-111111111111', 'authenticated', 'authenticated', 'a@t.dev')
on conflict (id) do nothing;

-- Recette avec updated_at connu (en tant que postgres, RLS contournée).
insert into public.recipes (id, owner_id, origin, title, updated_at)
values ('aaaaaaa9-0000-4000-8000-000000000001',
        '11111111-1111-4111-8111-111111111111', 'CREATED', 'V1',
        '2026-03-01T10:00:00Z');

-- (1) Version plus ancienne ignorée.
update public.recipes set title = 'V0', updated_at = '2026-03-01T09:00:00Z'
 where id = 'aaaaaaa9-0000-4000-8000-000000000001';
select is((select title from public.recipes where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
          'V1', 'updated_at plus ancien : écriture ignorée');

-- (2) Version égale ignorée (la base gagne).
update public.recipes set title = 'V1bis', updated_at = '2026-03-01T10:00:00Z'
 where id = 'aaaaaaa9-0000-4000-8000-000000000001';
select is((select title from public.recipes where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
          'V1', 'updated_at égal : écriture ignorée');

-- (3) Version plus récente appliquée.
update public.recipes set title = 'V2', updated_at = '2026-03-01T11:00:00Z'
 where id = 'aaaaaaa9-0000-4000-8000-000000000001';
select is((select title from public.recipes where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
          'V2', 'updated_at plus récent : écriture appliquée');

-- (4) updated_at borné à now() + 5 min.
update public.recipes set title = 'VFuture', updated_at = now() + interval '1 hour'
 where id = 'aaaaaaa9-0000-4000-8000-000000000001';
select ok(
  (select updated_at from public.recipes where id = 'aaaaaaa9-0000-4000-8000-000000000001')
    <= now() + interval '5 minutes' + interval '1 second',
  'updated_at borné à now() + 5 min');

-- (5) UPDATE sans updated_at (hors server_write) : garde OLD.updated_at => ignoré, ligne inchangée.
update public.recipes set title = 'SansTs'
 where id = 'aaaaaaa9-0000-4000-8000-000000000001';
select is((select title from public.recipes where id = 'aaaaaaa9-0000-4000-8000-000000000001'),
          'VFuture', 'UPDATE sans updated_at : ligne inchangée');

select finish();
rollback;
