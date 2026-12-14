-- ============================================================================
-- Test Suite: supabase/diagnostics/test_multitenancy_hardening.sql
-- Purpose:
--   End-to-end automated verification for 20261214_full_multitenancy_hardening.sql.
--   Run directly in Supabase Dashboard -> SQL Editor.
--
-- Safety:
--   100% ZERO persistent writes. All simulated orgs, memberships, contacts,
--   devices, sales_calls, and default_tenant_id updates execute inside a
--   subtransaction that unconditionally rolls back before returning results.
--
-- Output:
--   Returns a clean table of (test_no, test_name, status, details).
--   Every row MUST show status = 'PASS'.
-- ============================================================================

CREATE TEMP TABLE IF NOT EXISTS _mt_test_results (
    test_no INT,
    test_name TEXT,
    status TEXT,
    details TEXT
);
TRUNCATE _mt_test_results;

-- ----------------------------------------------------------------------------
-- PART A: Structural Schema, RLS, Grants & Unique Constraint Audit (Read-Only)
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    v_bad TEXT;
    v_cnt INT;
    v_core_tables TEXT[] := ARRAY[
        'leads_master', 'lead_tasks', 'lead_notes', 'lead_consultations', 'lead_requirements',
        'lead_stages', 'lead_statuses', 'next_actions', 'lead_sources',
        'people', 'devices', 'phone_numbers', 'contact_aliases', 'sales_calls',
        'user_profiles'
    ];
    v_tenant_tables TEXT[] := ARRAY[
        'leads_master', 'lead_tasks', 'lead_notes', 'lead_consultations', 'lead_requirements',
        'lead_stages', 'lead_statuses', 'next_actions', 'lead_sources',
        'people', 'devices', 'phone_numbers', 'contact_aliases', 'sales_calls'
    ];
    v_rpcs TEXT[] := ARRAY[
        'app_tenant_id', 'list_my_organizations', 'set_active_tenant',
        'get_tenant_team_members', 'resolve_and_attach_contact',
        'get_contacts_delta', 'soft_delete_person'
    ];
BEGIN
    -- Test 1: RLS enabled on every core table
    SELECT string_agg(tablename, ', ') INTO v_bad
    FROM pg_tables
    WHERE schemaname = 'public'
      AND tablename = ANY(v_core_tables)
      AND rowsecurity = false;

    INSERT INTO _mt_test_results VALUES (
        1,
        'RLS enabled on all core tables',
        CASE WHEN v_bad IS NULL THEN 'PASS' ELSE 'FAIL' END,
        COALESCE('Missing RLS on: ' || v_bad, 'All core tables have rowsecurity = true')
    );

    -- Test 2: Zero open PERMISSIVE anon/public policies or unconditional USING (true) on tenant tables
    -- (RESTRICTIVE guard policies only narrow access and cannot grant open access)
    SELECT string_agg(tablename || '.' || policyname, ', ') INTO v_bad
    FROM pg_policies
    WHERE schemaname = 'public'
      AND tablename = ANY(v_tenant_tables)
      AND permissive = 'PERMISSIVE'
      AND (
          roles @> ARRAY['anon']::name[]
          OR roles @> ARRAY['public']::name[]
          OR TRIM(COALESCE(qual, '')) = 'true'
      );

    INSERT INTO _mt_test_results VALUES (
        2,
        'Zero open anon/public or USING(true) policies',
        CASE WHEN v_bad IS NULL THEN 'PASS' ELSE 'FAIL' END,
        COALESCE('Open policies found: ' || v_bad, 'No open anon/public/true policies on tenant tables')
    );

    -- Test 3: Every tenant table has NOT NULL tenant_id
    SELECT string_agg(t.tbl, ', ') INTO v_bad
    FROM unnest(v_tenant_tables) AS t(tbl)
    WHERE EXISTS (
        SELECT 1 FROM information_schema.tables
        WHERE table_schema = 'public' AND table_name = t.tbl
    )
    AND NOT EXISTS (
        SELECT 1 FROM information_schema.columns c
        WHERE c.table_schema = 'public'
          AND c.table_name = t.tbl
          AND c.column_name = 'tenant_id'
          AND c.is_nullable = 'NO'
    );

    INSERT INTO _mt_test_results VALUES (
        3,
        'NOT NULL tenant_id column on all tenant tables',
        CASE WHEN v_bad IS NULL THEN 'PASS' ELSE 'FAIL' END,
        COALESCE('Missing/nullable tenant_id: ' || v_bad, 'All tenant tables enforce tenant_id NOT NULL')
    );

    -- Test 4: Zero non-PK unique indexes lacking tenant_id on composite-keyed tables
    SELECT string_agg(tablename || '.' || indexname, ', ') INTO v_bad
    FROM pg_indexes
    WHERE schemaname = 'public'
      AND tablename IN ('leads_master', 'people', 'devices', 'phone_numbers', 'contact_aliases', 'sales_calls')
      AND indexdef ILIKE 'CREATE UNIQUE INDEX%'
      AND indexname NOT ILIKE '%_pkey'
      AND indexdef NOT ILIKE '%tenant_id%';

    INSERT INTO _mt_test_results VALUES (
        4,
        'All non-PK unique indexes include tenant_id',
        CASE WHEN v_bad IS NULL THEN 'PASS' ELSE 'FAIL' END,
        COALESCE('Global unique indexes: ' || v_bad, 'All non-PK unique indexes are tenant-scoped')
    );

    -- Test 5: Required RPCs exist, revoked from anon, executable by authenticated
    SELECT string_agg(r.fn, ', ') INTO v_bad
    FROM unnest(v_rpcs) AS r(fn)
    WHERE NOT EXISTS (
        SELECT 1
        FROM pg_proc p
        JOIN pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = 'public'
          AND p.proname = r.fn
          AND has_function_privilege('authenticated', p.oid, 'EXECUTE')
          AND NOT has_function_privilege('anon', p.oid, 'EXECUTE')
    );

    INSERT INTO _mt_test_results VALUES (
        5,
        'All multi-org & contact RPCs locked to authenticated only',
        CASE WHEN v_bad IS NULL THEN 'PASS' ELSE 'FAIL' END,
        COALESCE('Missing/misconfigured RPCs: ' || v_bad, 'All 7 RPCs exist, granted to authenticated, revoked from anon')
    );

    -- Test 6: Legacy public.leads table is gone
    SELECT COUNT(*) INTO v_cnt
    FROM information_schema.tables
    WHERE table_schema = 'public' AND table_name = 'leads';

    INSERT INTO _mt_test_results VALUES (
        6,
        'Legacy public.leads table removed',
        CASE WHEN v_cnt = 0 THEN 'PASS' ELSE 'FAIL' END,
        CASE WHEN v_cnt = 0 THEN 'public.leads does not exist' ELSE 'public.leads still exists' END
    );
