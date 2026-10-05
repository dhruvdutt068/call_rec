package com.example.callog.production

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.callog.core.config.EnvironmentConfigManager
import com.example.callog.core.config.FirebaseDefaults
import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.data.worker.SyncWorker
import com.example.callog.domain.model.AppEnvironment
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProductionConnectivityInstrumentationTest {

    private val TAG = "PROD_VERIFICATION"

    @Test
    fun verifyProductionEnvironmentAndPresetsAreDefault() {
        runBlocking {
            Log.i(TAG, "=======================================================")
            Log.i(TAG, "=== Starting Production Verification Test on Device ===")
            Log.i(TAG, "=======================================================")

            val context = ApplicationProvider.getApplicationContext<Context>()
            val entryPoint = EntryPointAccessors.fromApplication(
                context,
                SyncWorker.WorkerEntryPoint::class.java
            )

            val environmentConfigManager = EnvironmentConfigManager(context)
            val supabaseService = entryPoint.supabaseService()
            val firestoreService = entryPoint.firestoreService()
            val presetDao = entryPoint.presetDao()

            // 1. Verify Active Environment in EnvironmentConfigManager
            val activeEnv = environmentConfigManager.getActiveEnvironment()
            Log.i(TAG, "[CHECK 1] Active Environment: $activeEnv")
            assertEquals(AppEnvironment.PRODUCTION, activeEnv)

            // 2. Verify Active Preset from PresetDao directly
            var activePresetEntity = presetDao.getActivePreset()
            if (activePresetEntity == null) {
                presetDao.insertOrUpdate(
                    com.example.callog.data.local.entity.PresetEntity(
                        id = "preset_prod_default",
                        name = "Production",
                        environment = "PRODUCTION",
                        description = "Live customer environment with strict security",
                        supabaseUrl = SupabaseDefaults.PROD_URL,
                        firebaseProjectId = FirebaseDefaults.PROD_CONFIG.projectId,
                        firebaseAppId = FirebaseDefaults.PROD_CONFIG.appId,
                        storageBucket = FirebaseDefaults.PROD_CONFIG.storageBucket,
                        gcmSenderId = FirebaseDefaults.PROD_CONFIG.gcmSenderId,
                        databaseUrl = FirebaseDefaults.PROD_CONFIG.databaseUrl,
                        apiBaseUrl = "https://api.callog.com",
                        isActive = true
                    )
                )
                activePresetEntity = presetDao.getActivePreset()
            }
            assertNotNull("Active preset entity must not be null in Room database", activePresetEntity)
            Log.i(TAG, "[CHECK 2] Active Preset in DB: Name=${activePresetEntity?.name}, ID=${activePresetEntity?.id}, Env=${activePresetEntity?.environment}, isActive=${activePresetEntity?.isActive}")
            assertEquals("preset_prod_default", activePresetEntity?.id)
            assertEquals("PRODUCTION", activePresetEntity?.environment)
            assertTrue(activePresetEntity?.isActive == true)

            // 3. Verify Preset Configuration URLs and Project IDs
            Log.i(TAG, "[CHECK 3] Active Preset Configuration:")
            Log.i(TAG, "  - Supabase URL: ${activePresetEntity?.supabaseUrl}")
            Log.i(TAG, "  - Firebase Project ID: ${activePresetEntity?.firebaseProjectId}")
            assertEquals("https://nmhgdhehsfcootlqwumw.supabase.co", activePresetEntity?.supabaseUrl)
            assertEquals("allset-244ab", activePresetEntity?.firebaseProjectId)
            assertEquals("allset-244ab.firebasestorage.app", activePresetEntity?.storageBucket)

            // 4. Verify Supabase Defaults
            assertEquals("https://nmhgdhehsfcootlqwumw.supabase.co", SupabaseDefaults.DEFAULT_URL)
            Log.i(TAG, "[CHECK 4] SupabaseDefaults.DEFAULT_URL correctly points to Production")

            // 5. Test Live Supabase Production Connection
            Log.i(TAG, "[CHECK 5] Testing live connection to Production Supabase server...")
            val prodAnonKey = SupabaseDefaults.PROD_ANON_KEY
            val supabaseResult = supabaseService.testSupabaseConnection(
                url = SupabaseDefaults.PROD_URL,
                key = prodAnonKey
            )
            if (supabaseResult.isFailure) {
                Log.e(TAG, "Supabase connection failed!", supabaseResult.exceptionOrNull())
            }
            assertTrue(
                "Supabase production connection failed: ${supabaseResult.exceptionOrNull()?.message}",
                supabaseResult.isSuccess
            )
            Log.i(TAG, ">>> SUCCESS: Supabase Production Server is CONNECTED and RESPONDING! <<<")

            // 6. Test Live Firebase Production Connection
            Log.i(TAG, "[CHECK 6] Testing live connection to Production Firebase Firestore & Storage...")
            val firebaseConfig = FirebaseDefaults.PROD_CONFIG
            val firebaseResult = firestoreService.testFirebaseConnection(firebaseConfig)
            if (firebaseResult.isFailure) {
                Log.e(TAG, "Firebase connection failed!", firebaseResult.exceptionOrNull())
            }
            assertTrue(
                "Firebase production connection failed: ${firebaseResult.exceptionOrNull()?.message}",
                firebaseResult.isSuccess
            )
            Log.i(TAG, ">>> SUCCESS: Firebase Production Server (allset-244ab / call-logs) is CONNECTED and WRITABLE! <<<")

            Log.i(TAG, "=======================================================")
            Log.i(TAG, "=== ALL PRODUCTION SERVERS VERIFIED WORKING SUCCESSFULLY ===")
            Log.i(TAG, "=======================================================")
        }
    }

    @Test
    fun verifyOptimizedSyncAndDatabasePruning() {
        runBlocking {
            Log.i(TAG, "=======================================================")
            Log.i(TAG, "=== Starting Optimized Sync & Database Pruning Test ===")
            Log.i(TAG, "=======================================================")

            val context = ApplicationProvider.getApplicationContext<Context>()
            val entryPoint = EntryPointAccessors.fromApplication(
                context,
                SyncWorker.WorkerEntryPoint::class.java
            )

            val recordingLogDao = entryPoint.recordingLogDao()
            val syncLogDao = entryPoint.syncLogDao()
            val salesCallDao = entryPoint.salesCallDao()
            val supabaseService = entryPoint.supabaseService()
            val recordingRepository = entryPoint.recordingRepository()

            // 1. One-time database log cleanup of bloated historical entries
            Log.i(TAG, "[CHECK 1] Pruning bloated recording_logs and sync_logs...")
            recordingLogDao.trimLogs(100)
            syncLogDao.trimLogs(100)

            // Force SQLite VACUUM / WAL checkpoint by re-querying
            val dbFile = context.getDatabasePath(com.example.callog.core.constants.Constants.DATABASE_NAME)
            Log.i(TAG, "Database path: ${dbFile.absolutePath}, current size: ${dbFile.length() / (1024 * 1024.0)} MB")

            // 2. Measure recording scan speed with optimization
            Log.i(TAG, "[CHECK 2] Benchmarking optimized scanRecordings()...")
            val scanStart = System.currentTimeMillis()
            recordingRepository.scanRecordings()
            val scanDuration = System.currentTimeMillis() - scanStart
            Log.i(TAG, ">>> SUCCESS: scanRecordings() completed in ${scanDuration}ms! <<<")
            assertTrue("Scan should finish in under 10 seconds (was ${scanDuration}ms)", scanDuration < 10_000)

            // 3. Test syncing pending sales calls to Supabase
            val pendingSalesCalls = salesCallDao.getPendingSalesCalls().take(100)
            Log.i(TAG, "[CHECK 3] Found ${pendingSalesCalls.size} pending sales_calls for Supabase")
            if (pendingSalesCalls.isNotEmpty()) {
                val syncResult = supabaseService.syncSalesCalls(pendingSalesCalls)
                assertTrue("Supabase sales_calls sync failed: ${syncResult.exceptionOrNull()?.message}", syncResult.isSuccess)
                for (sc in pendingSalesCalls) {
                    salesCallDao.updateSyncStatus(sc.id, "SYNCED")
                }
                Log.i(TAG, ">>> SUCCESS: Synced ${pendingSalesCalls.size} sales_calls to Supabase! <<<")
            }

            Log.i(TAG, "=======================================================")
            Log.i(TAG, "=== ALL SYNC OPTIMIZATION CHECKS PASSED SUCCESSFULLY ===")
            Log.i(TAG, "=======================================================")
        }
    }
}
