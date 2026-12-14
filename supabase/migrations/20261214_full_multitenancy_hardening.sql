-- ============================================================================
-- Migration: 20261214_full_multitenancy_hardening.sql
-- Purpose:
--   Complete 100% organization-based multitenancy & multi-org company switching:
--     1. Strictly NO DDL / RLS / backfill modifications to public.user_profiles
--        (uses existing public.user_profiles.default_tenant_id column)
--     2. Upgrade public.app_tenant_id() (STABLE PARALLEL SAFE SECURITY DEFINER):
--          (a) current_setting('app.tenant_id', true) — preserves web/gateway
--          (b) verified user_profiles.default_tenant_id (active member & org)
--          (c) first active organization_members row in an active org
--     3. Multi-org RPCs (authenticated + service_role only):
--          - public.list_my_organizations()
--          - public.set_active_tenant(p_tenant_id UUID)
--          - public.get_tenant_team_members()
--     4. Ensure tenant_id + strict RLS on auxiliary tables if present
--        (lead_state_history, lead_tags, calls_log, lead_communications,
--        conversations, conversation_messages)
--     5. Update resolve_and_attach_contact() to return resolved device_id
--     6. Bundled post-migration verification audit queries (commented at bottom)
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
-- 1. Upgrade public.app_tenant_id() to honor verified user_profiles.default_tenant_id
--    Preserves STABLE PARALLEL SAFE SECURITY DEFINER and SET LOCAL app.tenant_id.
--    Strictly NO modifications to public.user_profiles table or policies.
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.app_tenant_id()
RETURNS UUID
LANGUAGE sql
STABLE PARALLEL SAFE SECURITY DEFINER
SET search_path TO 'public', 'pg_temp'
AS $function$
  SELECT COALESCE(
    nullif(current_setting('app.tenant_id', true), '')::uuid,
    CASE
      WHEN auth.uid() IS NOT NULL THEN COALESCE(
        (
          SELECT om.tenant_id
          FROM public.user_profiles up
          JOIN public.organization_members om
            ON om.user_id = up.user_id
           AND om.tenant_id = up.default_tenant_id
           AND LOWER(COALESCE(om.status, '')) = 'active'
          JOIN public.organizations o
            ON o.id = om.tenant_id
           AND LOWER(COALESCE(o.status, 'active')) = 'active'
          WHERE up.user_id = auth.uid()
          LIMIT 1
        ),
        (
          SELECT m.tenant_id
          FROM public.organization_members m
          JOIN public.organizations o
            ON o.id = m.tenant_id
           AND LOWER(COALESCE(o.status, 'active')) = 'active'
          WHERE m.user_id = auth.uid()
            AND LOWER(COALESCE(m.status, '')) = 'active'
          ORDER BY m.tenant_id ASC
          LIMIT 1
        )
      )
      ELSE NULL
    END
  );
$function$;

REVOKE ALL ON FUNCTION public.app_tenant_id() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.app_tenant_id() TO authenticated, service_role;

-- ----------------------------------------------------------------------------
-- 2. Multi-Org RPCs (strictly NO modifications to public.user_profiles schema/RLS)
--    Uses existing public.user_profiles.default_tenant_id & public.identity_user_role_keys()
-- ----------------------------------------------------------------------------

-- 4.1 list_my_organizations(): returns all active organizations for auth.uid()
CREATE OR REPLACE FUNCTION public.list_my_organizations()
RETURNS JSONB
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_active_tid UUID;
    v_result JSONB := '[]'::jsonb;
BEGIN
    IF v_uid IS NULL OR NOT public.is_active_crm_user() THEN
        RAISE EXCEPTION 'Unauthorized or inactive CRM user' USING ERRCODE = '42501';
    END IF;

    v_active_tid := public.app_tenant_id();

    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'tenant_id', o.id,
                'name', o.name,
                'slug', COALESCE(o.slug, ''),
                'status', COALESCE(o.status, 'active'),
                'roles', CASE
                    WHEN jsonb_array_length(COALESCE(public.identity_user_role_keys(v_uid, o.id), '[]'::jsonb)) > 0
                        THEN public.identity_user_role_keys(v_uid, o.id)
                    ELSE to_jsonb(COALESCE((SELECT up.roles FROM public.user_profiles up WHERE up.user_id = v_uid), ARRAY[]::text[]))
                END,
                'is_active', (o.id = v_active_tid)
            )
            ORDER BY (o.id = v_active_tid) DESC, LOWER(o.name) ASC, o.id ASC
        ),
        '[]'::jsonb
    )
    INTO v_result
    FROM public.organization_members om
    JOIN public.organizations o
      ON o.id = om.tenant_id
     AND LOWER(COALESCE(o.status, 'active')) = 'active'
    WHERE om.user_id = v_uid
      AND LOWER(COALESCE(om.status, '')) = 'active';

    RETURN v_result;
