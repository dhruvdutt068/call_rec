# AllSet Android and production Supabase

**12 December 2026 · Android client only**

The Android client uses the company returned by the existing production Supabase function `app_tenant_id()`. This work requires no new API, SQL migration on Supabase, backend credentials or access to another application. The local Room database has its own migration. Development and verification use the supplied metadata and local tests.

## What the current connection supports

The signed-in role can execute `app_tenant_id()`. When no server context is set, the function selects the first membership ordered by tenant UUID. It does not check organization or membership status. The separate function `is_active_crm_user()` checks the user profile. Android treats the company ID as the current server assignment. It cannot infer that the user has only one membership or that a membership is active.

The exported grants provide no direct membership or role listing for `authenticated`. The function `active_tenants(text)` is restricted and lists organizations globally. A company picker would require a supported way to discover memberships and change the server context on subsequent requests. No picker, manual tenant override or privileged key is included.

## Implemented in the Android client

| Area | Behavior |
|---|---|
| [Supabase service](../app/src/main/java/com/example/callog/data/remote/SupabaseService.kt) | Resolve the signed-in account and company. Test connectivity without downloading a sales call. Filter and validate reads/writes by company across `leads_master`, CRM lookups (`lead_stages`, `lead_statuses`, `next_actions`, `lead_sources`), child tables (`lead_tasks`, `lead_notes`, `lead_consultations`, `lead_requirements`), and `sales_calls`. |
| Lead & child writes | Send `tenant_id` explicitly on `leads_master`, `lead_tasks`, `lead_notes`, `lead_consultations`, `lead_requirements`, and `sales_calls` writes. For leads with a hash, use the exported composite key `tenant_id,fk_hash_key`. Require a matching returned row when updating leads, tasks, consultations, and requirements. |
| [Lead sync](../app/src/main/java/com/example/callog/data/repository/LeadMasterRepositoryImpl.kt) | Recheck the assignment on sync. Bind one user and company to the local cache. Keep offline edits and child mutations tied to that binding. Reject incomplete page sequences on request failure so they cannot trigger pruning. |
| [Local cache](../app/src/main/java/com/example/callog/data/local/dao/LeadMasterDao.kt) | Limit lead and child-table (`lead_tasks`, `lead_notes`, `lead_consultations`, `lead_requirements`) lookups, searches, and edits to the enabled company. Lock access when sync detects a different or missing assignment. Clear cached CRM tables and `sales_calls` on sign-out / fresh sign-in. |
| Sales calls | Attach `tenant_id` on `syncSalesCalls` uploads, filter `fetchSalesCalls` reads by the resolved company, and reject mismatched results. A failed CRM sync prevents the subsequent call pull in that worker pass. |

## Local upgrade and recovery

Room version 30 adds a nullable company ID on leads and a single cache binding. The [29 to 30 migration](../app/src/main/java/com/example/callog/di/DatabaseModule.kt) resets the lead cursor so the first successful pull can repopulate the cache. Existing unassigned rows stay hidden. Pending unassigned leads are excluded from upload and protected from replacement during the pull. There is no automatic attribution of old drafts.

The first binding requires connectivity. A transport failure during later refreshes leaves the existing offline cache available. An explicit null or conflicting assignment pauses lead access. The existing sign-out and fresh sign-in flows clear CRM tables, including pending drafts. Preserve any unsynced work before using those flows. No recovery interface for legacy drafts is included.

## Production limits

- **Contacts and devices** — Scoped by `tenant_id` via [20261214_contacts_devices_multitenancy.sql](../supabase/migrations/20261214_contacts_devices_multitenancy.sql) (tables, triggers, composite unique keys, the 3 RPCs, and RLS). Android contact/device sync attaches `tenant_id`, uses composite `onConflict` keys, validates returned `tenant_id`, and clears contact/device caches on sign-out and fresh sign-in.
- **Sales calls** — Scoped by `tenant_id` via [20261214_sales_calls_multitenancy.sql](../supabase/migrations/20261214_sales_calls_multitenancy.sql) (`UNIQUE (tenant_id, salesperson_phone, call_id)` + strict RLS), Room v31 (`tenantId`, `isRemoteOnly`, composite `UNIQUE(salespersonPhone, callId)`, `crm_session`-gated `SalesCallDao`), verified-tenant `SyncWorker` ordering, account-switch call cutoff, `calls_research.personId` clearing on sign-out, and `SIMULATED` status isolation.
- **Access policies** — The supplied database grants and unconditional row policies allow both client roles broad access to contacts, devices and sales calls. Client filters apply only to the requests that use them. They cannot enforce server-side isolation. The export does not show which routes are public or whether any data was accessed.
- **Team members, roles & legacy leads** — `user_profiles` (`fetchTeamMembers`) and the legacy `leads` table are not partitioned by `tenant_id` in the exported grants; multi-company switching and per-tenant roles require backend grants/RPCs for `organization_members` / `identity_user_roles` and server-side context switching. Firebase Firestore & Storage remain unchanged (multitenancy is Supabase-only).

## Verification before release

1. Run `./gradlew --offline :app:testProdDebugUnitTest` and review the [tenant tests](../app/src/test/java/com/example/callog/remote/SupabaseTenantTest.kt).
2. Use synthetic data to check an upgrade with queued legacy drafts, a new lead created offline after initial sync, and the same phone number in two companies.
3. Confirm null or changed assignments close the lead cache, a failed page does not prune it, and failed updates stay pending.
4. Check the user-visible behavior of the first sync and review the handling of unassigned drafts before distributing an upgrade. Keep live production writes out of automated tests.