END $$;

-- ----------------------------------------------------------------------------
-- PART B: Live Two-Org Isolation, Switching & Collision Tests (Auto-Rolled Back)
-- ----------------------------------------------------------------------------
DO $$
DECLARE
    v_user_id UUID;
    v_other_user_id UUID;
    v_org_alpha UUID := gen_random_uuid();
    v_org_beta  UUID := gen_random_uuid();
    v_org_gamma UUID := gen_random_uuid(); -- User is NOT a member of Gamma

    v_orgs JSONB;
    v_switched JSONB;
    v_team JSONB;
    v_res_alpha JSONB;
    v_res_beta JSONB;
    v_delta JSONB;
    v_alpha_person_id TEXT;
    v_beta_person_id TEXT;
    v_visible_cnt INT;
    v_unauthorized_blocked BOOLEAN := false;
    v_anon_blocked BOOLEAN := false;

    -- Collect results in memory so they survive subtransaction rollback
    v_sim_results JSONB := '[]'::jsonb;
    v_item JSONB;
BEGIN
    SELECT up.user_id INTO v_user_id
    FROM public.user_profiles up
    WHERE up.is_active = true
    ORDER BY up.created_at ASC
    LIMIT 1;

    SELECT up.user_id INTO v_other_user_id
    FROM public.user_profiles up
    WHERE up.is_active = true
      AND up.user_id <> v_user_id
    ORDER BY up.created_at ASC
    LIMIT 1;

    IF v_user_id IS NULL THEN
        INSERT INTO _mt_test_results VALUES (
            7, 'Live multi-org simulation', 'FAIL',
            'No active user found in public.user_profiles to simulate authenticated session'
        );
        RETURN;
    END IF;

    -- Execute all temporary writes inside a subtransaction that ALWAYS rolls back
    BEGIN
        INSERT INTO public.organizations (id, slug, name, status) VALUES
            (v_org_alpha, 'mt-test-alpha-' || substr(v_org_alpha::text, 1, 6), 'MT Test Alpha', 'active'),
            (v_org_beta,  'mt-test-beta-'  || substr(v_org_beta::text,  1, 6), 'MT Test Beta',  'active'),
            (v_org_gamma, 'mt-test-gamma-' || substr(v_org_gamma::text, 1, 6), 'MT Test Gamma', 'active');

        INSERT INTO public.organization_members (tenant_id, user_id, status) VALUES
            (v_org_alpha, v_user_id, 'active'),
            (v_org_beta,  v_user_id, 'active');

        -- Put a second user ONLY in Alpha (never Beta) to prove team isolation
        IF v_other_user_id IS NOT NULL THEN
            INSERT INTO public.organization_members (tenant_id, user_id, status)
            VALUES (v_org_alpha, v_other_user_id, 'active')
            ON CONFLICT DO NOTHING;
        END IF;

        -- Impersonate authenticated Supabase JWT for v_user_id (no app.tenant_id override)
        PERFORM set_config('app.tenant_id', '', true);
        PERFORM set_config('request.jwt.claim.sub', v_user_id::text, true);
        PERFORM set_config('request.jwt.claims', jsonb_build_object('sub', v_user_id::text, 'role', 'authenticated')::text, true);
        SET LOCAL ROLE authenticated;

        -- Test 7: list_my_organizations() returns both Alpha and Beta, NEVER Gamma
        v_orgs := public.list_my_organizations();
        v_sim_results := v_sim_results || jsonb_build_object(
            'no', 7,
            'name', 'list_my_organizations() returns active memberships only',
            'status', CASE
                WHEN EXISTS (SELECT 1 FROM jsonb_array_elements(v_orgs) e WHERE (e->>'tenant_id')::uuid = v_org_alpha)
                 AND EXISTS (SELECT 1 FROM jsonb_array_elements(v_orgs) e WHERE (e->>'tenant_id')::uuid = v_org_beta)
                 AND NOT EXISTS (SELECT 1 FROM jsonb_array_elements(v_orgs) e WHERE (e->>'tenant_id')::uuid = v_org_gamma)
                THEN 'PASS' ELSE 'FAIL' END,
            'details', 'Returned ' || jsonb_array_length(v_orgs) || ' active orgs (Alpha & Beta present, Gamma excluded)'
        );

        -- Test 8: set_active_tenant() switches app_tenant_id() immediately & blocks unauthorized Gamma
        v_switched := public.set_active_tenant(v_org_alpha);
        IF public.app_tenant_id() <> v_org_alpha THEN
            RAISE EXCEPTION 'app_tenant_id() did not switch to Alpha';
        END IF;

        v_switched := public.set_active_tenant(v_org_beta);
        IF public.app_tenant_id() <> v_org_beta THEN
            RAISE EXCEPTION 'app_tenant_id() did not switch to Beta';
        END IF;

        BEGIN
            PERFORM public.set_active_tenant(v_org_gamma);
        EXCEPTION WHEN insufficient_privilege THEN
            v_unauthorized_blocked := true;
        END;

        v_sim_results := v_sim_results || jsonb_build_object(
            'no', 8,
            'name', 'set_active_tenant() switches app_tenant_id() & blocks non-member org',
            'status', CASE WHEN public.app_tenant_id() = v_org_beta AND v_unauthorized_blocked THEN 'PASS' ELSE 'FAIL' END,
            'details', 'Switched Alpha->Beta via default_tenant_id; unauthorized Gamma switch raised 42501'
        );

        -- Test 9: get_tenant_team_members() strictly scopes members to active org (Beta excludes Alpha-only user)
        v_team := public.get_tenant_team_members();
        v_sim_results := v_sim_results || jsonb_build_object(
            'no', 9,
            'name', 'get_tenant_team_members() isolates members per active company',
            'status', CASE
                WHEN jsonb_array_length(v_team) = 1
                 AND (v_team->0->>'tenant_id')::uuid = v_org_beta
                 AND (v_other_user_id IS NULL OR NOT EXISTS (
                     SELECT 1 FROM jsonb_array_elements(v_team) m WHERE (m->>'id')::uuid = v_other_user_id
                 ))
                THEN 'PASS' ELSE 'FAIL' END,
            'details', 'Beta team count=' || jsonb_array_length(v_team) || ', all tenant_id=Beta, Alpha-only member hidden'
        );

        -- Test 10: Identical phone model ('Pixel 8') + phone number across Alpha & Beta -> zero collision + RLS isolation
        PERFORM public.set_active_tenant(v_org_alpha);
        v_res_alpha := public.resolve_and_attach_contact(
            'Pixel 8', 'android-c1', 'Alpha Lead Contact', '+919999900001', '9999900001', 'Rep Phone', '+911111111111', 'Pixel 8'
        );
        v_alpha_person_id := v_res_alpha->>'person_id';

        PERFORM public.set_active_tenant(v_org_beta);
        v_res_beta := public.resolve_and_attach_contact(
            'Pixel 8', 'android-c1', 'Beta Lead Contact', '+919999900001', '9999900001', 'Rep Phone', '+912222222222', 'Pixel 8'
        );
        v_beta_person_id := v_res_beta->>'person_id';

        SELECT COUNT(*) INTO v_visible_cnt
        FROM public.people
        WHERE id = v_alpha_person_id;

        v_delta := public.get_contacts_delta(NULL, NULL, 50);

        v_sim_results := v_sim_results || jsonb_build_object(
            'no', 10,
            'name', 'Same phone model & number across 2 orgs: zero PK collision & zero cross-tenant reads',
            'status', CASE
                WHEN (v_res_alpha->>'tenant_id')::uuid = v_org_alpha
                 AND (v_res_beta->>'tenant_id')::uuid = v_org_beta
                 AND COALESCE(v_res_beta->>'device_id', '') <> ''
                 AND v_alpha_person_id <> v_beta_person_id
                 AND v_visible_cnt = 0
                 AND (v_delta->>'tenant_id')::uuid = v_org_beta
                 AND NOT EXISTS (
                     SELECT 1 FROM jsonb_array_elements(v_delta->'contacts') c WHERE c->>'id' = v_alpha_person_id
                 )
                THEN 'PASS' ELSE 'FAIL' END,
            'details', 'Alpha person=' || v_alpha_person_id || ' hidden from Beta (count=' || v_visible_cnt || '), Beta device_id=' || COALESCE(v_res_beta->>'device_id', '<null>')
        );

        -- Test 11: sales_calls composite uniqueness (tenant_id, salesperson_phone, call_id) + RLS isolation
        PERFORM public.set_active_tenant(v_org_alpha);
        INSERT INTO public.sales_calls (salesperson_phone, salesperson_name, buyer_phone, buyer_name, call_type, call_id, duration, created_at, tenant_id)
        VALUES ('+919800000001', 'Rep Alpha', '+919999900001', 'Alpha Buyer', 'OUTGOING', 999999991, 45, now(), v_org_alpha);

        PERFORM public.set_active_tenant(v_org_beta);
        INSERT INTO public.sales_calls (salesperson_phone, salesperson_name, buyer_phone, buyer_name, call_type, call_id, duration, created_at, tenant_id)
        VALUES ('+919800000001', 'Rep Beta', '+919999900001', 'Beta Buyer', 'INCOMING', 999999991, 90, now(), v_org_beta);

        SELECT COUNT(*) INTO v_visible_cnt
        FROM public.sales_calls
        WHERE salesperson_phone = '+919800000001' AND call_id = 999999991;

        v_sim_results := v_sim_results || jsonb_build_object(
            'no', 11,
            'name', 'sales_calls allows same (salesperson_phone, call_id) across orgs & isolates reads',
            'status', CASE WHEN v_visible_cnt = 1 THEN 'PASS' ELSE 'FAIL' END,
            'details', 'Beta sees exactly ' || v_visible_cnt || ' row (Alpha row invisible under RLS)'
        );

        -- Test 12: anon role cannot read tenant tables or call multi-org RPCs
        RESET ROLE;
        SET LOCAL ROLE anon;
        BEGIN
            PERFORM public.list_my_organizations();
        EXCEPTION WHEN insufficient_privilege THEN
            v_anon_blocked := true;
        END;

        v_sim_results := v_sim_results || jsonb_build_object(
            'no', 12,
            'name', 'anon role blocked from multi-org RPCs',
            'status', CASE WHEN v_anon_blocked THEN 'PASS' ELSE 'FAIL' END,
            'details', CASE WHEN v_anon_blocked THEN 'anon raised 42501 permission denied' ELSE 'SECURITY FAILURE: anon executed RPC' END
        );

        RESET ROLE;
        -- Force clean rollback of EVERY temporary row created in Part B
        RAISE EXCEPTION '__MT_SIM_ROLLBACK__';
    EXCEPTION
        WHEN OTHERS THEN
            RESET ROLE;
            IF SQLERRM <> '__MT_SIM_ROLLBACK__' THEN
                INSERT INTO _mt_test_results VALUES (
                    99, 'Live simulation runtime error', 'FAIL', SQLSTATE || ': ' || SQLERRM
                );
            END IF;
    END;

    -- Flush collected simulation test results into temp result table
    FOR v_item IN SELECT * FROM jsonb_array_elements(v_sim_results) LOOP
        INSERT INTO _mt_test_results VALUES (
            (v_item->>'no')::int,
            v_item->>'name',
            v_item->>'status',
            v_item->>'details'
        );
    END LOOP;
END $$;

SELECT test_no, test_name, status, details
FROM _mt_test_results
ORDER BY test_no;
