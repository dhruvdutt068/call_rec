# Call Log & Recording Vault (Callog / AllSet CRM)

A high-performance Android application built using Kotlin and Jetpack Compose designed to scan system call logs, match them with call recording files, provide CRM workflows (Centralized Person Identity, Contacts, Tasks, Meetings, and Feedback), and synchronize all metadata and audio assets to remote backends (**Firebase Firestore**, **Firebase Cloud Storage**, and **Supabase PostgreSQL**).

---

## 🚀 Key Features

* **Centralized Contact & Person Identity Layer**: Treats device-local contacts as aliases resolving to a canonical `Person` entity. Supports multiple phone numbers per person, multi-device contact aliases, and phone number normalization.
* **Global CRM Search**: Real-time search across canonical display names, company names, phone numbers, and cross-device aliases with direct navigation to canonical contact profiles.
* **System Call Log Scanning**: Automatically reads incoming, outgoing, missed, and rejected calls from the Android `CallLog` provider.
* **Call Recording Matching**: Scans device audio files to associate specific recordings (`.m4a`, `.mp3`) with their corresponding call logs based on contact names, phone numbers, and time proximity.
* **Jetpack Navigation 3 CRM Architecture**: State-driven navigation system with multi-backstack state preservation, canonical `contactId`/`personId` routing, and conditional authentication.
* **Firebase Firestore Sync**: Uploads structured call metadata (caller identity, duration, timestamps, device model, and recording URL) to Google Cloud Firestore.
* **Firebase Cloud Storage Uploads**: Uploads audio recording files to secure storage folders structured by date and normalized device details.
* **Supabase Sales & Identity Integration**: Synchronizes canonical `people`, `phone_numbers`, `contact_aliases`, `devices`, and `sales_calls` to remote Supabase PostgreSQL tables.
* **Background Sync Service**: Employs Android `WorkManager` with exponential backoff retries to automatically sync pending data and upload recordings in the background when connected to the internet.
* **Company-specific lead sync** uses the signed-in Supabase assignment for lead reads, writes and local lookups. See the [Android implementation and upgrade notes](documents/MULTITENANCY_IMPLEMENTATION_PLAN.md) for offline behavior and limitations.
* **Local Database Caching (Room v30)**: Offline-first Room SQLite DB caching call records, canonical CRM people, phone numbers, device aliases, favorites, notes, tags, and sync status with `personId` indexing.
* **SIM & Dual SIM Management**: Tracks and handles call routing and identification across multi-SIM hardware through dedicated SIM managers.
* **CRM Custom Ringtone & Haptics Engine**: Dynamic ringtone resolution and distinctive tactile vibration profiles (double-pulse for HOT, standard for WARM, subtle chime for COLD) based on a 5-tier priority hierarchy (Person-specific > CRM Priority > Lead Status > Customer > Default).
* **OEM Dual-Ringing Prevention & MediaStore Contact Sync**: Injects MediaStore-exported ringtone URIs into Android's `ContactsContract.Contacts.CUSTOM_RINGTONE` so Samsung/OEM dialers ring natively without audio collisions or dual-ringing races.
* **Deep Linking**: Full support for `allset://` and `callog://` URIs for contacts (`allset://contact/{id}`), logs (`allset://logs`), search (`allset://contacts/search?q={query}`), tasks, and meetings.

---

## 🛠️ Tech Stack & Architecture

* **Language**: Kotlin 2.1.0 (Modern Android Development)
* **UI Framework**: Jetpack Compose with Material 3 (Compose BOM `2025.09.00`)
* **Navigation**: Jetpack Navigation 3 (State-first, Type-safe keys, Multi-backstack)
* **Dependency Injection**: Dagger Hilt 2.51.1
* **Database**: Room ORM 2.6.1 (SQLite Version 17 with non-destructive migrations)
* **Telecom & In-Call**: Android `InCallService` (`IN_CALL_SERVICE_RINGING`), `RingtoneController`, `AudioManager` Audio Focus, `VibratorManager`
* **Background Processing**: WorkManager
* **Network & Remote Services**:
  * **Firebase**: Firestore (Metadata) & Cloud Storage (Audio assets)
  * **Supabase**: Postgrest Kotlin SDK (Sales calls, Central Identity sync, Authoritative Person Resolution)
* **Media**: Media3 ExoPlayer for audio playback
* **Image Loading**: Coil

---

# 🏛️ Complete File Architecture & Module Breakdown

The codebase strictly follows **Clean Architecture + MVVM + Unidirectional Data Flow (UDF)**:

```text
callog/
│
├── 📁 Gradle & Configs               # Build configuration, Gradle wrapper, properties
├── 📁 AGENTS.md, DESIGN.md & README.md # Workspace rules, design system, project documentation
└── 📁 app/
    ├── 📁 src/main/AndroidManifest.xml# Permissions, receivers, deep-link intent filters
    └── 📁 src/main/java/com/example/callog/
        ├── CallVaultApp.kt           # Application class (@HiltAndroidApp), WorkManager setup
        ├── MainActivity.kt           # Single Activity, Intent handling, Compose Root
        ├── 📁 core/                  # Utilities, diagnostics, logging, connectivity, normalizers
        ├── 📁 data/                  # Data layer (Room DAOs, Entities, Providers, Workers, Remote)
        ├── 📁 di/                    # Dagger Hilt dependency injection modules
        ├── 📁 domain/                # Business logic, models, repository interfaces, use cases
        ├── 📁 presentation/          # Jetpack Compose UI, Navigation 3, ViewModels, Themes
        └── 📁 sim/                   # Dual-SIM detection, routing, and management
```

---

## 1. ⚙️ Root Configuration & Project Files

