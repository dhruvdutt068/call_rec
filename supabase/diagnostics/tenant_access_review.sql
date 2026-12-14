-- Run in the target Supabase project's SQL Editor. This reads metadata only.
-- Review function bodies for embedded secrets before sharing the result.
-- Privileges describe object access. They do not evaluate row policies.
WITH client_roles AS (
  SELECT oid, rolname FROM pg_roles
  WHERE rolname IN ('anon', 'authenticated', 'tenant_app')
), target_tables AS (
  SELECT c.oid, c.relname, c.relrowsecurity, c.relforcerowsecurity
  FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
  WHERE n.nspname = 'public' AND c.relkind IN ('r','p')
    AND c.relname IN ('organizations','organization_members','identity_user_roles',
      'identity_roles','people','phone_numbers','contact_aliases','devices',
      'sales_calls','leads_master')
), report AS (
  SELECT 'function' AS section, p.oid::regprocedure::text AS object_name,
    jsonb_build_object(
      'schema', n.nspname, 'definition', pg_get_functiondef(p.oid),
      'execute', (SELECT jsonb_object_agg(r.rolname, has_function_privilege(r.oid,p.oid,'EXECUTE'))
                  FROM client_roles r)
    ) AS details
  FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
  WHERE p.prokind = 'f' AND (
    p.proname IN ('app_tenant_id','is_active_crm_user','resolve_and_attach_contact',
                  'get_contacts_delta','soft_delete_person')
    OR (n.nspname = 'public' AND p.proname ~* '(tenant|organization|membership)')
  )
  UNION ALL
  SELECT 'table', t.relname::text, jsonb_build_object(
    'rls', t.relrowsecurity, 'forced', t.relforcerowsecurity,
    'tenant_column', (SELECT a.attnotnull FROM pg_attribute a
                      WHERE a.attrelid = t.oid AND a.attname = 'tenant_id' AND NOT a.attisdropped),
    'unique_indexes', (SELECT jsonb_agg(pg_get_indexdef(i.indexrelid))
                       FROM pg_index i WHERE i.indrelid = t.oid AND i.indisunique),
    'policies', (SELECT jsonb_agg(to_jsonb(pol)) FROM pg_policies pol
                 WHERE pol.schemaname = 'public' AND pol.tablename = t.relname),
    'privileges', (SELECT jsonb_object_agg(r.rolname, jsonb_build_object(
      'select', has_table_privilege(r.oid,t.oid,'SELECT'),
      'insert', has_table_privilege(r.oid,t.oid,'INSERT'),
      'update', has_table_privilege(r.oid,t.oid,'UPDATE'),
      'delete', has_table_privilege(r.oid,t.oid,'DELETE')
    )) FROM client_roles r)
  ) FROM target_tables t
)
-- tenant_column is null if absent, false if nullable, true if required.
SELECT section, object_name, details FROM report ORDER BY section, object_name;
