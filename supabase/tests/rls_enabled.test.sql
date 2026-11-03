-- rls_enabled.test.sql — toutes les tables de base de public ont la RLS activée (design §5.1).
begin;
select plan(1);

-- Aucune table de base de public ne doit avoir relrowsecurity = false.
select is(
  (select count(*)::int
     from pg_class c join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public' and c.relkind = 'r' and not c.relrowsecurity),
  0,
  'Toutes les tables de base de public ont la RLS activée'
);

select finish();
rollback;