| File Name | Description & Code Details |
|---|---|
| `build.gradle.kts` | **Root Gradle Build Script**: Defines plugins applied across all submodules (Android Application `8.7.3`, Kotlin Android `2.1.0`, Dagger Hilt `2.51.1`, Kotlin Serialization `2.1.0`, KSP `2.1.0-1.0.29`). |
| `settings.gradle.kts` | **Gradle Settings**: Configures plugin management repositories (Google, MavenCentral, Gradle Plugin Portal) and includes the `:app` module. |
| `gradle.properties` | **JVM & Build Properties**: Allocates JVM heap memory (`-Xmx2048m`), enables AndroidX (`android.useAndroidX=true`), and configures Kotlin compilation optimizations. |
| `gradlew` / `gradlew.bat` | **Gradle Wrapper**: Unix/Bash and Windows batch executables ensuring reproducible Gradle runtime execution. |
| `AGENTS.md` | **Agent Guidelines & Architectural Rules**: Comprehensive rules covering Clean Architecture layers, Kotlin Coroutines dispatchers (`Dispatchers.IO` for DB/network, `Dispatchers.Main` for UI), Compose UDF patterns, Room migration rules, and build/test commands. |
| `DESIGN.md` | **Design System & Visual Identity**: Design tokens, color palettes, editorial typography scales, glassmorphic card standards, and UX tenets. |
| `README.md` | **Project Documentation**: High-level overview of features, setup instructions, architecture diagrams, and complete file breakdown. |
| `app/build.gradle.kts` | **App Module Build Script**: Configures `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`, Jetpack Compose BOM `2025.09.00`, Material 3, Hilt, Room `2.6.1`, Retrofit, Firebase Firestore/Storage, Supabase, and JUnit testing dependencies. |
| `app/src/main/AndroidManifest.xml` | **Android Manifest**: Declares runtime permissions (`READ_CALL_LOG`, `READ_CONTACTS`, `READ_PHONE_STATE`, `READ_MEDIA_AUDIO`, `INTERNET`), registers `CallVaultApp`, `MainActivity`, `CallReceiver` broadcast receiver, and registers deep-link `<intent-filter>` for `allset://` and `callog://` URI schemes. |

---

## 2. 🚀 Application Root & Core Layer (`core/`)

| File Name | Description & Code Details |
|---|---|
| `CallVaultApp.kt` | **Application Class**: Annotated with `@HiltAndroidApp`. Implements `Configuration.Provider` to inject `HiltWorkerFactory` for dependency injection in background WorkManager jobs (`SyncWorker`, `UploadRecordingWorker`). |
| `MainActivity.kt` | **Main ComponentActivity**: Annotated with `@AndroidEntryPoint`. Sets up Edge-to-Edge Compose display, intercepts incoming deep links (`Intent.ACTION_VIEW`), passes parsed URIs to Navigation 3 / AllSet hosts, and hosts `NavGraph`. |
| `core/config/SupabaseDefaults.kt` | **Supabase Constants**: Holds default Supabase endpoint URLs, authentication anon keys, table names (`people`, `phone_numbers`, `contact_aliases`, `devices`, `sales_calls`), and fallback configuration schemas. |
| `core/constants/Constants.kt` | **Global Constants**: Storage keys, shared preferences identifiers, channel notification IDs, sync interval timers, and audio MIME types. |
| `core/diagnostics/DeveloperLogger.kt` | **In-Memory Diagnostic Logger**: Thread-safe circular buffer logging recording matching heuristics, SIM detection events, and sync results for display in `SyncLogsScreen` and `RecordingDiagnosticsScreen`. |
| `core/extensions/Extensions.kt` | **Kotlin Utility Extensions**: Formatting epoch timestamps to readable dates, phone number normalization, and duration formatting (`MM:SS`). |
| `core/utils/PhoneNumberNormalizer.kt` | **Canonical Phone Normalizer**: Strips formatting, country codes, and non-numeric characters down to consistent 10-digit subscriber numbers for cross-device identity resolution. |
| `core/utils/ConnectivityService.kt` | **Network Monitor**: Uses `ConnectivityManager.NetworkCallback` to emit reactive `Flow<Boolean>` network status for offline-first sync triggering. |
| `core/telecom/CallService.kt` | **Android Telecom InCallService**: Authoritative telecom service implementing `IN_CALL_SERVICE_RINGING`, managing native call sessions, callbacks, audio routing, and ringer silence events. |
| `core/telecom/CallRingtoneManager.kt` | **Telecom Ringtone Coordinator**: High-level manager coordinating CRM-driven dynamic ringtone playback, lead status haptic feedback, and audio focus lifecycle. |
| `core/telecom/RingtoneController.kt` | **Authoritative Ringtone Controller**: Plays CRM ringtones via `MediaPlayer`, requests audio focus (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), observes ringer modes (`SILENT`, `VIBRATE`, `NORMAL`), handles transient ducking, and generates lead-aware vibration waveforms. |

---

## 3. 💾 Data Layer (`data/`)

### 3.1 Local Database (Room v16) — `data/local/`

| File Name | Description & Code Details |
|---|---|
| `local/database/CallVaultDatabase.kt` | **Room Database (v17)**: Manages database versioning, entities (`CallEntity`, `SalesCallEntity`, `RecordingEntity`, `SyncLogEntity`, `TracebackEntity`, `ReminderEntity`, `DeviceEntity`, `PersonEntity`, `PhoneNumberEntity`, `ContactAliasEntity`), and abstract DAO getters. |
| `local/database/Converters.kt` | **Room Type Converters**: Serializes/deserializes complex types (e.g. `List<String>`, `UploadStatus`, `MatchStatus`, Date objects) to/from SQLite compatible types. |
| `local/entity/DeviceEntity.kt` | **Device Entity**: Represents hardware device identities with unique `deviceIdentifier`, owner name, phone number, and last sync timestamp. |
| `local/entity/PersonEntity.kt` | **Canonical Person Entity**: Central CRM identity model (`id = "P..."`, `displayName`, `companyName`, `notes`, `syncStatus`). |
| `local/entity/PhoneNumberEntity.kt` | **Phone Number Entity**: Stores multiple phone numbers linked to a Person (`personId` FK with `CASCADE`), phone type, primary flag, and normalized number. |
| `local/entity/ContactAliasEntity.kt` | **Contact Alias Entity**: Captures device-specific contact names (`personId` & `deviceId` FKs with `CASCADE`, `androidContactId`, `aliasName`, `normalizedNumber`). |
| `local/entity/PersonWithDetails.kt` | **Composite Person Model**: Room `@Relation` combining a `PersonEntity` with all its `phone_numbers` and `contact_aliases`. |
| `local/entity/CallEntity.kt` | **Call Entity**: Primary table (`calls_research`) storing call logs (number, name, call type, timestamp, duration, SIM slot, notes, tags, isFavorite, recording path, indexed `personId`). |
| `local/entity/SalesCallEntity.kt` | **Sales Call Entity**: Structured CRM call records with salesperson info, buyer info, duration, timestamp, and linked `personId`. |
| `local/entity/RecordingEntity.kt` | **Recording Entity**: Discovered audio recording assets with file paths, durations, match confidence scores, and cloud upload status. |
| `local/entity/ReminderEntity.kt` | **Reminder Entity**: Scheduled call-back reminders and task deadlines with completion status. |
| `local/entity/SyncLogEntity.kt` | **Sync Log Entity**: Audit trail of sync execution runs, duration, success/failure counts, and error tracebacks. |
| `local/entity/TracebackEntity.kt` | **Diagnostic Traceback Entity**: Detailed error logs captured during audio scanning or network operations. |
| `local/dao/PersonDao.kt` | **Person DAO**: CRUD and reactive query methods for people, phones, aliases, devices, search queries, and sync states. |
| `local/dao/CallDao.kt` | **Call DAO**: CRUD operations, reactive queries for call logs, Person-specific call flows (`getCallsForPersonFlow`), and search queries. |
| `local/dao/SalesCallDao.kt` | **Sales Call DAO**: Queries and updates for CRM deal tracking and sales interaction records. |
| `local/dao/RecordingDao.kt` | **Recording DAO**: Queries for matched/unmatched audio assets and pending cloud upload queues. |
| `local/dao/ReminderDao.kt` | **Reminder DAO**: Queries for upcoming callback reminders and task alerts. |
| `local/dao/SyncLogDao.kt` | **Sync Log DAO**: Methods to append and query synchronization audit entries. |
| `local/dao/TracebackDao.kt` | **Traceback DAO**: Stores system tracebacks for developer inspection. |

