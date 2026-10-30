-- ====================================================================
-- GLOBAL CONTACTS DELTA SYNC & AUTHORITATIVE IDENTITY RESOLUTION
-- ====================================================================
-- Features added:
-- 1. deleted_at TIMESTAMPTZ on people, phone_numbers, contact_aliases
-- 2. updated_at TIMESTAMPTZ on phone_numbers, contact_aliases
-- 3. Composite keyset indexes (updated_at ASC, id ASC) for pagination
-- 4. Triggers to bump parent people.updated_at when phones/aliases change
-- 5. Atomic, concurrency-safe resolve_and_attach_contact RPC using advisory locking
-- 6. High-performance keyset delta sync RPC get_contacts_delta(...)
-- 7. Soft deletion tombstone RPC soft_delete_person(...)
-- ====================================================================

-- 1. Add deleted_at and updated_at columns
ALTER TABLE public.people ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ DEFAULT NULL;

ALTER TABLE public.phone_numbers ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();
ALTER TABLE public.phone_numbers ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ DEFAULT NULL;

ALTER TABLE public.contact_aliases ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();
ALTER TABLE public.contact_aliases ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ DEFAULT NULL;

-- 2. Keyset pagination & tombstone indexes
CREATE INDEX IF NOT EXISTS idx_people_updated_at_id ON public.people (updated_at ASC, id ASC);
CREATE INDEX IF NOT EXISTS idx_people_deleted_at ON public.people (deleted_at) WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_phone_numbers_updated_at_id ON public.phone_numbers (updated_at ASC, id ASC);
CREATE INDEX IF NOT EXISTS idx_phone_numbers_deleted_at ON public.phone_numbers (deleted_at) WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_contact_aliases_updated_at_id ON public.contact_aliases (updated_at ASC, id ASC);
CREATE INDEX IF NOT EXISTS idx_contact_aliases_deleted_at ON public.contact_aliases (deleted_at) WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_devices_updated_at_id ON public.devices (updated_at ASC, id ASC);

-- 3. Triggers to automatically maintain updated_at and propagate changes to people
CREATE OR REPLACE FUNCTION public.trg_bump_people_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        UPDATE public.people
        SET updated_at = clock_timestamp()
        WHERE id = OLD.person_id;
        RETURN OLD;
    ELSE
        UPDATE public.people
        SET updated_at = clock_timestamp()
        WHERE id = NEW.person_id;
        RETURN NEW;
    END IF;
END;
$$;

DROP TRIGGER IF EXISTS trg_phone_numbers_bump_person ON public.phone_numbers;
CREATE TRIGGER trg_phone_numbers_bump_person
AFTER INSERT OR UPDATE OR DELETE ON public.phone_numbers
FOR EACH ROW EXECUTE FUNCTION public.trg_bump_people_updated_at();

DROP TRIGGER IF EXISTS trg_contact_aliases_bump_person ON public.contact_aliases;
CREATE TRIGGER trg_contact_aliases_bump_person
AFTER INSERT OR UPDATE OR DELETE ON public.contact_aliases
FOR EACH ROW EXECUTE FUNCTION public.trg_bump_people_updated_at();

-- 4. ATOMIC CONCURRENCY-SAFE IDENTITY RESOLUTION RPC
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
    v_raw_phone TEXT;
    v_clean_norm TEXT;
    v_clean_alias TEXT;
    v_person_id TEXT;
    v_phone_id TEXT;
    v_alias_id TEXT;
    v_now TIMESTAMPTZ := clock_timestamp();
    v_device_key TEXT;