END;
$$;

-- 4.2 set_active_tenant(p_tenant_id): verifies active membership & persists switch
CREATE OR REPLACE FUNCTION public.set_active_tenant(
    p_tenant_id UUID
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_org RECORD;
BEGIN
    IF v_uid IS NULL OR NOT public.is_active_crm_user() THEN
        RAISE EXCEPTION 'Unauthorized or inactive CRM user' USING ERRCODE = '42501';
    END IF;

    IF p_tenant_id IS NULL THEN
        RAISE EXCEPTION 'Target organization ID is required' USING ERRCODE = '22023';
    END IF;

    SELECT o.id, o.name, COALESCE(o.slug, '') AS slug, COALESCE(o.status, 'active') AS status
    INTO v_org
    FROM public.organization_members om
    JOIN public.organizations o
      ON o.id = om.tenant_id
     AND LOWER(COALESCE(o.status, 'active')) = 'active'
    WHERE om.user_id = v_uid
      AND om.tenant_id = p_tenant_id
      AND LOWER(COALESCE(om.status, '')) = 'active'
    LIMIT 1;

    IF v_org.id IS NULL THEN
        RAISE EXCEPTION 'Unauthorized: not an active member of organization %', p_tenant_id USING ERRCODE = '42501';
    END IF;

    UPDATE public.user_profiles
    SET default_tenant_id = v_org.id,
        updated_at = now()
    WHERE user_id = v_uid;

    RETURN jsonb_build_object(
        'tenant_id', v_org.id,
        'name', v_org.name,
        'slug', v_org.slug,
        'status', v_org.status,
        'roles', CASE
            WHEN jsonb_array_length(COALESCE(public.identity_user_role_keys(v_uid, v_org.id), '[]'::jsonb)) > 0
                THEN public.identity_user_role_keys(v_uid, v_org.id)
            ELSE to_jsonb(COALESCE((SELECT up.roles FROM public.user_profiles up WHERE up.user_id = v_uid), ARRAY[]::text[]))
        END,
        'is_active', true
    );
END;
$$;

-- 4.3 get_tenant_team_members(): strictly scoped to active app_tenant_id()
CREATE OR REPLACE FUNCTION public.get_tenant_team_members()
RETURNS JSONB
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_tid UUID := public.app_tenant_id();
    v_result JSONB := '[]'::jsonb;
BEGIN
    IF auth.uid() IS NULL OR NOT public.is_active_crm_user() OR v_tid IS NULL THEN
        RAISE EXCEPTION 'Unauthorized or no active company assigned' USING ERRCODE = '42501';
    END IF;

    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'id', up.user_id,
                'tenant_id', om.tenant_id,
                'full_name', COALESCE(up.full_name, ''),
                'email', COALESCE(up.email, ''),
                'phone', COALESCE(up.phone, ''),
                'roles', CASE
                    WHEN jsonb_array_length(COALESCE(public.identity_user_role_keys(up.user_id, om.tenant_id), '[]'::jsonb)) > 0
                        THEN public.identity_user_role_keys(up.user_id, om.tenant_id)
                    ELSE to_jsonb(COALESCE(up.roles, ARRAY[]::text[]))
                END,
                'is_active', up.is_active
            )
            ORDER BY LOWER(COALESCE(NULLIF(up.full_name, ''), up.email, up.user_id::text)) ASC
        ),
        '[]'::jsonb
    )
    INTO v_result
    FROM public.organization_members om
    JOIN public.user_profiles up
      ON up.user_id = om.user_id
     AND up.is_active = true
    WHERE om.tenant_id = v_tid
      AND LOWER(COALESCE(om.status, '')) = 'active';

    RETURN v_result;
END;
$$;

REVOKE ALL ON FUNCTION public.list_my_organizations() FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.set_active_tenant(UUID) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.get_tenant_team_members() FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.list_my_organizations() TO authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.set_active_tenant(UUID) TO authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.get_tenant_team_members() TO authenticated, service_role;

-- ----------------------------------------------------------------------------
-- 2. Harden auxiliary CRM / communication tables (if present in public schema)
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    v_tid UUID := current_setting('app.backfill_tenant_id')::uuid;
    aux_tables TEXT[] := ARRAY[
        'lead_state_history',
        'lead_tags',
        'calls_log',
        'lead_communications',
        'conversations',
        'conversation_messages'
    ];
    tbl TEXT;
    pol RECORD;
