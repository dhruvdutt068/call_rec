-- ============================================================================
-- Migration: 20261208_auth_rls_hardening.sql
-- Purpose:
--   1. Enforce authenticated-only Row Level Security (RLS) across all AllSet
--      Android CRM & Identity tables.
--   2. Revoke all open `anon` / `PUBLIC` table and RPC permissions.
--   3. Gate access via `public.user_profiles` (`is_active = true`) and provide
--      admin helpers (`is_crm_admin()`) + automatic profile sync for `auth.users`.
--
-- Rollout note:
--   Deploy the Android app build with Supabase Auth enabled before running this
--   migration so active devices can authenticate with Email & Password.
-- ============================================================================

BEGIN;

-- ----------------------------------------------------------------------------
-- 1. Ensure public.user_profiles exists and auto-syncs with auth.users
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.user_profiles (
    user_id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    full_name TEXT NOT NULL DEFAULT '',
    roles TEXT[] NOT NULL DEFAULT ARRAY['sales']::text[],
    phone TEXT NOT NULL DEFAULT '',
    is_active BOOLEAN NOT NULL DEFAULT true,
    legacy_migrated_at TIMESTAMPTZ NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Backfill any existing auth.users who do not yet have a user_profiles row
INSERT INTO public.user_profiles (user_id, email, full_name, phone, roles, is_active)
SELECT
    u.id,
    COALESCE(u.email, ''),
    COALESCE(u.raw_user_meta_data ->> 'full_name', ''),
    COALESCE(u.raw_user_meta_data ->> 'phone', u.phone, ''),
    ARRAY['sales']::text[],
    true
FROM auth.users u
WHERE NOT EXISTS (
    SELECT 1 FROM public.user_profiles p WHERE p.user_id = u.id
);

-- Trigger to auto-create user_profiles row when a new auth user signs up
CREATE OR REPLACE FUNCTION public.handle_new_auth_user()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
BEGIN
    INSERT INTO public.user_profiles (user_id, email, full_name, phone, roles, is_active)
    VALUES (
        NEW.id,
        COALESCE(NEW.email, ''),
        COALESCE(NEW.raw_user_meta_data ->> 'full_name', ''),
        COALESCE(NEW.raw_user_meta_data ->> 'phone', NEW.phone, ''),
        ARRAY['sales']::text[],
        true
    )
    ON CONFLICT (user_id) DO UPDATE
    SET email = COALESCE(NULLIF(EXCLUDED.email, ''), public.user_profiles.email),
        full_name = COALESCE(NULLIF(EXCLUDED.full_name, ''), public.user_profiles.full_name),
        phone = COALESCE(NULLIF(EXCLUDED.phone, ''), public.user_profiles.phone),
        updated_at = now();

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW
    EXECUTE FUNCTION public.handle_new_auth_user();

-- ----------------------------------------------------------------------------
-- 2. RLS Helper Functions (SECURITY DEFINER to avoid recursive RLS lookups)
-- ----------------------------------------------------------------------------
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

CREATE OR REPLACE FUNCTION public.is_crm_admin()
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
             AND (
                 'admin' = ANY(up.roles)
                 OR 'superadmin' = ANY(up.roles)
                 OR 'manager' = ANY(up.roles)
             )
       );
$$;

CREATE OR REPLACE FUNCTION public.current_team_member_id()
RETURNS BIGINT
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
    SELECT tm.id
    FROM public.team_members tm
    WHERE tm.supabase_user_id = auth.uid()
      AND tm.is_active = true
    LIMIT 1;
$$;

REVOKE ALL ON FUNCTION public.is_active_crm_user() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.is_crm_admin() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.current_team_member_id() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_active_crm_user() TO authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.is_crm_admin() TO authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.current_team_member_id() TO authenticated, service_role;

-- ----------------------------------------------------------------------------
-- 3. Drop legacy open anon/public policies and revoke anon table privileges
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    rec RECORD;
    target_tables TEXT[] := ARRAY[
        'people', 'phone_numbers', 'contact_aliases', 'devices', 'sales_calls',
        'leads_master', 'lead_tasks', 'lead_notes', 'lead_state_history',
        'lead_tags', 'lead_consultations',
        'lead_stages', 'lead_statuses', 'next_actions', 'lead_sources', 'team_members',
        'user_profiles', 'leads', 'calls_log', 'lead_communications',
        'conversations', 'conversation_messages'
    ];
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY target_tables LOOP
        IF EXISTS (
            SELECT 1 FROM information_schema.tables
            WHERE table_schema = 'public' AND table_name = tbl
        ) THEN
            EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
            EXECUTE format('REVOKE ALL ON TABLE public.%I FROM anon, PUBLIC;', tbl);

            -- Drop any existing policy targeting anon or public on this table
            FOR rec IN
                SELECT policyname
                FROM pg_policies
                WHERE schemaname = 'public'
                  AND tablename = tbl
                  AND (
                      roles @> ARRAY['anon']::name[]
                      OR roles @> ARRAY['public']::name[]
                      OR policyname ILIKE '%anon%'
                      OR policyname = 'allow_all_mobile_sync'
                  )
            LOOP
                EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I;', rec.policyname, tbl);
            END LOOP;
        END IF;
    END LOOP;
END $$;

-- Ensure sequences remain usable by authenticated users (for IDENTITY/SERIAL inserts)
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO authenticated, service_role;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM anon, PUBLIC;