### 3.2 Providers, Workers & Repositories — `data/`

| File Name | Description & Code Details |
|---|---|
| `provider/CallLogProvider.kt` | **Call Log Scanner**: Queries Android's `CallLog.Calls` content provider to extract raw call metadata across single and dual-SIM slots. |
| `provider/ContactsProvider.kt` | **Android Contacts Scanner**: Queries Android's `ContactsContract` content provider to match caller IDs with local contact names and photos. |
| `provider/ContactRingtoneSyncManager.kt` | **Contact Ringtone Sync & OEM Delegator**: Synchronizes CRM leads and custom ringtones directly into `ContactsContract.Contacts.CUSTOM_RINGTONE`. Evaluates `PhoneLookup` to delegate ringing to Samsung/OEM dialers, preventing double-ringing collisions. |
| `provider/RecordingScanner.kt` | **Audio Media Scanner**: Scans internal storage directories for audio recording files and uses fuzzy string matching and timestamp heuristics to associate recordings with call logs. |
| `receiver/CallReceiver.kt` | **Telephony Broadcast Receiver**: Listens for phone state changes (`EXTRA_STATE_RINGING`, `EXTRA_STATE_OFFHOOK`, `EXTRA_STATE_IDLE`) to trigger automatic post-call recording rescanning. |
| `remote/FirestoreService.kt` | **Firebase Firestore Client**: Uploads structured call metadata, creates date-partitioned collections, and manages document updates. |
| `remote/SupabaseService.kt` | **Supabase PostgREST Client**: Handles CRUD and batch sync operations for `sales_calls`, `people`, `phone_numbers`, `contact_aliases`, and `devices`. |
| `remote/model/SupabaseIdentityModels.kt` | **Supabase Identity DTOs**: Serialization data classes (`SupabasePerson`, `SupabasePhoneNumber`, `SupabaseContactAlias`, `SupabaseDevice`) for PostgREST upserts. |
| `repository/PersonRepositoryImpl.kt` | **Person Repository Implementation**: Orchestrates Room database caching, device registration, normalization, and contact synchronization. |
| `repository/CallRepositoryImpl.kt` | **Call Repository Implementation**: Implements `CallRepository` interface, coordinating between local Room DB, Android system providers, and `PersonDao` identity resolution. |
| `repository/FirestoreRepositoryImpl.kt` | **Firestore Repository Implementation**: Implements `FirestoreRepository`, managing remote metadata synchronization and offline queuing. |
| `repository/RecordingRepositoryImpl.kt` | **Recording Repository Implementation**: Coordinates audio file discovery, local database caching, and playback source preparation. |
| `repository/RingtoneRepositoryImpl.kt` | **Ringtone Repository Implementation**: Atomically copies and imports audio files into app-private storage (`filesDir/ringtones/`), validates audio metadata, manages SharedPreferences caching, and self-heals corrupted files. |
| `service/UploadServiceImpl.kt` | **Recording Upload Coordinator**: Streams audio files to Firebase Cloud Storage with progress updates. |
| `telecom/DefaultRingtonePolicy.kt` | **CRM Ringtone Policy Engine**: Evaluates 5-tier resolution priority (Person override &rarr; CRM priority &rarr; Lead status &rarr; Customer &rarr; System default). |
| `telecom/MediaStoreRingtoneExporter.kt` | **Public MediaStore Exporter**: Copies private audio tracks to public `MediaStore.Audio.Media` so Samsung InCallUI (separate UID) can access contact ringtones without Scoped Storage `SecurityException`. |
| `worker/SyncWorker.kt` | **Background Sync Worker**: Scheduled periodic WorkManager task that resolves contacts to canonical people, syncs call logs, and pushes pending records to Firebase and Supabase. |
| `worker/UploadRecordingWorker.kt` | **Recording Upload Worker**: Dedicated WorkManager worker executing sequential background uploads of audio files to Firebase Cloud Storage. |

---

## 4. 💉 Dependency Injection (`di/`)

| File Name | Description & Code Details |
|---|---|
| `di/AppModule.kt` | **Application Module**: Provides application context, singletons, `SimManager`, and binds repository implementations (`CallRepository`, `PersonRepository`, `RecordingRepository`, `FirestoreRepository`). |
| `di/DatabaseModule.kt` | **Database Module**: Builds `CallVaultDatabase` singleton with `MIGRATION_5_6`, `MIGRATION_13_14`, `MIGRATION_14_15`, `MIGRATION_15_16`, and `MIGRATION_16_17`, providing all DAOs (`PersonDao`, `CallDao`, `SalesCallDao`, `RecordingDao`, `SyncLogDao`, `TracebackDao`, `ReminderDao`). |
| `di/NetworkModule.kt` | **Network Module**: Provides `SupabaseService`, `FirestoreService`, and network-related singletons. |
| `di/TelecomModule.kt` | **Telecom Dependency Module**: Binds `RingtoneRepository` to `RingtoneRepositoryImpl`, `RingtonePolicy` to `DefaultRingtonePolicy`, `CallOrchestrator`, and exposes `TelecomEntryPoint`. |

---

## 5. 🧠 Domain Layer (`domain/`)

