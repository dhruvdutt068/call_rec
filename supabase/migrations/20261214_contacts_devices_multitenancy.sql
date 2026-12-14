-- ============================================================================
-- Migration: 20261214_contacts_devices_multitenancy.sql
-- Purpose:
--   Add organization-based multitenancy (tenant_id) to:
--     1. Tables: people, devices, phone_numbers, contact_aliases
--     2. Composite unique constraints & keyset pagination indexes
--     3. Triggers & helper functions (including sales_calls person resolution)
--     4. SECURITY DEFINER RPCs:
--          - resolve_and_attach_contact
--          - get_contacts_delta
--          - soft_delete_person
--     5. Tenant-scoped RLS policies & revocation of anon/PUBLIC access
--
-- BEFORE RUNNING:
--   Backfill target is set to AllSet ('a1150000-0000-4000-8000-000000000001').
-- ============================================================================

BEGIN;

-- ----------------------------------------------------------------------------
-- 0. Configuration: validate backfill organization UUID
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    v_default_tenant_id UUID := 'a1150000-0000-4000-8000-000000000001'; -- AllSet (slug: allset)
BEGIN
    IF NOT EXISTS (SELECT 1 FROM public.organizations WHERE id = v_default_tenant_id) THEN
        RAISE EXCEPTION 'Organization % does not exist in public.organizations.', v_default_tenant_id;
    END IF;

    -- Store in transaction-local setting for Step 1 backfill
    PERFORM set_config('app.backfill_tenant_id', v_default_tenant_id::text, true);
END $$;

-- ----------------------------------------------------------------------------
-- 1. Add tenant_id column, backfill existing rows, set DEFAULT & NOT NULL
-- ----------------------------------------------------------------------------
ALTER TABLE public.people          ADD COLUMN IF NOT EXISTS tenant_id UUID REFERENCES public.organizations(id);
ALTER TABLE public.devices         ADD COLUMN IF NOT EXISTS tenant_id UUID REFERENCES public.organizations(id);
ALTER TABLE public.phone_numbers   ADD COLUMN IF NOT EXISTS tenant_id UUID REFERENCES public.organizations(id);
ALTER TABLE public.contact_aliases ADD COLUMN IF NOT EXISTS tenant_id UUID REFERENCES public.organizations(id);

DO $$
DECLARE
    v_tid UUID := current_setting('app.backfill_tenant_id')::uuid;
BEGIN
    UPDATE public.people          SET tenant_id = v_tid WHERE tenant_id IS NULL;
    UPDATE public.devices         SET tenant_id = v_tid WHERE tenant_id IS NULL;
    UPDATE public.phone_numbers   SET tenant_id = v_tid WHERE tenant_id IS NULL;
    UPDATE public.contact_aliases SET tenant_id = v_tid WHERE tenant_id IS NULL;
END $$;

ALTER TABLE public.people
    ALTER COLUMN tenant_id SET DEFAULT public.app_tenant_id(),
    ALTER COLUMN tenant_id SET NOT NULL;

ALTER TABLE public.devices
    ALTER COLUMN tenant_id SET DEFAULT public.app_tenant_id(),
    ALTER COLUMN tenant_id SET NOT NULL;

ALTER TABLE public.phone_numbers
    ALTER COLUMN tenant_id SET DEFAULT public.app_tenant_id(),
    ALTER COLUMN tenant_id SET NOT NULL;

ALTER TABLE public.contact_aliases
    ALTER COLUMN tenant_id SET DEFAULT public.app_tenant_id(),
    ALTER COLUMN tenant_id SET NOT NULL;