-- Prevent future tables/routines from accidentally granting anon access
ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL ON TABLES FROM anon, PUBLIC;
ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL ON SEQUENCES FROM anon, PUBLIC;
ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL ON ROUTINES FROM anon, PUBLIC;

-- ----------------------------------------------------------------------------
-- 4. Shared Identity, Call Log & CRM Read/Write Tables (Active CRM Users)
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    tbl TEXT;
    rw_tables TEXT[] := ARRAY[
        'people', 'phone_numbers', 'contact_aliases', 'devices', 'sales_calls',
        'leads_master', 'lead_tasks', 'lead_notes', 'lead_state_history',
        'lead_tags', 'lead_consultations'
    ];
BEGIN
    FOREACH tbl IN ARRAY rw_tables LOOP
        IF EXISTS (
            SELECT 1 FROM information_schema.tables
            WHERE table_schema = 'public' AND table_name = tbl
        ) THEN
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO authenticated;', tbl);
            EXECUTE format('DROP POLICY IF EXISTS "crm_active_user_all_%s" ON public.%I;', tbl, tbl);
            EXECUTE format(
                'CREATE POLICY "crm_active_user_all_%s" ON public.%I FOR ALL TO authenticated USING (public.is_active_crm_user()) WITH CHECK (public.is_active_crm_user());',
                tbl, tbl
            );
        END IF;
    END LOOP;
END $$;

-- ----------------------------------------------------------------------------
-- 5. Reference / Lookup Tables (Read for active users, Write for admins)
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    tbl TEXT;
    lookup_tables TEXT[] := ARRAY[
        'lead_stages', 'lead_statuses', 'next_actions', 'lead_sources', 'team_members'
    ];
BEGIN
    FOREACH tbl IN ARRAY lookup_tables LOOP
        IF EXISTS (
            SELECT 1 FROM information_schema.tables
            WHERE table_schema = 'public' AND table_name = tbl
        ) THEN
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO authenticated;', tbl);
            EXECUTE format('DROP POLICY IF EXISTS "crm_active_user_select_%s" ON public.%I;', tbl, tbl);
            EXECUTE format('DROP POLICY IF EXISTS "crm_admin_write_%s" ON public.%I;', tbl, tbl);

            EXECUTE format(
                'CREATE POLICY "crm_active_user_select_%s" ON public.%I FOR SELECT TO authenticated USING (public.is_active_crm_user());',
                tbl, tbl
            );
            EXECUTE format(
                'CREATE POLICY "crm_admin_write_%s" ON public.%I FOR ALL TO authenticated USING (public.is_crm_admin()) WITH CHECK (public.is_crm_admin());',
                tbl, tbl
            );
        END IF;
    END LOOP;
END $$;

-- ----------------------------------------------------------------------------
-- 6. User Profiles Table (Self-read/update + Admin full access)
-- ----------------------------------------------------------------------------
GRANT SELECT, UPDATE ON TABLE public.user_profiles TO authenticated;
DROP POLICY IF EXISTS "user_profiles_select_self_or_admin" ON public.user_profiles;
DROP POLICY IF EXISTS "user_profiles_update_self" ON public.user_profiles;
DROP POLICY IF EXISTS "user_profiles_admin_all" ON public.user_profiles;

CREATE POLICY "user_profiles_select_self_or_admin"
    ON public.user_profiles
    FOR SELECT
    TO authenticated
    USING (user_id = auth.uid() OR public.is_crm_admin());

CREATE POLICY "user_profiles_update_self"
    ON public.user_profiles
    FOR UPDATE
    TO authenticated
    USING (user_id = auth.uid())
    WITH CHECK (
        user_id = auth.uid()
        AND is_active = (SELECT up.is_active FROM public.user_profiles up WHERE up.user_id = auth.uid())
        AND roles = (SELECT up.roles FROM public.user_profiles up WHERE up.user_id = auth.uid())
    );

CREATE POLICY "user_profiles_admin_all"
    ON public.user_profiles
    FOR ALL
    TO authenticated
    USING (public.is_crm_admin())
    WITH CHECK (public.is_crm_admin());

-- ----------------------------------------------------------------------------
-- 7. Lock Down App RPC Functions to `authenticated` & `service_role` Only
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    fn RECORD;
BEGIN
    FOR fn IN
        SELECT p.oid::regprocedure AS sig
        FROM pg_proc p
        JOIN pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = 'public'
          AND p.proname IN (
              'resolve_and_attach_contact',
              'get_contacts_delta',
              'soft_delete_person',
              'handover_conversation'
          )
    LOOP
        EXECUTE format('REVOKE ALL ON FUNCTION %s FROM PUBLIC, anon;', fn.sig);
        EXECUTE format('GRANT EXECUTE ON FUNCTION %s TO authenticated, service_role;', fn.sig);
    END LOOP;
END $$;

COMMIT;

-- ============================================================================
-- Post-Migration Verification Queries (run in Supabase SQL Editor)
-- ============================================================================
-- 1. Inspect resulting policies:
--    SELECT tablename, policyname, roles, cmd, qual
--    FROM pg_policies
--    WHERE schemaname = 'public'
--    ORDER BY tablename, policyname;
--
-- 2. Confirm active users in public.user_profiles:
--    SELECT user_id, email, full_name, phone, roles, is_active
--    FROM public.user_profiles;
-- ============================================================================