| File Name | Description & Code Details |
|---|---|
| `model/Person.kt` | **Domain Identity Models**: Core business models (`Person`, `PhoneNumber`, `ContactAlias`, `Device`). |
| `model/CallLogEntry.kt` | **Call Log Domain Model**: Clean business model representing an individual call log entry with matched audio details. |
| `model/RecordingFile.kt` | **Recording Domain Model**: Represents an audio recording file with duration, size, and match metadata. |
| `model/SalesCall.kt` | **Sales Call Model**: Domain entity for sales calls with deal stages and customer relationship metrics. |
| `model/FirebaseConfig.kt` & `SupabaseConfig.kt` | **Remote Configuration Models**: Typed connection credentials for backend cloud providers. |
| `repository/PersonRepository.kt` | **Person Repository Interface**: Domain contract for canonical identity resolution, people queries, search, and device syncing. |
| `repository/CallRepository.kt` | **Call Repository Interface**: Defines contracts for fetching, filtering, syncing, and modifying call logs. |
| `repository/FirestoreRepository.kt` | **Firestore Repository Interface**: Defines contracts for remote cloud synchronization. |
| `repository/RecordingRepository.kt` | **Recording Repository Interface**: Defines contracts for audio file scanning and matching. |
| `repository/RingtoneRepository.kt` | **Ringtone Repository Contract**: Interface defining getters and atomic import routines for HOT, WARM, COLD, NEW, CUSTOMER, and person-specific ringtones. |
| `repository/RingtonePolicy.kt` | **Ringtone Policy Contract**: Interface defining `ringtoneFor(person: Person?, lead: Lead?): Uri`. |
| `service/SyncManager.kt` | **Sync Coordination Service**: Domain manager scheduling periodic background sync runs, monitoring network states, and triggering immediate sync requests. |
| `service/CallSessionManager.kt` | **Active Telecom Call Coordinator**: Manages reactive call sessions, coordinates bounded CRM lookup (800ms timeout), evaluates contact existence to delegate ringing or trigger `RingtoneController`, and drives in-call state. |
| `usecase/ResolveAndAttachContactUseCase.kt` | **Identity Resolution Use Case**: Resolves device contacts by normalized phone number, creating canonical people and linking multi-device aliases without duplication. |
| `usecase/SyncCallLogsUseCase.kt` | **Call Log Sync Use Case**: Orchestrates scanning system call logs and updating the local Room database. |
| `usecase/SyncPendingCallsUseCase.kt` | **Cloud Sync Use Case**: Pushes pending local changes to remote Firebase and Supabase backends. |
| `usecase/GetCallLogsUseCase.kt` | **Call Query Use Case**: Reactive queries for filtered, sorted, and searched call logs. |
| `usecase/UpdateCallNotesUseCase.kt` & `UpdateCallTagsUseCase.kt` | **Annotation Use Cases**: Modifies notes and tags on call records. |
| `usecase/ToggleCallFavoriteUseCase.kt` & `DeleteCallUseCase.kt` | **Mutation Use Cases**: Stars/unstars calls or removes entries from the local vault. |
| `usecase/AddReminderUseCase.kt`, `CompleteReminderUseCase.kt`, `DeleteReminderUseCase.kt` | **Reminder Use Cases**: Manages callback reminder lifecycles. |
| `usecase/ClearAllDataUseCase.kt` | **Data Purge Use Case**: Clears local Room databases and resets sync state upon user request. |

---

## 6. 🎨 Presentation Layer (`presentation/`)

### 6.1 Navigation 3 & AllSet Architecture (`presentation/navigation3/`)

| File Name | Description & Code Details |
|---|---|
| `navigation3/Nav3Key.kt` | **Type-Safe Navigation Keys**: Defines destination keys for CRM Tabs (`Dashboard`, `Contacts`, `Tasks`, `Meetings`, `Settings`, `CallLogs`, `DeveloperLogs`), Contacts flow, Tasks, Meetings, and Auth. |
| `navigation3/Nav3BackStack.kt` | **Observable Backstack**: Encapsulates `SnapshotStateList<T>` of typed navigation keys with `navigate`, `pop`, and `popTo` methods. |
| `navigation3/Nav3Display.kt` | **Declarative Nav3 Display**: Observes the topmost key in `Nav3BackStack`, handles smooth page transitions with `AnimatedContent`, and manages hardware back presses. |
| `navigation3/Nav3MultiBackStack.kt` | **Multi-Backstack State**: Maintains isolated backstacks per CRM tab to preserve navigation history and scroll state across tab switches. |
| `navigation3/CrmNav3Container.kt` | **CRM Container Host**: Hosts the bottom navigation bar and renders the active Navigation 3 destination stack. |
| `navigation3/allset/AllSetNavKey.kt` | **AllSet CRM Navigation Keys**: Typed keys for all top-level tabs, contact details, global search, and sub-screen flows. |
| `navigation3/allset/AllSetDeepLinkParser.kt` | **Deep Link Router**: Pure Kotlin URI parser converting `allset://` and `callog://` URIs (`allset://contact/{id}`, `allset://logs`, `allset://contacts/search?q={query}`) to typed navigation keys. |
| `navigation3/allset/AllSetCrmHost.kt` | **AllSet CRM Host Screen**: Implements Navigation 3 display with top-level tabs, adaptive contact layouts, and backstack management. |
| `navigation3/allset/AdaptiveContactsPane.kt` | **Adaptive Large-Screen Layout**: Implements dual-pane layout (List + Details) for tablets and foldables. |
| `navigation3/allset/AllSetResultManager.kt` | **Decoupled Result Passing**: Manages transient result passing between screens without tight coupling. |

### 6.2 Screens (`presentation/screens/`)

| File Name | Description & Code Details |
|---|---|
| `contacts/ContactsScreen.kt` | **Contacts List**: Displays client profiles with real-time filtering, avatars, and direct phone/email shortcuts. |
| `contacts/ContactDetailsScreen.kt` | **Contact Profile**: Displays canonical person identity, company, notes, multiple phone numbers, device aliases, and recent interactions. |
| `contacts/GlobalSearchScreen.kt` | **Global CRM Search**: Real-time multi-attribute search across names, phone numbers, company names, and cross-device aliases. |
| `contacts/ContactSubScreens.kt` | **Contact Sub-Flows**: `WhatsAppScreen`, `EditContactScreen` (returns edited result), and `AddFeedbackScreen` (5-star rating + notes). |
| `tasks/TaskScreens.kt` | **Task Management Flows**: `TaskListScreen`, `CreateTaskScreen` (with result callback), and `TaskDetailsScreen`. |
| `meetings/MeetingScreens.kt` | **Meeting Flows**: `MeetingListScreen`, `ScheduleMeetingScreen`, and `MeetingDetailsScreen`. |
| `auth/AuthScreens.kt` | **Authentication Screens**: `LoginScreen`, `RegisterScreen`, `ForgotPasswordScreen`, and `OtpVerificationScreen`. |
| `home/HomeScreen.kt` & `dashboard/DashboardScreen.kt` | **Home & Dashboard Screens**: Quick stats overview, recent interactions, sync health status widget, and quick actions ("View All" calls). |
| `logs/CallLogsScreen.kt` | **Call Logs Feed**: Main list of incoming, outgoing, and missed calls with audio player controls, search, and back navigation. |
| `details/CallDetailsScreen.kt` & `DetailsScreen.kt` | **Call Detail Screens**: Displays specific call metadata, duration, SIM slot used, recording waveform/playback, tags, and editable notes. |
| `recordings/RecordingManagerScreen.kt` | **Recording Manager**: Lists discovered call recordings, match confidence indicators, and manual matching controls. |
| `analytics/AnalyticsScreen.kt` | **Call Analytics**: Visual charts for call volume, duration metrics, talk-time per SIM, and peak interaction hours. |
| `favorites/FavoritesScreen.kt` | **Favorites Screen**: Filtered feed of starred calls and key client interactions. |
| `settings/SettingsScreen.kt` | **Settings Screen**: Cloud backend credentials configuration (Firebase/Supabase), auto-sync toggles, and business SIM selection. |
| `settings/CrmRingtoneSettingsScreen.kt` | **CRM Ringtone Policy Screen**: Interactive configuration and audio preview for status-based ringtones (Hot, Warm, Cold, Customer, and Default) with system ringtone picker integration. |
| `developer/DeveloperDashboardScreen.kt`, `RecordingDiagnosticsScreen.kt`, `SyncLogsScreen.kt` | **Developer Diagnostic Suite**: Real-time diagnostic monitors for audio scanning heuristics, background sync attempts, and live system tracebacks. |
| `permission/PermissionScreen.kt`, `onboarding/OnboardingScreen.kt`, `splash/SplashScreen.kt` | **Onboarding & Permissions**: Runtime permission rationale dialogs, introductory walkthroughs, and animated splash screen. |

