-- ============================================================================
-- Migration: 20261214_sales_calls_multitenancy.sql
-- Purpose:
--   Harden public.sales_calls for organization-based multitenancy:
--     1. Ensure tenant_id is backfilled, NOT NULL, and defaults to app_tenant_id()
--     2. Replace legacy global UNIQUE(salesperson_phone, call_id) with
--        UNIQUE(tenant_id, salesperson_phone, call_id)
--     3. Add tenant-scoped query indexes
--     4. Revoke PUBLIC/anon access, drop open policies, and enforce strict RLS
--
-- Backfill target: AllSet ('a1150000-0000-4000-8000-000000000001')
-- ============================================================================

BEGIN;

-- ----------------------------------------------------------------------------
-- 0. Validate backfill organization UUID
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    v_default_tenant_id UUID := 'a1150000-0000-4000-8000-000000000001'; -- AllSet (slug: allset)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM public.organizations WHERE id = v_default_tenant_id) THEN
        RAISE EXCEPTION 'Organization % does not exist in public.organizations.', v_default_tenant_id;
    END IF;

    PERFORM set_config('app.backfill_tenant_id', v_default_tenant_id::text, true);
END $$;

-- ----------------------------------------------------------------------------
-- 1. Ensure tenant_id column, backfill any NULLs, set DEFAULT & NOT NULL
-- ----------------------------------------------------------------------------
ALTER TABLE public.sales_calls
    ADD COLUMN IF NOT EXISTS tenant_id UUID REFERENCES public.organizations(id);

DO $$
DECLARE
    v_tid UUID := current_setting('app.backfill_tenant_id')::uuid;
BEGIN
    UPDATE public.sales_calls
    SET tenant_id = v_tid
    WHERE tenant_id IS NULL;
END $$;

ALTER TABLE public.sales_calls
    ALTER COLUMN tenant_id SET DEFAULT public.app_tenant_id(),
    ALTER COLUMN tenant_id SET NOT NULL;

-- ----------------------------------------------------------------------------
-- 2. Replace legacy global unique constraints/indexes with tenant-scoped key
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN
        SELECT con.conname AS cname
        FROM pg_constraint con
        JOIN pg_class c ON c.oid = con.conrelid
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND c.relname = 'sales_calls'
          AND con.contype = 'u'
          AND pg_get_constraintdef(con.oid) NOT ILIKE '%tenant_id%'
    LOOP
        EXECUTE format('ALTER TABLE public.sales_calls DROP CONSTRAINT IF EXISTS %I', r.cname);
    END LOOP;

    FOR r IN
        SELECT idx_c.relname AS iname
        FROM pg_index i
        JOIN pg_class tbl_c ON tbl_c.oid = i.indrelid
        JOIN pg_class idx_c ON idx_c.oid = i.indexrelid
        JOIN pg_namespace n ON n.oid = tbl_c.relnamespace
        WHERE n.nspname = 'public'
          AND tbl_c.relname = 'sales_calls'
          AND i.indisunique
          AND NOT i.indisprimary
          AND pg_get_indexdef(i.indexrelid) NOT ILIKE '%tenant_id%'
    LOOP
        EXECUTE format('DROP INDEX IF EXISTS public.%I', r.iname);
    END LOOP;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_sales_calls_tenant_salesperson_call'
          AND conrelid = 'public.sales_calls'::regclass
    ) THEN
        ALTER TABLE public.sales_calls
            ADD CONSTRAINT uq_sales_calls_tenant_salesperson_call
            UNIQUE (tenant_id, salesperson_phone, call_id);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_sales_calls_tenant_created_at
    ON public.sales_calls (tenant_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_sales_calls_tenant_person
    ON public.sales_calls (tenant_id, person_id);

-- ----------------------------------------------------------------------------
-- 3. Tighten RLS policies & revoke anon / PUBLIC privileges
-- ----------------------------------------------------------------------------
REVOKE ALL ON TABLE public.sales_calls FROM PUBLIC, anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.sales_calls TO authenticated;
ALTER TABLE public.sales_calls ENABLE ROW LEVEL SECURITY;

DO $$
DECLARE
    pol RECORD;
BEGIN
    FOR pol IN
        SELECT policyname
        FROM pg_policies
        WHERE schemaname = 'public'
          AND tablename = 'sales_calls'
    LOOP
        EXECUTE format('DROP POLICY IF EXISTS %I ON public.sales_calls', pol.policyname);
    END LOOP;
END $$;

CREATE POLICY tenant_isolation ON public.sales_calls
    FOR ALL TO authenticated
    USING (public.is_active_crm_user() AND tenant_id = public.app_tenant_id())
    WITH CHECK (public.is_active_crm_user() AND tenant_id = public.app_tenant_id());

COMMIT;

NOTIFY pgrst, 'reload schema';
