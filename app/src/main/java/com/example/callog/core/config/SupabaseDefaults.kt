package com.example.callog.core.config

/**
 * Single centralized source of truth for all remote service configurations,
 * Supabase credentials, table names, RPC names, Firestore collections,
 * Storage paths, SharedPreferences keys, and remote schema field placeholders.
 *
 * All services, repositories, and remote DTO models MUST reference constants
 * from this object rather than hardcoding URLs, keys, table names, or column strings.
 */
object SupabaseDefaults {
    // ── Supabase Connection Configuration ──
    const val URL = "https://nmhgdhehsfcootlqwumw.supabase.co"
    const val ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Im5taGdkaGVoc2Zjb290bHF3dW13Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODgzMjc1OTEsImV4cCI6MjEwMzkwMzU5MX0.ThJvtEr2kmmaPQIPFBy-bCJIliHVqv2m_2SS-ZR2Gm0"

    // Legacy alias compatibility
    const val DEFAULT_URL = URL
    const val DEFAULT_ANON_KEY = ANON_KEY
    const val DEV_URL = URL
    const val DEV_ANON_KEY = ANON_KEY
    const val PROD_URL = URL
    const val PROD_ANON_KEY = ANON_KEY

    // ── Supabase Table Placeholders ──
    const val TABLE_PEOPLE = "people"
    const val TABLE_PHONE_NUMBERS = "phone_numbers"
    const val TABLE_CONTACT_ALIASES = "contact_aliases"
    const val TABLE_DEVICES = "devices"
    const val TABLE_SALES_CALLS = "sales_calls"
    const val TABLE_LEADS_MASTER = "leads_master"
    const val TABLE_LEAD_STAGES = "lead_stages"
    const val TABLE_LEAD_STATUSES = "lead_statuses"
    const val TABLE_LEAD_TASKS = "lead_tasks"
    const val TABLE_LEAD_NOTES = "lead_notes"
    const val TABLE_LEAD_STATE_HISTORY = "lead_state_history"
    const val TABLE_TEAM_MEMBERS = "team_members"
    const val TABLE_NEXT_ACTIONS = "next_actions"
    const val TABLE_LEAD_SOURCES = "lead_sources"
    const val TABLE_LEAD_CONSULTATIONS = "lead_consultations"
    const val TABLE_LEAD_REQUIREMENTS = "lead_requirements"
    const val TABLE_CALLS_LOG = "calls_log"
    const val TABLE_LEAD_COMMUNICATIONS = "lead_communications"
    const val TABLE_USER_PROFILES = "user_profiles"

    // ── Supabase RPC Placeholders ──
    const val RPC_APP_TENANT_ID = "app_tenant_id"
    const val RPC_LIST_MY_ORGANIZATIONS = "list_my_organizations"
    const val RPC_SET_ACTIVE_TENANT = "set_active_tenant"
    const val RPC_GET_TENANT_TEAM_MEMBERS = "get_tenant_team_members"
    const val RPC_RESOLVE_AND_ATTACH_CONTACT = "resolve_and_attach_contact"

    // ── Firebase / Firestore / Storage Placeholders ──
    // Note: Firebase connection strictly relies on app/google-services.json
    const val FIRESTORE_DATABASE_ID = "call-logs"
    const val FIRESTORE_COLLECTION_USERS = "users"
    const val FIRESTORE_COLLECTION_PHONELOGS = "phonelogs"
    const val FIRESTORE_COLLECTION_TEST = "test"
    const val FIRESTORE_DOCUMENT_CONNECTION = "connection"
    const val STORAGE_BUCKET = "allset-244ab.firebasestorage.app"
    const val STORAGE_BUCKET_URL = "gs://allset-244ab.firebasestorage.app"
    const val STORAGE_FOLDER_RECORDINGS = "recordings"

    // ── Device Metadata Preference Placeholders ──
    const val PREFS_FIREBASE = "firebase_prefs"
    const val PREF_KEY_DEVICE_PHONE = "device_phone_number"
    const val PREF_KEY_DEVICE_OWNER = "device_owner_name"
    const val PREF_KEY_CUSTOM_RECORDING_PATH = "custom_recording_path"
    const val PREF_KEY_LAST_SIGNED_IN_USER_ID = "last_signed_in_user_id"
    const val PREF_KEY_SALES_CALLS_CUTOFF_MS = "sales_calls_not_before_ms"