### 6.3 Components, ViewModels, Theme & Navigation

| File Name | Description & Code Details |
|---|---|
| `components/CallCard.kt` | **Call Interaction Card**: Reusable card with caller avatar, call type badge (incoming/outgoing/missed), SIM indicator, duration, and audio play button. |
| `components/GlassyCard.kt` | **Glassmorphic Card**: Translucent elevated surface card with soft 1dp border and theme-aware lighting. |
| `components/ContactAvatar.kt` | **Contact Avatar**: Gradient-backed circular avatar displaying contact photos via Coil or generating two-letter initials. |
| `components/BusinessSimWizardDialog.kt` | **Dual-SIM Configuration Wizard**: Interactive dialog to select which SIM slot is designated for business call syncing. |
| `components/CommonComponents.kt`, `EmptyState.kt`, `LoadingView.kt`, `PermissionDialog.kt`, `SearchBar.kt` | **Design System Components**: Custom search bars, empty state placeholders, loading spinners, and permission dialogs. |
| `viewmodel/ContactDetailsViewModel.kt` | **Contact Details ViewModel**: Receives canonical `contactId: String`, queries repository for details and call logs, and manages UI state. |
| `viewmodel/CallViewModel.kt` & `HomeViewModel.kt` | **Main & Home ViewModels**: Manage call log state flows, search query filtering, manual sync triggers, and audio playback state. |
| `viewmodel/AnalyticsViewModel.kt`, `FavoritesViewModel.kt`, `SettingsViewModel.kt` | **Feature ViewModels**: Manage analytics aggregations, starred calls, and app settings state flows. |
| `theme/Color.kt`, `Theme.kt`, `Type.kt` | **Material 3 Design System**: Custom dark/light color schemes, slate/indigo palettes, typography scales, and shapes. |
| `navigation/BottomNavigationBar.kt`, `NavGraph.kt`, `Screen.kt` | **Navigation Graph**: Bridge routing between existing screens and the new Navigation 3 CRM host. |

---

## 7. 📶 Dual-SIM Management (`sim/`)

| File Name | Description & Code Details |
|---|---|
| `sim/SimInfo.kt` | **SIM Data Model**: Represents SIM slot index (`0` or `1`), subscription ID, carrier name, country ISO, display name, and icon tint. |
| `sim/SimManager.kt` | **Hardware SIM Manager**: Interacts with Android's `SubscriptionManager`, detects active SIM subscriptions, identifies dual-SIM hardware, and maps call logs to physical SIM slots. |
| `sim/SimRepository.kt` | **SIM Preferences Repository**: Persists user selection for which SIM is designated for business syncing. |

---

## 8. 🧪 Unit Test Suites (`app/src/test/`)

228 total unit tests passing with 0 failures:

| Test Suite | Focus & Verified Behavior |
|---|---|
| `CallPersonIdentityResolutionTest.kt` | **Phase 3 Call-to-Person Resolution Tests**: Verifies incoming call normalization and matching to canonical `personId`, unknown number `personId = null` handling (zero phantom contacts), multi-alias name independence, 5-device multi-call resolution, `CallDao` Person queries, and `SalesCallEntity` / `SupabaseSalesCall` `person_id` propagation. |
| `ServerIdentityResolutionTest.kt` | **Phase 2 Server-Side Identity Tests**: Verifies atomic RPC identity resolution, alias idempotency, the 5-device scenario (*Rahul Sharma*, *Rahul*, *Rahul Sir*, *R Sharma*, *ABC Client* &rarr; 1 canonical `Person`, 1 phone, 5 aliases), offline-first fallback, and network error handling. |
| `CentralPersonIdentityTest.kt` | **Central Person Identity Tests**: Verifies canonical `Person` creation, phone number normalization, multi-device alias aggregation (e.g. *Rahul Sharma*, *Rahul Sir*, *ABC Client* &rarr; 1 `Person`), multi-phone storage, and canonical deep links. |
| `AllSetBackNavigationTest.kt` | **Back Navigation Unit Tests**: Tests `push`, `pop`, `popTo`, and `resetToRoot` backstack manipulations. |
| `AllSetDeepLinkTest.kt` | **Deep Link Parser Tests**: Tests URI routing (`allset://contact/{id}`, `whatsapp/{id}`, `task/{id}`, `meeting/{id}`, `logs`, `contacts/search`). |
| `AllSetAuthRoutingTest.kt` | **Conditional Auth Tests**: Tests navigation state transitions between `Unauthenticated` and `Authenticated`. |
| `AllSetContactNavigationTest.kt` | **Canonical ContactId Tests**: Tests contact navigation using canonical IDs and sub-screen transitions. |
| `AllSetMultiBackStackTest.kt` | **Multi-Backstack Isolation Tests**: Tests state preservation across tab switches (Contacts &rarr; Meetings &rarr; Tasks &rarr; Contacts). |
| `AllSetResultPassingTest.kt` | **Result Passing Tests**: Tests `AllSetResultManager` result propagation for `EditContact`, `AddFeedback`, and `CreateTask`. |
| `RingtonePersistenceAndLifecycleTest.kt` | **Ringtone Persistence & Lifecycle Tests**: Verifies atomic audio copying into app-private storage, corrupt 0-byte file handling without data loss, disk file deletion self-healing, and `RingtoneController` idempotency. |
| `CallRingtoneManagerTest.kt` | **CRM Ringtone Priority Tests**: Verifies 5-tier resolution hierarchy (Person override &rarr; CRM priority &rarr; Lead status &rarr; Customer match &rarr; System default fallback) and audio focus teardown. |
| `ContactRingtoneSyncTest.kt` | **Contact Ringtone Sync & OEM Tests**: Verifies foreign key lead status resolution, MediaStore export fallback, unknown caller lead resolution, and non-CRM unknown caller in-app suppression to prevent Samsung dual-ringing collisions. |
| `StorageUploadTest.kt` | **Cloud Storage Upload & Path Formatting Tests**: Verifies error categorization, retryable backoff vs non-retryable handling, offline-first local file retention on 403, and `generateRemoteRecordingPath` formatting caller name, phone number, and callId with sanitization. |
| `CallRecordingTest.kt` & `RecordingStorageManagerTest.kt` | **Recording Controller & Storage Tests**: Verifies in-app recorder minimum 800ms duration protection, `-1007` hardware stop crash prevention, and MediaStore indexing. |
| `RecordingCorrelationMatcherTest.kt` | **Heuristic Matcher Tests**: Verifies weighted correlation scoring (phone normalization, timestamp falloff, duration tolerance, and ordering). |

