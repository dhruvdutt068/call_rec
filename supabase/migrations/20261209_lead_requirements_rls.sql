-- ============================================================================
-- Migration: 20261209_lead_requirements_rls.sql
-- Purpose:
--   Purely additive, zero-disruption RLS grants and policies for authenticated
--   AllSet Android CRM users across `leads_master`, lookups, child tables, and
--   `user_profiles`.
--
-- Safety Guarantees (Shared Production Database):
--   - Does NOT revoke any permissions from `anon`, `PUBLIC`, or `service_role`.
--   - Does NOT drop any existing policies (preserves `auth_admin_reads_profiles`).
--   - Does NOT modify `ALTER DEFAULT PRIVILEGES` or `auth.users` triggers.
--   - Scopes sequence grants strictly to sequences owned by writable CRM tables.
-- ============================================================================

BEGIN;

-- 1. Active CRM user helper (SECURITY DEFINER to avoid recursive RLS)
CREATE OR REPLACE FUNCTION public.is_active_crm_user()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
  SELECT auth.uid() IS NOT NULL
     AND EXISTS (
       SELECT 1
       FROM public.user_profiles up
       WHERE up.user_id = auth.uid()
         AND up.is_active = true
     );
$$;

GRANT EXECUTE ON FUNCTION public.is_active_crm_user() TO authenticated, service_role;

-- 2. user_profiles: self-read & self-profile update (name/phone only)
GRANT SELECT ON TABLE public.user_profiles TO authenticated;
GRANT UPDATE (full_name, phone, updated_at) ON TABLE public.user_profiles TO authenticated;

DROP POLICY IF EXISTS "allset_app_user_profiles_select_self" ON public.user_profiles;
CREATE POLICY "allset_app_user_profiles_select_self"
  ON public.user_profiles
  FOR SELECT
  TO authenticated
  USING (user_id = auth.uid());

DROP POLICY IF EXISTS "allset_app_user_profiles_update_self" ON public.user_profiles;
CREATE POLICY "allset_app_user_profiles_update_self"
  ON public.user_profiles
  FOR UPDATE
  TO authenticated
  USING (user_id = auth.uid())
  WITH CHECK (user_id = auth.uid());

-- 3. Writable CRM tables (additive permissive policies for active CRM users)
DO $$
DECLARE
  tbl TEXT;
  rw_tables TEXT[] := ARRAY[
    'leads_master', 'lead_tasks', 'lead_notes',
    'lead_consultations', 'lead_requirements'
  ];
BEGIN
  FOREACH tbl IN ARRAY rw_tables LOOP
    IF EXISTS (
      SELECT 1 FROM information_schema.tables
      WHERE table_schema = 'public' AND table_name = tbl
    ) THEN
      EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO authenticated;', tbl);
      EXECUTE format('DROP POLICY IF EXISTS "allset_app_rw_%s" ON public.%I;', tbl, tbl);
      EXECUTE format(
        'CREATE POLICY "allset_app_rw_%s" ON public.%I FOR ALL TO authenticated USING (public.is_active_crm_user()) WITH CHECK (public.is_active_crm_user());',
        tbl, tbl
      );
    END IF;
  END LOOP;
END $$;

-- 4. Reference / Lookup tables (read-only for active CRM users)
DO $$
DECLARE
  tbl TEXT;
  ro_tables TEXT[] := ARRAY[
    'lead_stages', 'lead_statuses', 'next_actions', 'lead_sources'
  ];
BEGIN
  FOREACH tbl IN ARRAY ro_tables LOOP
    IF EXISTS (
      SELECT 1 FROM information_schema.tables
      WHERE table_schema = 'public' AND table_name = tbl
    ) THEN
      EXECUTE format('GRANT SELECT ON TABLE public.%I TO authenticated;', tbl);
      EXECUTE format('DROP POLICY IF EXISTS "allset_app_ro_%s" ON public.%I;', tbl, tbl);
      EXECUTE format(
        'CREATE POLICY "allset_app_ro_%s" ON public.%I FOR SELECT TO authenticated USING (public.is_active_crm_user());',
        tbl, tbl
      );
    END IF;
  END LOOP;
END $$;

-- 5. Sequence access ONLY for sequences owned by the 5 writable CRM tables
DO $$
DECLARE
  seq RECORD;
BEGIN
  FOR seq IN
    SELECT n.nspname AS schema_name, s.relname AS seq_name
    FROM pg_class s
    JOIN pg_namespace n ON n.oid = s.relnamespace
    JOIN pg_depend d ON d.objid = s.oid AND d.deptype IN ('a', 'i')
    JOIN pg_class t ON t.oid = d.refobjid
    JOIN pg_namespace tn ON tn.oid = t.relnamespace
    WHERE s.relkind = 'S'
      AND tn.nspname = 'public'
      AND t.relname IN (
        'leads_master', 'lead_tasks', 'lead_notes',
        'lead_consultations', 'lead_requirements'
      )
  LOOP
    EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE %I.%I TO authenticated;', seq.schema_name, seq.seq_name);
  END LOOP;
END $$;

NOTIFY pgrst, 'reload schema';

COMMIT;