BEGIN
    FOREACH tbl IN ARRAY aux_tables LOOP
        IF EXISTS (
            SELECT 1 FROM information_schema.tables
            WHERE table_schema = 'public' AND table_name = tbl
        ) THEN
            EXECUTE format('ALTER TABLE public.%I ADD COLUMN IF NOT EXISTS tenant_id UUID REFERENCES public.organizations(id);', tbl);
            EXECUTE format('UPDATE public.%I SET tenant_id = %L WHERE tenant_id IS NULL;', tbl, v_tid);
            EXECUTE format('ALTER TABLE public.%I ALTER COLUMN tenant_id SET DEFAULT public.app_tenant_id(), ALTER COLUMN tenant_id SET NOT NULL;', tbl);

            EXECUTE format('REVOKE ALL ON TABLE public.%I FROM PUBLIC, anon;', tbl);
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO authenticated;', tbl);
            EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);

            FOR pol IN
                SELECT policyname FROM pg_policies
                WHERE schemaname = 'public' AND tablename = tbl
            LOOP
                EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I;', pol.policyname, tbl);
            END LOOP;

            EXECUTE format(
                'CREATE POLICY tenant_isolation ON public.%I FOR ALL TO authenticated USING (public.is_active_crm_user() AND tenant_id = public.app_tenant_id()) WITH CHECK (public.is_active_crm_user() AND tenant_id = public.app_tenant_id());',
                tbl
            );
        END IF;
    END LOOP;
END $$;