---

## 9. 🗄️ Phase 2 Server-Side Centralized Identity Resolution (Supabase PostgreSQL)

### PostgreSQL Atomic RPC: `resolve_and_attach_contact`
Located in `supabase/migrations/20260904_phase2_identity_resolution.sql`:
* **Atomic Concurrency-Safe Resolution**: Performs an atomic `INSERT INTO phone_numbers ... ON CONFLICT (normalized_number) DO UPDATE` returning the canonical `person_id` and `phone_number_id`.
* **Idempotent Device Aliases**: Enforces `UNIQUE (device_id, normalized_number)` on `contact_aliases` so repeated syncs from the same device never duplicate aliases.
* **5-Device Acceptance Test Verified**: Sending requests from 5 distinct devices for the same phone number creates exactly **1 Person**, **1 Phone Number**, and **5 Device Aliases**.

```sql
SELECT public.resolve_and_attach_contact(
    p_device_id := 'DEV_001',
    p_android_contact_id := 'c_101',
    p_alias_name := 'Rahul Sharma',
    p_phone_number := '+91 98765 43210',
    p_normalized_number := '9876543210',
    p_device_name := 'Pixel 8 Pro'
);
```

---

## 10. 📞 Phase 3: Connect Call Logs to Canonical Person Identity

Phase 3 anchors all Android call log records directly to the authoritative CRM canonical `Person`:

```text
CallLogProvider (system calls)
       ↓
PhoneNumberNormalizer (E.164 / normalized digits)
       ↓
PersonRepository / PersonDao (canonical identity lookup)
       ↓
canonical personId
       ↓
CallEntity (Room DB indexed column)
       ↓
SyncWorker & SalesCallDao
       ↓
Supabase (sales_calls.person_id)
```

### Key Architectural Decisions & Guarantees
1. **Name-Independent Identity**: A call's ownership is determined exclusively by its normalized phone number matching `phone_numbers.normalized_number`, never by raw Android contact names or cached caller labels.
2. **Strict Unknown-Number Handling**: Ingestion of call logs from unregistered numbers stores `personId = null` directly; no phantom CRM people are created for raw calls.
3. **Room Database v17**: `MIGRATION_16_17` adds `personId` with index to `calls_research` and `sales_calls` tables.
4. **360° Interaction History**: `ContactDetailsViewModel` queries call history exclusively through `callRepository.getCallsForPerson(person.id)`.
5. **PostgreSQL Supabase Migration**: `supabase/migrations/20260904_phase3_calls_person_link.sql` adds `person_id TEXT REFERENCES public.people(id) ON DELETE SET NULL` and a safe backfill query using `public.normalize_phone_number(raw)`.

---

## 11. 👥 Contacts Directory — Two-Tab Architecture

The Contacts Directory enforces a strict two-source model with zero cross-contamination:

```text
                    CONTACTS DIRECTORY
                            │
             ┌──────────────┴──────────────┐
             │                             │
         ☁ CLOUD                       📱 DEVICE
             │                             │
       Supabase only                 Android only
     (Room Offline Cache)          (ContactsContract)
             │                             │
       people + phones             ContactsProvider
       + aliases                           │
             │                     DeviceContactDetails
      ContactDetails                       │
      (canonical personId)         (androidContactId)
                                           │
                                   [ Link to CRM Person ]
```

### Core Invariants & Behavioral Guarantees
1. **Strict Source Isolation**: The Cloud tab never falls back to local device contacts, and the Device tab never displays Supabase-only contacts.
2. **Decoupled Domain Entities**:
   - `ContactDirectoryItem.Cloud` wraps canonical `Person` entities with multiple phone numbers and cross-device aliases.
   - `ContactDirectoryItem.Device` wraps `DeviceContact` loaded from Android `ContactsContract`.
3. **Isolated Search**: Cloud search targets names, company names, phone numbers, and cross-device aliases. Device search targets local address book names and phone numbers only.
4. **Permission Graceful Degradation**: If `READ_CONTACTS` is revoked or denied, the Device tab displays a clear explanation with an explicit **"Allow Contacts Access"** button rather than an empty list.
5. **Navigation & CRM Bridging**:
   - Clicking a Cloud contact navigates directly to `Nav3Key.Contacts.ContactDetails(personId)`.
   - Clicking a Device contact navigates to `Nav3Key.Contacts.DeviceContactDetails(androidContactId)`, highlighting its CRM match status (`Linked to CRM` vs `Not Linked`) with actions to open the canonical profile or create a CRM contact.

---

## 12. 🔔 CRM Custom Ringtone & Audio Policy Architecture

Callog implements an enterprise-grade custom ringtone and haptic feedback subsystem designed to give sales professionals immediate auditory and tactile awareness of caller importance, while overcoming notorious Android OEM pitfalls (such as **Samsung dual-ringing** and **Scoped Storage IPC permission denials**).

### The Real-World Android Dilemma
1. **Audio Collision / Dual-Ringing**: In Android Telecom, registering `<meta-data android:name="android.telecom.IN_CALL_SERVICE_RINGING" android:value="true" />` allows the app's `InCallService` to handle ringtones. However, OEM dialers (particularly Samsung InCallUI) often ring simultaneously via system telephony broadcasts. If an app plays audio via `MediaPlayer` while Samsung also rings, two ringtones play at once.
2. **Scoped Storage IPC Boundary**: Samsung InCallUI runs in a separate system UID process (`com.samsung.android.incallui`). Storing ringtones in private app files (`context.filesDir`) causes a `SecurityException: Permission Denial` when Samsung attempts to resolve `ContactsContract.Contacts.CUSTOM_RINGTONE`.