    /**
     * Centralized remote model column & field name placeholders.
     */
    object Fields {
        // Common & Identity Fields
        const val TENANT_ID = "tenant_id"
        const val ID = "id"
        const val DISPLAY_NAME = "display_name"
        const val COMPANY_NAME = "company_name"
        const val NOTES = "notes"
        const val CREATED_AT = "created_at"
        const val UPDATED_AT = "updated_at"
        const val PERSON_ID = "person_id"
        const val PHONE_NUMBER = "phone_number"
        const val NORMALIZED_NUMBER = "normalized_number"
        const val PHONE_TYPE = "phone_type"
        const val IS_PRIMARY = "is_primary"
        const val DEVICE_ID = "device_id"
        const val ANDROID_CONTACT_ID = "android_contact_id"
        const val ALIAS_NAME = "alias_name"
        const val DEVICE_NAME = "device_name"
        const val DEVICE_PHONE = "device_phone"
        const val DEVICE_IDENTIFIER = "device_identifier"
        const val LAST_SYNC_AT = "last_sync_at"

        // RPC Parameter & Response Fields
        const val P_DEVICE_ID = "p_device_id"
        const val P_ANDROID_CONTACT_ID = "p_android_contact_id"
        const val P_ALIAS_NAME = "p_alias_name"
        const val P_PHONE_NUMBER = "p_phone_number"
        const val P_NORMALIZED_NUMBER = "p_normalized_number"
        const val P_DEVICE_NAME = "p_device_name"
        const val P_DEVICE_PHONE = "p_device_phone"
        const val P_DEVICE_IDENTIFIER = "p_device_identifier"
        const val PHONE_NUMBER_ID = "phone_number_id"
        const val ALIAS_ID = "alias_id"
        const val RES_STATUS = "status"
        const val RES_MESSAGE = "message"
        const val RES_PERSON_ID = "person_id"
        const val RES_NORMALIZED_PHONE = "normalized_phone"
        const val RES_ALIAS_ID = "alias_id"
        const val RES_PHONE_ID = "phone_id"

        // CRM Leads Fields
        const val STATUS = "status"
        const val PRIORITY = "priority"
        const val RATING = "rating"
        const val FEEDBACK = "feedback"
        const val FEEDBACK_RATING = "feedback_rating"
        const val OWNER = "owner"
        const val OWNER_ID = "owner_id"
        const val SOURCE = "source"
        const val FOLLOW_UP_DATE = "follow_up_date"
        const val NEXT_FOLLOW_UP_AT = "next_follow_up_at"
        const val IS_ARCHIVED = "is_archived"
        const val ARCHIVED_AT = "archived_at"

        // Client CRM Leads Master Fields
        const val FK_HASH_KEY = "fk_hash_key"
        const val LEAD_NAME = "lead_name"
        const val LEAD_MOBILE = "lead_mobile"
        const val FK_LEAD_STATUS = "fk_lead_status"
        const val FK_LEAD_STAGE = "fk_lead_stage"
        const val FK_PRESALES_OWNER = "fk_presales_owner"
        const val FK_SALES_OWNER = "fk_sales_owner"
        const val FK_NEXT_ACTION = "fk_next_action"
        const val NEXT_ACTION_AT = "next_action_at"
        const val LAST_WA_CONTACTED_AT = "last_wa_contacted_at"
        const val LAST_CALL_CONTACTED_AT = "last_call_contacted_at"
        const val REQUIREMENT_CAPTURED = "requirement_captured"
        const val REQUIREMENT_CAPTURED_AT = "requirement_captured_at"
        const val OPTIONS_SHARED = "options_shared"
        const val OPTIONS_SHARED_AT = "options_shared_at"
        const val VISIT_SCHEDULED_AT = "visit_scheduled_at"
        const val VISIT_STATUS = "visit_status"
        const val LEAD_SOURCE = "lead_source"
        const val FK_LEAD_SOURCE = "fk_lead_source"
        const val FK_LEAD_COMMUNICATION_ID = "fk_lead_communication_id"
        const val AD_ID = "ad_id"

        // Lead Notes, Stages, Statuses, Tasks Fields
        const val LEAD_ID = "lead_id"
        const val NOTE_TEXT = "note_text"
        const val AUTHOR_NAME = "author_name"
        const val AUTHOR_ROLE = "author_role"
        const val NAME = "name"
        const val SORT_ORDER = "sort_order"
        const val IS_ACTIVE = "is_active"
        const val KIND = "kind"
        const val COUNTS_AS_ACTIVE = "counts_as_active"
        const val TASK_TYPE = "task_type"
        const val TITLE = "title"
        const val FK_ASSIGNEE = "fk_assignee"
        const val DUE_AT = "due_at"
        const val OUTCOME = "outcome"
        const val COMPLETED_AT = "completed_at"
        const val COMPLETED_BY_NAME = "completed_by_name"
        const val COMPLETED_BY_ROLE = "completed_by_role"