-- ----------------------------------------------------------------------------
-- 2. Replace legacy global unique constraints/indexes with tenant-scoped ones
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    r RECORD;
BEGIN
    -- Drop any non-PK UNIQUE constraint on these 3 tables that does NOT include tenant_id
    FOR r IN
        SELECT c.relname AS tbl, con.conname AS cname
        FROM pg_constraint con
        JOIN pg_class c ON c.oid = con.conrelid
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public'
          AND con.contype = 'u'
          AND c.relname IN ('devices', 'phone_numbers', 'contact_aliases')
          AND pg_get_constraintdef(con.oid) NOT ILIKE '%tenant_id%'
    LOOP
        EXECUTE format('ALTER TABLE public.%I DROP CONSTRAINT IF EXISTS %I', r.tbl, r.cname);
    END LOOP;

    -- Drop any standalone UNIQUE index (non-PK) on these 3 tables that does NOT include tenant_id
    FOR r IN
        SELECT idx_c.relname AS iname
        FROM pg_index i
        JOIN pg_class tbl_c ON tbl_c.oid = i.indrelid
        JOIN pg_class idx_c ON idx_c.oid = i.indexrelid
        JOIN pg_namespace n ON n.oid = tbl_c.relnamespace
        WHERE n.nspname = 'public'
          AND tbl_c.relname IN ('devices', 'phone_numbers', 'contact_aliases')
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
        WHERE conname = 'uq_devices_tenant_identifier'
          AND conrelid = 'public.devices'::regclass
    ) THEN
        ALTER TABLE public.devices
            ADD CONSTRAINT uq_devices_tenant_identifier UNIQUE (tenant_id, device_identifier);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_phone_numbers_tenant_normalized'
          AND conrelid = 'public.phone_numbers'::regclass
    ) THEN
        ALTER TABLE public.phone_numbers
            ADD CONSTRAINT uq_phone_numbers_tenant_normalized UNIQUE (tenant_id, normalized_number);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_contact_aliases_tenant_device_phone'
          AND conrelid = 'public.contact_aliases'::regclass
    ) THEN
        ALTER TABLE public.contact_aliases
            ADD CONSTRAINT uq_contact_aliases_tenant_device_phone UNIQUE (tenant_id, device_id, normalized_number);
    END IF;
END $$;

-- Tenant-scoped lookup & keyset pagination indexes
CREATE INDEX IF NOT EXISTS idx_people_tenant_updated_id
    ON public.people (tenant_id, updated_at ASC, id ASC);
CREATE INDEX IF NOT EXISTS idx_people_tenant_display_name
    ON public.people (tenant_id, display_name);
CREATE INDEX IF NOT EXISTS idx_devices_tenant_updated_id
    ON public.devices (tenant_id, updated_at ASC, id ASC);
CREATE INDEX IF NOT EXISTS idx_phone_numbers_tenant_person
    ON public.phone_numbers (tenant_id, person_id);
CREATE INDEX IF NOT EXISTS idx_contact_aliases_tenant_person
    ON public.contact_aliases (tenant_id, person_id);
CREATE INDEX IF NOT EXISTS idx_contact_aliases_tenant_device
    ON public.contact_aliases (tenant_id, device_id);

-- ----------------------------------------------------------------------------
-- 3. Scope triggers & helper functions by tenant_id
-- ----------------------------------------------------------------------------

-- 3.1 Bump parent people.updated_at within the same tenant only
CREATE OR REPLACE FUNCTION public.trg_bump_people_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        UPDATE public.people
        SET updated_at = clock_timestamp()
        WHERE id = OLD.person_id
          AND tenant_id = OLD.tenant_id;
        RETURN OLD;
    ELSE
        UPDATE public.people
        SET updated_at = clock_timestamp()
        WHERE id = NEW.person_id
          AND tenant_id = NEW.tenant_id;
        RETURN NEW;
    END IF;
END;
$$;

-- 3.2 Contact aliases enforce canonical person_id WITHIN the same tenant only
CREATE OR REPLACE FUNCTION public.trg_enforce_canonical_person_on_alias()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_clean_norm TEXT;
    v_canonical_person_id TEXT;