### Two-Pronged Hybrid Solution
Callog solves this via two coordinated strategies:

```text
                           Incoming Call Event
                                    │
                    Is caller in Device Contacts?
                                   / \
                             YES  /   \  NO
                                 /     \
                                ▼       ▼
     STRATEGY A (Native OEM Sync)       STRATEGY B (In-App Telecom)
     • In-app audio SUPPRESSED          • RingtonePolicy resolves URI
     • ContactsContract.CUSTOM_RINGTONE • Audio focus requested
       points to public MediaStore URI  • Lead-aware haptic pattern loops
     • Samsung rings natively           • In-app MediaPlayer plays tone
     • ZERO dual-ringing collision      • Suppresses if non-CRM unknown
```

1. **Strategy A (Native OEM Sync via MediaStore Export)**:
   - [`MediaStoreRingtoneExporter`](file:///D:/repo/app/src/main/java/com/example/callog/data/telecom/MediaStoreRingtoneExporter.kt) exports private `.audio` files to public `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` under `Ringtones/Callog/` with `IS_RINGTONE = 1`.
   - [`ContactRingtoneSyncManager`](file:///D:/repo/app/src/main/java/com/example/callog/data/provider/ContactRingtoneSyncManager.kt) writes this public URI into `ContactsContract.Contacts.CUSTOM_RINGTONE` during CRM sync.
   - When a call arrives, if `isContactAlreadyInDevice()` returns `true`, the app **suppresses in-app audio**, allowing Samsung/OEM dialers to ring natively without dual-ring collisions.

2. **Strategy B (Dynamic In-App Telecom Ringing)**:
   - For unsynced CRM leads, [`CallSessionManager`](file:///D:/repo/app/src/main/java/com/example/callog/domain/service/CallSessionManager.kt) performs a bounded 800ms CRM lookup.
   - If the caller is a CRM lead, [`RingtoneController`](file:///D:/repo/app/src/main/java/com/example/callog/core/telecom/RingtoneController.kt) requests audio focus (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), loops `MediaPlayer`, and initiates lead-aware haptics.
   - If the caller is an unknown non-CRM number, in-app audio is suppressed to let the system default ringer play alone.
   - Unsynced leads are asynchronously synced to device contacts in the background so future calls use Strategy A.

### 5-Tier Priority Hierarchy
Enforced by [`DefaultRingtonePolicy`](file:///D:/repo/app/src/main/java/com/example/callog/data/telecom/DefaultRingtonePolicy.kt):
1. **Person-Specific**: Direct contact override (`ringtone_person_<personId>`).
2. **CRM Priority**: Leads marked `URGENT` or `HIGH` (`ringtone_crm_priority`).
3. **Lead Status**: Explicit stage tones (`ringtone_lead_hot`, `ringtone_lead_warm`, `ringtone_lead_cold`, `ringtone_lead_new`).
4. **Customer / VIP**: Active customers identified by notes/feedback tag, `CUSTOMER` status, or company name (`ringtone_customer_type`).
5. **System Default**: Fallback to `RingtoneManager.TYPE_RINGTONE`.

### Lead-Aware Haptic Vibration Engine
- **HOT Lead**: Aggressive double-pulse (`longArrayOf(0, 250, 150, 250, 1000)`).
- **WARM Lead**: Standard 1-second cadence (`longArrayOf(0, 1000, 1000)`).
- **COLD Lead**: Subtle minimal chime pulse (`longArrayOf(0, 150, 2500)`).
- **Hardware Silence**: Pressing volume down or power triggers `InCallService.onSilenceRinger()` &rarr; `silenceRinger()`, immediately cutting audio and haptics without dropping the call.

> 📖 **Deep Technical Documentation**:
> - [Custom Ringtone Technical Architecture Specification](file:///D:/repo/documents/CUSTOM_RINGTONE_ARCHITECTURE.md)
> - [Custom Ringtone Developer & Integration Guide](file:///D:/repo/documents/CUSTOM_RINGTONE_GUIDE.md)

---

## 13. 🎙️ Enterprise Post-Call Audio Recording Pipeline

Callog / AllSet CRM incorporates a multi-stage, fault-tolerant post-call audio pipeline engineered to capture and synchronize both **in-app native recordings** and **external OEM call recordings (Samsung One UI, Xiaomi HyperOS/MIUI, Google Pixel, OnePlus)** with zero data loss, high-confidence heuristic correlation, formatted cloud storage naming, and immediate in-app audio playback.

### Pipeline Overview

```text
  Call Disconnect ──► Staggered 3-Pass Scans (+1.5s, +3.5s, +6.5s)
                  ──► MediaStore ContentObserver (1200ms debounce)
                  ──► Storage Scanning & Multi-OEM Regex Parsing
                  ──► Multi-Factor Heuristic Matcher (Phone 0.40, Time 0.30, Duration 0.20, Order 0.10)
                  ──► Room DB Persistence & CallEntity Linking
                  ──► WorkManager Background Upload (Network Connected)
                  ──► Formatted Cloud Storage: call_{id}_{name}_{number}.ext
                  ──► Inline Play/Pause Audio Controls on Call Cards & Vault
```

### The 6 Core Stages
1. **Multi-Channel Disconnect Triggers**:
   - **Staggered 3-Pass Telecom Scans** ([`CallSessionManager.kt`](file:///D:/repo/app/src/main/java/com/example/callog/domain/service/CallSessionManager.kt#L1100)): Fires passes at $+1.5\text{s}$, $+3.5\text{s}$, and $+6.5\text{s}$ to capture asynchronous OEM audio flushes.
   - **MediaStore ContentObserver** ([`RecordingMediaObserver.kt`](file:///D:/repo/app/src/main/java/com/example/callog/data/provider/RecordingMediaObserver.kt)): Real-time debounced listener for external recorder disk flushes.
   - **Telephony IDLE Fallback** ([`CallReceiver.kt`](file:///D:/repo/app/src/main/java/com/example/callog/data/receiver/CallReceiver.kt)): BroadcastReceiver worker fallback.
   - **In-App Recorder Finalizer** ([`AndroidCallRecordingController.kt`](file:///D:/repo/app/src/main/java/com/example/callog/data/telecom/AndroidCallRecordingController.kt)): Enforces $\ge 800\text{ms}$ duration before `MediaRecorder.stop()` to eliminate `-1007` hardware stop crashes.
2. **Multi-OEM Storage Scanning & Parsing** ([`RecordingScanner.kt`](file:///D:/repo/app/src/main/java/com/example/callog/data/provider/RecordingScanner.kt) & [`RecordingParser.kt`](file:///D:/repo/app/src/main/java/com/example/callog/data/provider/RecordingParser.kt)):
   - Scans `/Recordings/Callog/`, `/Recordings/Call/` (Samsung), `/MIUI/sound_recorder/call_rec/` (Xiaomi), `/Recordings/Call Recordings/` (OnePlus), and MediaStore.
   - Regex parser chain extracts normalized phone, contact name, timestamp, and duration.
3. **Multi-Factor Heuristic Correlation** ([`RecordingCorrelationMatcher.kt`](file:///D:/repo/app/src/main/java/com/example/callog/domain/service/RecordingCorrelationMatcher.kt)):
   - Weighted scoring: Phone Match ($+0.40$), Disconnect Time Proximity ($+0.30$), Duration Tolerance ($+0.20$), and Temporal Order ($+0.10$).
   - Score $\ge 0.70$ results in automatic linking (`MATCHED`). Ambiguous scores are routed to the review queue.
4. **Local Database Linking**:
   - Links Room `recordings` entry to `calls_research` (`CallEntity.recordingPath`), preserving the original local path for offline-first durability.
5. **Formatted WorkManager Cloud Storage Upload** ([`UploadRecordingWorker.kt`](file:///D:/repo/app/src/main/java/com/example/callog/data/worker/UploadRecordingWorker.kt) & [`UploadServiceImpl.kt`](file:///D:/repo/app/src/main/java/com/example/callog/data/service/UploadServiceImpl.kt)):
   - Formats remote object key with caller name and contact number:
     ```
     users/{normalizedDevicePhone}/recordings/{year}/{month}/{day}/call_{callId}_{cleanCallerName}_{cleanNumber}.{extension}
     ```
   - Sanitizes special characters and slashes to prevent Cloud Storage URL encoding breakage.
   - Streams audio file to Firebase Cloud Storage, updates `recordingUrl` in Firestore/Room, and handles retries with exponential backoff.
6. **In-App Playback & Friction-Free UX** ([`CommonComponents.kt`](file:///D:/repo/app/src/main/java/com/example/callog/presentation/components/CommonComponents.kt) & [`RecordingManagerScreen.kt`](file:///D:/repo/app/src/main/java/com/example/callog/presentation/screens/recordings/RecordingManagerScreen.kt)):
   - **Inline Play/Pause on `CallCard`**: Users can tap Play/Pause directly on call cards in the Call Logs screen and Dashboard without opening sub-screens.
   - **Inline Play/Pause in Recordings Vault**: `RecordingChildItem` supports one-tap audio preview.
   - **Active Stream State**: Starting any recording automatically pauses previously active playback and updates the visual playing indicator.
   - **Full Scrubbing in `CallDetailsScreen`**: Includes waveform scrubbing, playback speed toggles (1.0x, 1.5x, 2.0x), and export/sharing.

> 📖 **Deep Technical Documentation**:
> - [Post-Call Audio Recording Architecture Specification](file:///D:/repo/documents/POST_CALL_RECORDING_ARCHITECTURE.md)
> - [Post-Call Audio Recording Developer Guide](file:///D:/repo/documents/POST_CALL_RECORDING_GUIDE.md)

---

## ⚙️ Setup & Configuration

### 1. Permissions Required
The app requires permissions to perform system reads and storage lookups declared in `AndroidManifest.xml`:
* `READ_CALL_LOG` - Access call history.
* `READ_CONTACTS` - Match caller IDs with contact names.
* `READ_PHONE_STATE` - Monitor ongoing call state.
* `POST_NOTIFICATIONS` - Post foreground service and sync notifications (Android 13+).
* `READ_EXTERNAL_STORAGE` / `READ_MEDIA_AUDIO` - Access audio recordings.

### 2. Remote Configuration (Firebase & Supabase)

The app supports **two environments**: `DEVELOPMENT` and `PRODUCTION`. Credentials are managed in two places:

#### 2a. Supabase — `app/src/main/java/com/example/callog/core/config/SupabaseDefaults.kt`

```kotlin
object SupabaseDefaults {
    const val URL = "https://nmhgdhehsfcootlqwumw.supabase.co"
    const val ANON_KEY = "<your-anon-key>"
}
```

> ⚠️ **Centralized Configuration**: All Supabase operations across the app use `SupabaseDefaults.URL` and `SupabaseDefaults.ANON_KEY` provided as a singleton via Hilt (`NetworkModule` / `SupabaseService`).

#### 2b. Firebase — `app/google-services.json`

This file is **git-ignored** and must be added manually. Place your Firebase project's `google-services.json` in `app/`.

- **DEV**: Use the `allset-491218` project config
- **PROD**: Use the `allset-244ab` project config (or swap before release)

The app dynamically switches Firebase projects at runtime via `EnvironmentConfigManager`. Firestore and Storage automatically use the active environment's credentials — no rebuild required.

#### 2c. Firebase Fallback Defaults — `EnvironmentConfigManager.kt`

If no runtime override is set, the app falls back to hardcoded defaults in:
`app/src/main/java/com/example/callog/core/config/EnvironmentConfigManager.kt`

Fill in `projectId`, `apiKey`, `appId`, `storageBucket`, and `gcmSenderId` for both `DEVELOPMENT` and `PRODUCTION` blocks.

#### 2d. Switching Environments at Runtime

No code change or rebuild needed — switch from within the app:
1. Open **Settings → Developer / Environment**
2. Select **DEVELOPMENT** or **PRODUCTION**
3. Firebase clients reinitialize automatically while Supabase remains anchored to the centralized project.

---

### 3. Security & .gitignore

The following sensitive files are **git-ignored** and must never be committed:

| File | Purpose |
|---|---|
| `app/google-services.json` | Firebase project configuration |
| `*.jks` / `*.keystore` | Android signing keystores |
| `key.properties` / `keystore.properties` | Signing credential references |
| `secrets.properties` | Any local secret overrides |
| `service-account*.json` | Firebase Admin / GCP service accounts |
| `.env` / `.env.*` | Environment variable files |

Always keep a **secure private backup** of your `google-services.json` files (e.g., in a private vault or password manager).

---

## 🛠️ Build & Installation

### Gradle CLI Quickstart

1. **Build the Debug APK**:
   ```bash
   ./gradlew assembleDebug
   ```
2. **Run All Unit Tests**:
   ```bash
   ./gradlew testDevDebugUnitTest
   ```
3. **Install on a Connected Device**:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
4. **Test Deep Links on Device**:
   ```bash
   adb shell am start -W -a android.intent.action.VIEW -d "allset://logs" com.example.callog
   adb shell am start -W -a android.intent.action.VIEW -d "allset://contact/P001" com.example.callog
   ```