        // Team Members, Lead Sources, Consultations & Requirements Fields
        const val ROLE = "role"
        const val PHONE = "phone"
        const val EMAIL = "email"
        const val MOBILE = "mobile"
        const val SUPABASE_USER_ID = "supabase_user_id"
        const val CODE = "code"
        const val CHANNEL = "channel"
        const val SCHEDULED_AT = "scheduled_at"
        const val DURATION_MINUTES = "duration_minutes"
        const val MODE = "mode"
        const val LOCATION = "location"
        const val FK_CONSULTANT = "fk_consultant"
        const val CREATED_BY_NAME = "created_by_name"
        const val CREATED_BY_ROLE = "created_by_role"
        const val WA_DELIVERY_STATUS = "wa_delivery_status"
        const val WA_MESSAGE_ID = "wa_message_id"
        const val WA_ERROR = "wa_error"
        const val BUDGET_MIN_LAKHS = "budget_min_lakhs"
        const val BUDGET_MAX_LAKHS = "budget_max_lakhs"
        const val POSSESSION = "possession"
        const val CARPET_MIN = "carpet_min"
        const val CARPET_MAX = "carpet_max"
        const val CAPTURED_BY_NAME = "captured_by_name"
        const val CAPTURED_BY_ROLE = "captured_by_role"

        // Sales Calls Fields
        const val SALESPERSON_PHONE = "salesperson_phone"
        const val SALESPERSON_NAME = "salesperson_name"
        const val BUYER_PHONE = "buyer_phone"
        const val BUYER_NAME = "buyer_name"
        const val CALL_TYPE = "call_type"
        const val CALL_ID = "call_id"
        const val DURATION = "duration"

        // Client CRM Calls Log & Communications Fields
        const val JOURNEY_STAGE = "journey_stage"
        const val BOT_STATUS = "bot_status"
        const val PAUSE_REASON = "pause_reason"
        const val BHK = "bhk"
        const val LOCALITY = "locality"
        const val BUDGET_MIN = "budget_min"
        const val BUDGET_MAX = "budget_max"
        const val TIMELINE = "timeline"
        const val PURPOSE = "purpose"
        const val AMENITIES = "amenities"
        const val REQUIREMENTS_COMPLETE = "requirements_complete"
        const val PDF_STATUS = "pdf_status"
        const val PDF_SENT_AT = "pdf_sent_at"
        const val MEETING_SCHEDULED_AT = "meeting_scheduled_at"
        const val CAMPAIGN_NAME = "campaign_name"
        const val BROKER_NAME = "broker_name"
        const val LAST_MESSAGE_AT = "last_message_at"
        const val LAST_MESSAGE_TEXT = "last_message_text"
        const val COMMUNICATION_TYPE = "communication_type"
        const val AGENT_PHONE = "agent_phone"
        const val AGENT_NAME = "agent_name"
        const val RECORDING_URL = "recording_url"

        // Firestore Call Document Fields
        const val FS_CALL_ID = "callId"
        const val FS_PHONE_NUMBER = "phoneNumber"
        const val FS_NORMALIZED_PHONE_NUMBER = "normalizedPhoneNumber"
        const val FS_CONTACT_NAME = "contactName"
        const val FS_CALL_TYPE = "callType"
        const val FS_DIRECTION = "direction"
        const val FS_DURATION = "duration"
        const val FS_TIMESTAMP = "timestamp"
        const val FS_HAS_RECORDING = "hasRecording"
        const val FS_RECORDING_UPLOADED = "recordingUploaded"
        const val FS_RECORDING_URL = "recordingUrl"
        const val FS_RECORDING_PATH = "recordingPath"
        const val FS_UPLOADED_AT = "uploadedAt"
        const val FS_RECORDING_UPLOAD_TIMESTAMP = "recordingUploadTimestamp"
        const val FS_NOTES = "notes"
        const val FS_FEEDBACK = "feedback"
        const val FS_FEEDBACK_RATING = "feedbackRating"
        const val FS_DEVICE_ID = "deviceId"
        const val FS_DEVICE_MODEL = "deviceModel"
        const val FS_MANUFACTURER = "manufacturer"
        const val FS_DEVICE_OWNER_PHONE = "deviceOwnerPhone"
        const val FS_DEVICE_OWNER_NAME = "deviceOwnerName"
        const val FS_SYNC_STATUS = "syncStatus"
        const val FS_CREATED_AT = "createdAt"
        const val FS_UPDATED_AT = "updatedAt"
        const val FS_CALL_MADE_AT = "callMadeAt"
        const val FS_CALL_RECEIVED_AT = "callReceivedAt"
        const val FS_SIM_SLOT = "simSlot"
        const val FS_CARRIER_NAME = "carrierName"
        const val FS_LAST_MODIFIED = "lastModified"
        const val FS_FILE_SIZE = "fileSize"
        const val FS_TRANSCRIPT = "transcript"
        const val FS_SUMMARY = "summary"
    }
}