BEGIN
    IF NEW.tenant_id IS NULL THEN
        NEW.tenant_id := public.app_tenant_id();
    END IF;

    v_clean_norm := public.normalize_phone_number(
        COALESCE(NULLIF(TRIM(NEW.normalized_number), ''), NEW.phone_number)
    );

    IF v_clean_norm IS NOT NULL AND v_clean_norm <> '' AND NEW.tenant_id IS NOT NULL THEN
        SELECT person_id INTO v_canonical_person_id
        FROM public.phone_numbers
        WHERE tenant_id = NEW.tenant_id
          AND normalized_number = v_clean_norm
        LIMIT 1;

        IF v_canonical_person_id IS NOT NULL AND v_canonical_person_id <> NEW.person_id THEN
            NEW.person_id := v_canonical_person_id;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

-- 3.3 Sales calls enforce canonical person_id WITHIN the same tenant only
CREATE OR REPLACE FUNCTION public.trg_enforce_canonical_person_on_call()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_clean_buyer_norm TEXT;
    v_canonical_person_id TEXT;
BEGIN
    IF NEW.buyer_phone IS NOT NULL AND NEW.buyer_phone <> '' AND NEW.tenant_id IS NOT NULL THEN
        v_clean_buyer_norm := public.normalize_phone_number(NEW.buyer_phone);
        IF v_clean_buyer_norm <> '' THEN
            SELECT person_id INTO v_canonical_person_id
            FROM public.phone_numbers
            WHERE tenant_id = NEW.tenant_id
              AND normalized_number = v_clean_buyer_norm
            LIMIT 1;

            IF v_canonical_person_id IS NOT NULL THEN
                NEW.person_id := v_canonical_person_id;
            END IF;
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

-- 3.4 Orphan cleanup strictly scoped to a single tenant
DROP FUNCTION IF EXISTS public.cleanup_orphaned_people();
CREATE OR REPLACE FUNCTION public.cleanup_orphaned_people(
    p_tenant_id UUID DEFAULT public.app_tenant_id()
)
RETURNS INTEGER
LANGUAGE plpgsql
AS $$
DECLARE
    v_deleted_count INTEGER := 0;
BEGIN
    IF p_tenant_id IS NULL THEN
        RETURN 0;
    END IF;

    WITH deleted AS (
        DELETE FROM public.people p
        WHERE p.tenant_id = p_tenant_id
          AND NOT EXISTS (
              SELECT 1 FROM public.phone_numbers pn
              WHERE pn.tenant_id = p.tenant_id AND pn.person_id = p.id
          )
          AND NOT EXISTS (
              SELECT 1 FROM public.contact_aliases ca
              WHERE ca.tenant_id = p.tenant_id AND ca.person_id = p.id
          )
          AND NOT EXISTS (
              SELECT 1 FROM public.sales_calls sc
              WHERE sc.tenant_id = p.tenant_id AND sc.person_id = p.id
          )
        RETURNING p.id
    )
    SELECT COUNT(*) INTO v_deleted_count FROM deleted;

    RETURN v_deleted_count;
END;
$$;

CREATE OR REPLACE FUNCTION public.trg_after_alias_cleanup_orphans()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    PERFORM public.cleanup_orphaned_people(public.app_tenant_id());
    RETURN NEW;
END;
$$;

-- ----------------------------------------------------------------------------
-- 4. Update the 3 SECURITY DEFINER RPCs with strict tenant isolation
--    (Preserves existing parameter signatures so current APKs stay compatible)
-- ----------------------------------------------------------------------------

-- 4.1 resolve_and_attach_contact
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

    -- Tenant-scoped advisory lock per (tenant_id, normalized_number)
    PERFORM pg_advisory_xact_lock(hashtext('phone_identity_' || v_tenant_id::text || '_' || v_clean_norm));

    -- 1. Ensure Device is registered for this tenant (never collides with another tenant's PK)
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

    -- 2. Check if a phone record already exists for this tenant + normalized number
    SELECT person_id, id INTO v_person_id, v_phone_id
    FROM public.phone_numbers
    WHERE tenant_id = v_tenant_id
      AND normalized_number = v_clean_norm
    LIMIT 1;

    -- 3. Create canonical Person and Phone record inside this tenant if missing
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

    -- 4. Idempotently attach/update Contact Alias for this tenant + device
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
        'person_id', v_person_id,
        'phone_number_id', v_phone_id,
        'alias_id', v_alias_id
    );