-- ----------------------------------------------------------------------------
-- 7. Update resolve_and_attach_contact() to return resolved device_id as well
-- ----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.resolve_and_attach_contact(
    p_device_id TEXT,
    p_android_contact_id TEXT,
    p_alias_name TEXT,
    p_phone_number TEXT,
    p_normalized_number TEXT,
    p_device_name TEXT DEFAULT NULL,
    p_device_phone TEXT DEFAULT NULL,
    p_device_identifier TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_tenant_id UUID := public.app_tenant_id();
    v_raw_phone TEXT;
    v_clean_norm TEXT;
    v_clean_alias TEXT;
    v_person_id TEXT;
    v_phone_id TEXT;
    v_alias_id TEXT;
    v_now TIMESTAMPTZ := clock_timestamp();
    v_device_key TEXT;
    v_device_ident TEXT;
    v_resolved_device_id TEXT;
BEGIN
    IF NOT public.is_active_crm_user() OR v_tenant_id IS NULL THEN
        RAISE EXCEPTION 'Unauthorized or no active company assigned' USING ERRCODE = '42501';
    END IF;

    v_raw_phone := TRIM(COALESCE(p_phone_number, ''));
    v_clean_norm := public.normalize_phone_number(
        COALESCE(NULLIF(TRIM(p_normalized_number), ''), v_raw_phone)
    );
    v_clean_alias := TRIM(COALESCE(p_alias_name, ''));
    v_device_key := COALESCE(NULLIF(TRIM(p_device_id), ''), NULLIF(TRIM(p_device_identifier), ''));

    IF v_clean_alias = '' THEN
        v_clean_alias := 'Unknown Contact';
    END IF;

    IF v_clean_norm = '' THEN
        RAISE EXCEPTION 'Normalized phone number cannot be blank';
    END IF;

    IF v_raw_phone = '' THEN
        v_raw_phone := v_clean_norm;
    END IF;

    PERFORM pg_advisory_xact_lock(hashtext('phone_identity_' || v_tenant_id::text || '_' || v_clean_norm));

    IF v_device_key IS NOT NULL AND v_device_key <> '' THEN
        v_device_ident := COALESCE(NULLIF(TRIM(p_device_identifier), ''), v_device_key);

        SELECT id INTO v_resolved_device_id
        FROM public.devices
        WHERE tenant_id = v_tenant_id
          AND (id = v_device_key OR device_identifier = v_device_ident)
        LIMIT 1;

        IF v_resolved_device_id IS NULL THEN
            IF EXISTS (SELECT 1 FROM public.devices WHERE id = v_device_key AND tenant_id <> v_tenant_id) THEN
                v_resolved_device_id := v_tenant_id::text || ':' || v_device_key;
            ELSE
                v_resolved_device_id := v_device_key;
            END IF;

            INSERT INTO public.devices (
                id, tenant_id, device_name, device_phone, device_identifier, created_at, updated_at, last_sync_at
            )
            VALUES (
                v_resolved_device_id,
                v_tenant_id,
                COALESCE(NULLIF(TRIM(p_device_name), ''), 'Android Device'),
                COALESCE(TRIM(p_device_phone), ''),
                v_device_ident,
                v_now,
                v_now,
                v_now
            )
            ON CONFLICT (tenant_id, device_identifier) DO UPDATE
            SET last_sync_at = v_now,
                updated_at = v_now,
                device_name = COALESCE(NULLIF(EXCLUDED.device_name, 'Android Device'), public.devices.device_name)
            RETURNING id INTO v_resolved_device_id;
        ELSE
            UPDATE public.devices
            SET last_sync_at = v_now,
                updated_at = v_now,
                device_name = COALESCE(NULLIF(TRIM(p_device_name), ''), public.devices.device_name)
            WHERE id = v_resolved_device_id
              AND tenant_id = v_tenant_id;
        END IF;
    END IF;

    SELECT person_id, id INTO v_person_id, v_phone_id
    FROM public.phone_numbers
    WHERE tenant_id = v_tenant_id
      AND normalized_number = v_clean_norm
    LIMIT 1;

    IF v_person_id IS NULL THEN
        v_person_id := 'P' || UPPER(SUBSTR(MD5(RANDOM()::TEXT || clock_timestamp()::TEXT), 1, 8));

        INSERT INTO public.people (id, tenant_id, display_name, created_at, updated_at, deleted_at)
        VALUES (v_person_id, v_tenant_id, v_clean_alias, v_now, v_now, NULL);

        v_phone_id := gen_random_uuid()::text;
        INSERT INTO public.phone_numbers (
            id, tenant_id, person_id, phone_number, normalized_number, phone_type, is_primary, created_at, updated_at, deleted_at
        )
        VALUES (
            v_phone_id, v_tenant_id, v_person_id, v_raw_phone, v_clean_norm, 'PRIMARY', true, v_now, v_now, NULL
        )
        ON CONFLICT (tenant_id, normalized_number) DO UPDATE
        SET phone_number = EXCLUDED.phone_number,
            updated_at = v_now,
            deleted_at = NULL
        RETURNING person_id, id INTO v_person_id, v_phone_id;

        PERFORM public.cleanup_orphaned_people(v_tenant_id);
    ELSE
        UPDATE public.people
        SET deleted_at = NULL, updated_at = v_now
        WHERE id = v_person_id
          AND tenant_id = v_tenant_id
          AND deleted_at IS NOT NULL;
    END IF;

    IF v_resolved_device_id IS NOT NULL AND v_resolved_device_id <> '' THEN
        v_alias_id := gen_random_uuid()::text;
        INSERT INTO public.contact_aliases (
            id, tenant_id, person_id, device_id, android_contact_id, alias_name, phone_number, normalized_number, created_at, updated_at, deleted_at
        )
        VALUES (
            v_alias_id,
            v_tenant_id,
            v_person_id,
            v_resolved_device_id,
            COALESCE(TRIM(p_android_contact_id), ''),
            v_clean_alias,
            v_raw_phone,
            v_clean_norm,
            v_now,
            v_now,
            NULL
        )
        ON CONFLICT (tenant_id, device_id, normalized_number) DO UPDATE
        SET alias_name = EXCLUDED.alias_name,
            android_contact_id = EXCLUDED.android_contact_id,
            phone_number = EXCLUDED.phone_number,
            person_id = v_person_id,
            updated_at = v_now,
            deleted_at = NULL
        RETURNING id INTO v_alias_id;
    END IF;

    RETURN jsonb_build_object(
        'tenant_id', v_tenant_id,
        'device_id', v_resolved_device_id,
        'person_id', v_person_id,
        'phone_number_id', v_phone_id,
        'alias_id', v_alias_id
    );
END;
$$;

REVOKE ALL ON FUNCTION public.resolve_and_attach_contact(TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.resolve_and_attach_contact(TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT) TO authenticated, service_role;

COMMIT;

NOTIFY pgrst, 'reload schema';

-- ============================================================================
-- POST-MIGRATION VERIFICATION TEST SUITE
-- Run supabase/diagnostics/test_multitenancy_hardening.sql in SQL Editor
-- (12 automated PASS/FAIL checks with automatic rollback — zero leftover data).
-- ============================================================================
-- 1) Tables with RLS disabled (should return 0 app tables):
--    SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND rowsecurity = false ORDER BY tablename;
--
-- 2) Open anon/public or unconditional USING (true) policies (should return 0 rows):
--    SELECT tablename, policyname, roles, qual, with_check FROM pg_policies
--    WHERE schemaname = 'public'
--      AND (roles @> ARRAY['anon']::name[] OR roles @> ARRAY['public']::name[] OR qual = 'true');
--
-- 3) Non-PK unique constraints/indexes on tenant tables missing tenant_id (should return 0 rows):
--    SELECT tablename, indexname, indexdef FROM pg_indexes
--    WHERE schemaname = 'public'
--      AND tablename IN ('leads_master','people','devices','phone_numbers','contact_aliases','sales_calls')
--      AND indexdef ILIKE 'CREATE UNIQUE INDEX%'
--      AND indexname NOT ILIKE '%_pkey'
--      AND indexdef NOT ILIKE '%tenant_id%';
