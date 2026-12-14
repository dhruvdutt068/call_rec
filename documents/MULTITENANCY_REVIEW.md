# AllSet Android multitenancy review

Collected from the [previous conversation](codex://threads/01a26523-c294-7781-950b-c1809e3474f7). Findings reflect the export reviewed at that time.

## Schema review

The export confirms **organization-based multitenancy for CRM**, but the Android contact and call sync paths still need backend work before tenant switching can safely go live.

| Area | What the export confirms |
|---|---|
| Tenant | `public.organizations` uses `id` (UUID), `name`, `slug`, and `status`. |
| Membership | `public.organization_members` uses `(tenant_id, user_id)` and a text `status`. |
| Per-tenant roles | `identity_user_roles` links memberships to `identity_roles`, which provides role `key` and `label`. |
| CRM | `leads_master`, notes, tasks, consultations, requirements, and the listed CRM lookups have a required `tenant_id`. Their policies use `app_tenant_id()`. |
| Contacts and devices | `people`, `phone_numbers`, `contact_aliases`, and `devices` have no `tenant_id`. All three contact RPCs still use their original signatures and have no tenant membership checks in the supplied definitions. |
| Sales calls | `sales_calls` has a required `tenant_id`, but its unique key is still `(salesperson_phone, call_id)` and its policies include unconditional access for `anon` and `authenticated`. |

**Two backend questions determine the Android implementation.**

1. **How does a signed-in Android user list their companies and set the active tenant?** The shown membership and role policies apply to `tenant_app` and are scoped to one tenant. The export doesn’t show how a standard Supabase Auth session discovers all memberships before selection, or how it switches the context used by `app_tenant_id()`. Please share the existing membership-list and tenant-switch endpoint or RPC, if there is one. You can also get the helper definitions from SQL Editor:

   ```sql
   select n.nspname as schema_name,
          p.proname as function_name,
          pg_get_functiondef(p.oid) as definition
   from pg_proc p
   join pg_namespace n on n.oid = p.pronamespace
   where p.prokind = 'f'
     and p.proname in ('app_tenant_id', 'is_active_crm_user');
   ```

2. **What is the tenant-safe path for Android contacts and calls?** If the app will keep using these tables and RPCs directly, the backend needs tenant-aware contact operations, a tenant-safe call upsert key, and removal of the unconditional client policies. Confirm the table grants and RPC execute grants as well. The policies alone don’t establish effective exposure, and Android-side filters cannot enforce server-side isolation. [Supabase RLS documentation](https://supabase.com/docs/guides/database/postgres/row-level-security), [Supabase database function permissions](https://supabase.com/docs/guides/database/functions)

The Firebase contract is still separate. The deployed Firestore and Storage rules should establish which tenant paths Android can use and how Firebase verifies membership. No Android changes were made.

## Dashboard queries

Yes. You can get the **deployed Supabase contract** from **Supabase Dashboard → SQL Editor → New query**. Run these read-only queries and share the results. They return schema metadata, with no customer rows.

**1. Find the tenant and membership tables, their columns, and any foreign keys or unique indexes.** This assumes the app uses the `public` schema. Replace `public` if it uses a custom schema.

```sql
select table_name, column_name, udt_name, is_nullable
from information_schema.columns
where table_schema = 'public'
order by table_name, ordinal_position;

select c.relname as table_name, pg_get_constraintdef(k.oid) as definition
from pg_constraint k
join pg_class c on c.oid = k.conrelid
join pg_namespace n on n.oid = c.relnamespace
where n.nspname = 'public' and k.contype = 'f'
order by c.relname, k.conname;

select tablename, indexname, indexdef
from pg_indexes
where schemaname = 'public' and indexdef like 'CREATE UNIQUE INDEX%'
order by tablename, indexname;
```

**2. Get the actual RPC signatures and definitions.** This includes any overloads, so we can see which version takes a tenant argument.

```sql
select n.nspname as schema_name,
       p.proname as rpc_name,
       pg_get_function_arguments(p.oid) as arguments,
       pg_get_functiondef(p.oid) as definition
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where p.prokind = 'f'
  and p.proname in (
    'resolve_and_attach_contact',
    'get_contacts_delta',
    'soft_delete_person'
  )
order by schema_name, rpc_name, arguments;
```

**3. Check whether RLS is enabled and what the policies enforce.**

```sql
select tablename, rowsecurity
from pg_tables
where schemaname = 'public'
order by tablename;

select tablename, policyname, permissive, roles, cmd, qual, with_check
from pg_policies
where schemaname = 'public'
order by tablename, policyname;
```

Run each `SELECT` separately if you prefer to copy one result at a time. These results show the current deployed state. If you need the **original changes**, get the migration SQL from the backend repo or the person who applied it. [Supabase SQL Editor documentation](https://supabase.com/docs/guides/database/overview), [Supabase migration guide](https://supabase.com/docs/guides/deployment/database-migrations)

For the Android plan, also share the **Firestore and Storage rules** and how Firebase Auth validates tenant membership. Those come from Firebase separately.

## CLI export

Export the **deployed Supabase schema** and share the SQL file. That gives us the exact table and column names, RPC signatures, unique constraints, and row-level security policies the Android app needs.

From a backend checkout or a scratch directory with the Supabase CLI and Docker running:

```bash
supabase login
supabase init  # Skip if supabase/config.toml already exists
supabase link --project-ref YOUR_PROJECT_REF
supabase db dump --remote --schema public --file supabase-schema.sql
```

Use the project ref from `https://<project-ref>.supabase.co`. If your CLI version doesn’t recognize `--remote`, check `supabase db dump --help` for `--linked`. The default dump is schema-only and leaves remote migration history untouched. If the app uses a custom schema, include it in `--schema`. [Supabase CLI reference](https://supabase.com/docs/reference/cli/supabase-db-dump)

If the backend team already has the **multitenancy migration files**, sharing those alongside the dump gives us both the original changes and the currently deployed definitions. If the changes were made through the Supabase Dashboard and you want to capture them as a migration in the backend repo, use `supabase db pull --remote` there. That workflow can also update remote migration history. [Supabase migration guide](https://supabase.com/docs/guides/deployment/database-migrations)

`supabase-schema.sql` is enough to start reviewing the **Supabase** contract. For the **Firebase** contract, share the deployed Firestore and Cloud Storage rules and how Firebase Auth establishes tenant membership. Share the SQL and rules files without credentials or database row exports.