END;
$$;

-- 4.2 get_contacts_delta
CREATE OR REPLACE FUNCTION public.get_contacts_delta(
    p_since_updated_at TIMESTAMPTZ DEFAULT NULL,
    p_since_id TEXT DEFAULT NULL,
    p_page_size INT DEFAULT 100
)
RETURNS JSONB
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_tenant_id UUID := public.app_tenant_id();
    v_server_time TIMESTAMPTZ := clock_timestamp();
    v_min_sync_time TIMESTAMPTZ := v_server_time - INTERVAL '30 days';
    v_limit INT := LEAST(GREATEST(COALESCE(p_page_size, 100), 1), 500);
    v_contacts JSONB := '[]'::jsonb;
    v_has_more BOOLEAN := false;
    v_next_cursor JSONB := NULL;
    v_last_updated TIMESTAMPTZ := NULL;
    v_last_id TEXT := NULL;
    v_count INT := 0;
    r RECORD;
BEGIN
    IF NOT public.is_active_crm_user() OR v_tenant_id IS NULL THEN
        RAISE EXCEPTION 'Unauthorized or no active company assigned' USING ERRCODE = '42501';
    END IF;

    IF p_since_updated_at IS NOT NULL AND p_since_updated_at < v_min_sync_time THEN
        RETURN jsonb_build_object(
            'tenant_id', v_tenant_id,
            'contacts', '[]'::jsonb,
            'server_timestamp', to_char(v_server_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
            'has_more', false,
            'next_cursor', NULL,
            'minimum_supported_sync_timestamp', to_char(v_min_sync_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
            'requires_full_sync', true
        );
    END IF;

    FOR r IN (
        SELECT
            p.id,
            p.tenant_id,
            p.display_name,
            p.company_name,
            p.notes,
            to_char(p.created_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') AS created_at,
            to_char(p.updated_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') AS updated_at_str,
            p.updated_at AS raw_updated_at,
            CASE WHEN p.deleted_at IS NOT NULL THEN to_char(p.deleted_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') ELSE NULL END AS deleted_at,
            COALESCE(
                (
                    SELECT jsonb_agg(
                        jsonb_build_object(
                            'id', pn.id,
                            'tenant_id', pn.tenant_id,
                            'person_id', pn.person_id,
                            'phone_number', pn.phone_number,
                            'normalized_number', pn.normalized_number,
                            'phone_type', pn.phone_type,
                            'is_primary', pn.is_primary,
                            'created_at', to_char(pn.created_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
                            'updated_at', to_char(pn.updated_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
                            'deleted_at', CASE WHEN pn.deleted_at IS NOT NULL THEN to_char(pn.deleted_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') ELSE NULL END
                        )
                    )
                    FROM public.phone_numbers pn
                    WHERE pn.tenant_id = v_tenant_id
                      AND pn.person_id = p.id
                ),
                '[]'::jsonb
            ) AS phone_numbers,
            COALESCE(
                (
                    SELECT jsonb_agg(
                        jsonb_build_object(
                            'id', ca.id,
                            'tenant_id', ca.tenant_id,
                            'person_id', ca.person_id,
                            'device_id', ca.device_id,
                            'android_contact_id', ca.android_contact_id,
                            'alias_name', ca.alias_name,
                            'phone_number', ca.phone_number,
                            'normalized_number', ca.normalized_number,
                            'created_at', to_char(ca.created_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
                            'updated_at', to_char(ca.updated_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
                            'deleted_at', CASE WHEN ca.deleted_at IS NOT NULL THEN to_char(ca.deleted_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') ELSE NULL END
                        )
                    )
                    FROM public.contact_aliases ca
                    WHERE ca.tenant_id = v_tenant_id
                      AND ca.person_id = p.id
                ),
                '[]'::jsonb
            ) AS aliases
        FROM public.people p
        WHERE p.tenant_id = v_tenant_id
          AND (
              p_since_updated_at IS NULL
              OR p.updated_at > p_since_updated_at
              OR (p.updated_at = p_since_updated_at AND p.id > COALESCE(p_since_id, ''))
          )
        ORDER BY p.updated_at ASC, p.id ASC
        LIMIT v_limit + 1
    ) LOOP
        v_count := v_count + 1;
        IF v_count <= v_limit THEN
            v_contacts := v_contacts || jsonb_build_object(
                'id', r.id,
                'tenant_id', r.tenant_id,
                'display_name', r.display_name,
                'company_name', r.company_name,
                'notes', r.notes,
                'created_at', r.created_at,
                'updated_at', r.updated_at_str,
                'deleted_at', r.deleted_at,
                'phone_numbers', r.phone_numbers,
                'aliases', r.aliases
            );
            v_last_updated := r.raw_updated_at;
            v_last_id := r.id;
        ELSE
            v_has_more := true;
        END IF;
    END LOOP;

    IF v_last_updated IS NOT NULL THEN
        v_next_cursor := jsonb_build_object(
            'updated_at', to_char(v_last_updated, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
            'id', v_last_id
        );
    END IF;

    RETURN jsonb_build_object(
        'tenant_id', v_tenant_id,
        'contacts', v_contacts,
        'server_timestamp', to_char(v_server_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
        'has_more', v_has_more,
        'next_cursor', v_next_cursor,
        'minimum_supported_sync_timestamp', to_char(v_min_sync_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
        'requires_full_sync', false
    );
END;
$$;

-- 4.3 soft_delete_person
CREATE OR REPLACE FUNCTION public.soft_delete_person(p_person_id TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_tenant_id UUID := public.app_tenant_id();
    v_now TIMESTAMPTZ := clock_timestamp();
    v_rows INTEGER := 0;
BEGIN
    IF NOT public.is_active_crm_user() OR v_tenant_id IS NULL THEN
        RAISE EXCEPTION 'Unauthorized or no active company assigned' USING ERRCODE = '42501';
    END IF;

    UPDATE public.people
    SET deleted_at = v_now, updated_at = v_now
    WHERE id = p_person_id
      AND tenant_id = v_tenant_id;
    GET DIAGNOSTICS v_rows = ROW_COUNT;

    IF v_rows = 0 THEN
        RETURN false;
    END IF;

    UPDATE public.phone_numbers
    SET deleted_at = v_now, updated_at = v_now
    WHERE person_id = p_person_id
      AND tenant_id = v_tenant_id;

    UPDATE public.contact_aliases
    SET deleted_at = v_now, updated_at = v_now
    WHERE person_id = p_person_id
      AND tenant_id = v_tenant_id;

    RETURN true;
END;
$$;

-- ----------------------------------------------------------------------------
-- 5. Tighten RLS policies & revoke anon / PUBLIC privileges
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
              'cleanup_orphaned_people'
          )
    LOOP
        EXECUTE format('REVOKE ALL ON FUNCTION %s FROM PUBLIC, anon', fn.sig);
        EXECUTE format('GRANT EXECUTE ON FUNCTION %s TO authenticated, service_role', fn.sig);
    END LOOP;
END $$;

DO $$
DECLARE
    t TEXT;
    pol RECORD;
    target_tables TEXT[] := ARRAY['people', 'devices', 'phone_numbers', 'contact_aliases'];
BEGIN
    FOREACH t IN ARRAY target_tables LOOP
        EXECUTE format('REVOKE ALL ON TABLE public.%I FROM PUBLIC, anon', t);
        EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO authenticated', t);
        EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);

        -- Drop all existing policies on this table
        FOR pol IN
            SELECT policyname
            FROM pg_policies
            WHERE schemaname = 'public' AND tablename = t
        LOOP
            EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', pol.policyname, t);
        END LOOP;

        -- Enforce active user + tenant isolation
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON public.%I
             FOR ALL TO authenticated
             USING (public.is_active_crm_user() AND tenant_id = public.app_tenant_id())
             WITH CHECK (public.is_active_crm_user() AND tenant_id = public.app_tenant_id())',
            t
        );
    END LOOP;
END $$;

COMMIT;

NOTIFY pgrst, 'reload schema';