BEGIN
    v_raw_phone := TRIM(COALESCE(p_phone_number, ''));
    v_clean_norm := public.normalize_phone_number(COALESCE(NULLIF(TRIM(p_normalized_number), ''), v_raw_phone));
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

    -- Concurrency Protection: Transaction-level advisory lock per normalized phone number.
    -- Guarantees that concurrent requests for the same phone number serialize on PostgreSQL.
    PERFORM pg_advisory_xact_lock(hashtext('phone_identity_' || v_clean_norm));

    -- 1. Ensure Device is registered (upsert)
    IF v_device_key IS NOT NULL AND v_device_key <> '' THEN
        INSERT INTO public.devices (id, device_name, device_phone, device_identifier, created_at, updated_at, last_sync_at)
        VALUES (
            v_device_key,
            COALESCE(NULLIF(TRIM(p_device_name), ''), 'Android Device'),
            COALESCE(TRIM(p_device_phone), ''),
            COALESCE(NULLIF(TRIM(p_device_identifier), ''), v_device_key),
            v_now,
            v_now,
            v_now
        )
        ON CONFLICT (id) DO UPDATE
        SET last_sync_at = v_now,
            updated_at = v_now,
            device_name = COALESCE(NULLIF(EXCLUDED.device_name, 'Android Device'), public.devices.device_name);
    END IF;

    -- 2. Check if a phone record already exists for this normalized number
    SELECT person_id, id INTO v_person_id, v_phone_id
    FROM public.phone_numbers
    WHERE normalized_number = v_clean_norm;

    -- 3. If no person found, atomically create canonical Person and Phone record
    IF v_person_id IS NULL THEN
        v_person_id := 'P' || UPPER(SUBSTR(MD5(RANDOM()::TEXT || clock_timestamp()::TEXT), 1, 8));
        
        INSERT INTO public.people (id, display_name, created_at, updated_at, deleted_at)
        VALUES (v_person_id, v_clean_alias, v_now, v_now, NULL);

        v_phone_id := gen_random_uuid()::text;
        INSERT INTO public.phone_numbers (id, person_id, phone_number, normalized_number, phone_type, is_primary, created_at, updated_at, deleted_at)
        VALUES (v_phone_id, v_person_id, v_raw_phone, v_clean_norm, 'PRIMARY', true, v_now, v_now, NULL)
        ON CONFLICT (normalized_number) DO UPDATE
        SET phone_number = EXCLUDED.phone_number,
            updated_at = v_now,
            deleted_at = NULL
        RETURNING person_id, id INTO v_person_id, v_phone_id;

        PERFORM public.cleanup_orphaned_people();
    ELSE
        -- Ensure person is active (resurrect if previously soft-deleted)
        UPDATE public.people
        SET deleted_at = NULL, updated_at = v_now
        WHERE id = v_person_id AND deleted_at IS NOT NULL;
    END IF;

    -- 4. Idempotently attach/update Contact Alias for this Device
    IF v_device_key IS NOT NULL AND v_device_key <> '' THEN
        v_alias_id := gen_random_uuid()::text;
        INSERT INTO public.contact_aliases (id, person_id, device_id, android_contact_id, alias_name, phone_number, normalized_number, created_at, updated_at, deleted_at)
        VALUES (
            v_alias_id,
            v_person_id,
            v_device_key,
            COALESCE(TRIM(p_android_contact_id), ''),
            v_clean_alias,
            v_raw_phone,
            v_clean_norm,
            v_now,
            v_now,
            NULL
        )
        ON CONFLICT (device_id, normalized_number) DO UPDATE
        SET alias_name = EXCLUDED.alias_name,
            android_contact_id = EXCLUDED.android_contact_id,
            phone_number = EXCLUDED.phone_number,
            person_id = v_person_id,
            updated_at = v_now,
            deleted_at = NULL
        RETURNING id INTO v_alias_id;
    END IF;

    RETURN jsonb_build_object(
        'person_id', v_person_id,
        'phone_number_id', v_phone_id,
        'alias_id', v_alias_id
    );
END;
$$;

-- 5. HIGH-PERFORMANCE GLOBAL DELTA SYNC RPC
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
    v_server_time TIMESTAMPTZ := clock_timestamp();
    v_min_sync_time TIMESTAMPTZ := v_server_time - INTERVAL '30 days';
    v_limit INT := LEAST(GREATEST(COALESCE(p_page_size, 100), 1), 500);
    v_contacts JSONB := '[]'::jsonb;
    v_has_more BOOLEAN := false;
    v_next_cursor JSONB := NULL;
    v_requires_full_sync BOOLEAN := false;
    v_last_updated TIMESTAMPTZ := NULL;
    v_last_id TEXT := NULL;
    v_count INT := 0;
    r RECORD;
BEGIN
    -- Check if client cursor is stale beyond tombstone retention window
    IF p_since_updated_at IS NOT NULL AND p_since_updated_at < v_min_sync_time THEN
        RETURN jsonb_build_object(
            'contacts', '[]'::jsonb,
            'server_timestamp', to_char(v_server_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
            'has_more', false,
            'next_cursor', NULL,
            'minimum_supported_sync_timestamp', to_char(v_min_sync_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
            'requires_full_sync', true
        );
    END IF;

    -- Fetch page using keyset pagination: (updated_at, id) > (p_since_updated_at, p_since_id)
    FOR r IN (
        SELECT
            p.id,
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
                    WHERE pn.person_id = p.id
                ),
                '[]'::jsonb
            ) AS phone_numbers,
            COALESCE(
                (
                    SELECT jsonb_agg(
                        jsonb_build_object(
                            'id', ca.id,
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
                    WHERE ca.person_id = p.id
                ),
                '[]'::jsonb
            ) AS aliases
        FROM public.people p
        WHERE (p_since_updated_at IS NULL)
           OR (p.updated_at > p_since_updated_at)
           OR (p.updated_at = p_since_updated_at AND p.id > COALESCE(p_since_id, ''))
        ORDER BY p.updated_at ASC, p.id ASC
        LIMIT v_limit + 1
    ) LOOP
        v_count := v_count + 1;
        IF v_count <= v_limit THEN
            v_contacts := v_contacts || jsonb_build_object(
                'id', r.id,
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
        'contacts', v_contacts,
        'server_timestamp', to_char(v_server_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
        'has_more', v_has_more,
        'next_cursor', v_next_cursor,
        'minimum_supported_sync_timestamp', to_char(v_min_sync_time, 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"'),
        'requires_full_sync', false
    );
END;
$$;

-- 6. SOFT DELETION TOMBSTONE RPC
CREATE OR REPLACE FUNCTION public.soft_delete_person(p_person_id TEXT)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    v_now TIMESTAMPTZ := clock_timestamp();
BEGIN
    UPDATE public.people
    SET deleted_at = v_now, updated_at = v_now
    WHERE id = p_person_id;

    UPDATE public.phone_numbers
    SET deleted_at = v_now, updated_at = v_now
    WHERE person_id = p_person_id;

    UPDATE public.contact_aliases
    SET deleted_at = v_now, updated_at = v_now
    WHERE person_id = p_person_id;

    RETURN FOUND;
END;
$$;

-- 7. Permissions and Grants
GRANT EXECUTE ON FUNCTION public.get_contacts_delta TO anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.resolve_and_attach_contact TO anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.soft_delete_person TO anon, authenticated, service_role;

NOTIFY pgrst, 'reload schema';
