package com.example.callog.config

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.data.remote.FirestoreService
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Verification tests for Firebase static configuration:
 * - Strictly relies on the single `app/google-services.json` and `gs://allset-244ab.firebasestorage.app`
 * - No dynamic flavor `google-services.json` files exist (`src/dev`, `src/prod`)
 * - No dynamic `FirebaseConfig` or `EnvironmentConfigManager` classes exist
 * - `FirestoreService` has only a `@ApplicationContext Context` constructor and no dynamic app/config methods
 * - `FirestoreService` device metadata preferences use `SupabaseDefaults` constants exclusively
 */
class FirebaseConfigTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var fakeContext: Context

    class FakeSharedPreferences : SharedPreferences {
        val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = null
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor(this)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        class FakeEditor(private val prefs: FakeSharedPreferences) : SharedPreferences.Editor {
            private val temp = mutableMapOf<String, Any?>()
            private val toRemove = mutableSetOf<String>()

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) {
                    temp[key] = value
                    toRemove.remove(key)
                }
                return this
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = this
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = this
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = this
            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) {
                    toRemove.add(key)
                    temp.remove(key)
                }
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                temp.clear()
                toRemove.addAll(prefs.map.keys)
                return this
            }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                toRemove.forEach { prefs.map.remove(it) }
                prefs.map.putAll(temp)
            }
        }
    }

    @Before
    fun setup() {
        fakePrefs = FakeSharedPreferences()
        fakeContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = fakePrefs
        }
    }

    @Test
    fun testCentralizedFirebaseAndStorage_matchesAllset244ab() {
        assertEquals("allset-244ab.firebasestorage.app", SupabaseDefaults.STORAGE_BUCKET)
        assertEquals("gs://allset-244ab.firebasestorage.app", SupabaseDefaults.STORAGE_BUCKET_URL)
        assertEquals("recordings", SupabaseDefaults.STORAGE_FOLDER_RECORDINGS)
        assertEquals("call-logs", SupabaseDefaults.FIRESTORE_DATABASE_ID)
    }

    @Test
    fun testGoogleServicesJson_containsCallogClientAndStorageBucket() {
        val candidateFiles = listOf(
            File("google-services.json"),
            File("app/google-services.json")
        )
        val targetFile = candidateFiles.firstOrNull { it.exists() }
        assertNotNull("Single app/google-services.json file must exist", targetFile)

        val content = targetFile!!.readText()
        val json = Json.parseToJsonElement(content).jsonObject

        val projectInfo = json["project_info"]!!.jsonObject
        val storageBucket = projectInfo["storage_bucket"]!!.jsonPrimitive.content
        assertEquals(SupabaseDefaults.STORAGE_BUCKET, storageBucket)

        val clients = json["client"]!!.jsonArray
        var callogClientFound = false
        for (i in 0 until clients.size) {
            val client = clients[i].jsonObject
            val clientInfo = client["client_info"]!!.jsonObject
            val androidClientInfo = clientInfo["android_client_info"]!!.jsonObject
            if (androidClientInfo["package_name"]!!.jsonPrimitive.content == "com.example.callog") {
                callogClientFound = true
            }
        }
        assertTrue("Client with package com.example.callog must exist in google-services.json", callogClientFound)
    }

    @Test
    fun single_google_services_json_exists_in_app_root_and_flavor_overrides_are_removed() {
        val projectDir = File(System.getProperty("user.dir") ?: ".")
        val appRoot = if (projectDir.name == "app") projectDir else File(projectDir, "app")

        val mainGoogleServices = File(appRoot, "google-services.json")
        val devGoogleServices = File(appRoot, "src/dev/google-services.json")
        val prodGoogleServices = File(appRoot, "src/prod/google-services.json")

        assertTrue("Single app/google-services.json must exist", mainGoogleServices.exists())
        assertFalse("Flavor src/dev/google-services.json must not exist", devGoogleServices.exists())
        assertFalse("Flavor src/prod/google-services.json must not exist", prodGoogleServices.exists())
    }

    @Test
    fun firestoreService_constructor_only_depends_on_Context_and_has_no_dynamic_FirebaseConfig_methods() {
        val constructors = FirestoreService::class.java.constructors
        assertEquals(1, constructors.size)
        assertEquals(1, constructors[0].parameterCount)
        assertEquals(Context::class.java, constructors[0].parameterTypes[0])

        val methodNames = FirestoreService::class.java.declaredMethods.map { it.name }
        assertFalse("getSavedConfig must be removed", methodNames.contains("getSavedConfig"))
        assertFalse("saveConfig must be removed", methodNames.contains("saveConfig"))
        assertFalse("getFirebaseConfig must be removed", methodNames.contains("getFirebaseConfig"))
        assertFalse("getOrInitCustomApp must be removed", methodNames.contains("getOrInitCustomApp"))
        assertFalse("clearCustomApp must be removed", methodNames.contains("clearCustomApp"))
    }

    @Test
    fun firestoreService_reads_and_writes_device_config_using_SupabaseDefaults_preference_constants() {
        val service = FirestoreService(fakeContext)

        fakePrefs.map[SupabaseDefaults.PREF_KEY_DEVICE_PHONE] = "+919876543210"
        fakePrefs.map[SupabaseDefaults.PREF_KEY_DEVICE_OWNER] = "Agent 1"
        fakePrefs.map[SupabaseDefaults.PREF_KEY_CUSTOM_RECORDING_PATH] = "/storage/emulated/0/Recordings"

        assertEquals("+919876543210", service.getDevicePhoneNumber())
        assertEquals("Agent 1", service.getDeviceOwnerName())
        assertEquals("/storage/emulated/0/Recordings", service.getCustomRecordingPath())

        service.saveDevicePhoneNumber("+911234567890")
        assertEquals("+911234567890", fakePrefs.map[SupabaseDefaults.PREF_KEY_DEVICE_PHONE])

        service.saveDeviceOwnerName("Agent 2")
        assertEquals("Agent 2", fakePrefs.map[SupabaseDefaults.PREF_KEY_DEVICE_OWNER])

        service.saveCustomRecordingPath("/custom/path")
        assertEquals("/custom/path", fakePrefs.map[SupabaseDefaults.PREF_KEY_CUSTOM_RECORDING_PATH])
    }

    @Test
    fun dynamic_FirebaseConfig_and_preset_classes_are_completely_removed_from_classpath() {
        val removedClasses = listOf(
            "com.example.callog.domain.model.FirebaseConfig",
            "com.example.callog.domain.model.AppEnvironment",
            "com.example.callog.core.config.EnvironmentConfigManager",
            "com.example.callog.domain.model.preset.AppPreset",
            "com.example.callog.domain.provider.ActivePresetProvider",
            "com.example.callog.domain.repository.PresetRepository",
            "com.example.callog.presentation.viewmodel.PresetViewModel",
            "com.example.callog.presentation.screens.developer.EnvironmentPresetScreen"
        )

        for (className in removedClasses) {
            try {
                Class.forName(className)
                fail("Class $className should have been deleted, but was found on classpath")
            } catch (_: ClassNotFoundException) {
                // Expected
            }
        }
    }

    @Test
    fun firebaseAnalytics_and_measurement_classes_are_not_on_classpath() {
        val forbiddenClasses = listOf(
            "com.google.firebase.analytics.FirebaseAnalytics",
            "com.google.android.gms.measurement.AppMeasurementService",
            "com.google.android.gms.measurement.AppMeasurementReceiver"
        )

        for (className in forbiddenClasses) {
            try {
                Class.forName(className)
                fail("Analytics class $className should not be bundled in the app")
            } catch (_: ClassNotFoundException) {
                // Expected
            }
        }
    }
}
