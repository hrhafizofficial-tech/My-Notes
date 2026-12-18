package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.CryptoManager
import com.example.security.KeyEnvelope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "investigation_pro_prefs")

enum class ThemePreset(val labelEn: String, val labelBn: String, val primaryHex: Long) {
    OCEAN_BLUE("Ocean Blue", "ওশান ব্লু", 0xFF1B52C6),
    EMERALD_GREEN("Emerald Green", "এমেরাল্ড গ্রিন", 0xFF0E7C5B),
    SUNSET_ORANGE("Sunset Orange", "সানসেট অরেঞ্জ", 0xFFD95B16),
    ROYAL_PURPLE("Royal Purple", "রয়্যাল পার্পল", 0xFF6B3FA0),
    MIDNIGHT_NAVY("Midnight Navy", "মিডনাইট নেভি", 0xFF142B4F),
    TEAL("Teal", "টিল", 0xFF00796B),
    ROSE_PINK("Rose Pink", "রোজ পিংক", 0xFFC2185B),
    MINT_GREEN("Mint Green", "মিন্ট গ্রিন", 0xFF2E8B57),
    CUSTOM("Custom", "কাস্টম", 0xFF1B52C6)
}

enum class AppearanceMode { SYSTEM, LIGHT, DARK }
enum class CategoryIconStyle { FILLED, OUTLINED, TONAL }
enum class AppLanguage { BN, EN }
enum class TaskViewMode { CARD, GRID, LIST, BOARD }
enum class CategoryViewMode { GRID_3, GRID_2, LIST, COMPACT }

data class UserPreferencesState(
    val themePreset: ThemePreset = ThemePreset.OCEAN_BLUE,
    val customColorHex: Long = 0xFF1B52C6,
    val appearanceMode: AppearanceMode = AppearanceMode.SYSTEM,
    val iconStyle: CategoryIconStyle = CategoryIconStyle.FILLED,
    val language: AppLanguage = AppLanguage.BN,
    val taskViewMode: TaskViewMode = TaskViewMode.CARD,
    val categoryViewMode: CategoryViewMode = CategoryViewMode.GRID_3,
    val headingOnlyContainers: Set<String> = emptySet(),
    val syncTextOnMobileData: Boolean = true,
    val uploadFilesOnMobileData: Boolean = false,
    val wifiPreferred: Boolean = true,
    val largeFileThresholdBytes: Long = 1_073_741_824L,
    val backupIntervalDays: Int = 3,
    val backupEncryptionEnabled: Boolean = true,
    val lastBackupAt: Long = 0L,
    val notificationsEnabled: Boolean = true,
    val openExternalAlwaysForPdfAndImages: Boolean = false,
    val pinEnabled: Boolean = false,
    val lockTimeoutSeconds: Int = 60,
    val failedPinAttempts: Int = 0,
    val lockoutUntilMs: Long = 0L,
    val googleEmail: String? = null,
    val googleName: String? = null,
    val driveConsentGranted: Boolean = false,
    val driveRootFolderId: String? = null,
    val driveKbFolderId: String? = null,
    val driveTasksFolderId: String? = null,
    val driveFilesFolderId: String? = null,
    val driveNotesFolderId: String? = null,
    val driveBackupFolderId: String? = null,
    val driveSharedDataFolderId: String? = null,
    val driveManifestsFolderId: String? = null,
    val driveChangeLogsFolderId: String? = null,
    val driveEncryptedBackupsFolderId: String? = null,
    val lastChangesPageToken: String? = null,
    val lastSyncAt: Long = 0L,
    val apiCallsToday: Int = 0,
    val driveStorageUsedBytes: Long = 0L,
    val driveStorageLimitBytes: Long = 15L * 1024L * 1024L * 1024L,
    val activeKeyVersion: Int = 0,
    val hasRecoveryPassphrase: Boolean = false,
    val deviceId: String = ""
)

class AppPreferences(
    private val context: Context,
    private val cryptoManager: CryptoManager
) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val CUSTOM_COLOR = longPreferencesKey("custom_color")
        val APPEARANCE_MODE = stringPreferencesKey("appearance_mode")
        val ICON_STYLE = stringPreferencesKey("icon_style")
        val LANGUAGE = stringPreferencesKey("language")
        val TASK_VIEW_MODE = stringPreferencesKey("task_view_mode")
        val CATEGORY_VIEW_MODE = stringPreferencesKey("category_view_mode")
        val HEADING_ONLY_CONTAINERS = stringPreferencesKey("heading_only_containers")
        val SYNC_TEXT_MOBILE = booleanPreferencesKey("sync_text_mobile")
        val UPLOAD_FILES_MOBILE = booleanPreferencesKey("upload_files_mobile")
        val WIFI_PREFERRED = booleanPreferencesKey("wifi_preferred")
        val LARGE_FILE_THRESHOLD = longPreferencesKey("large_file_threshold")
        val BACKUP_INTERVAL_DAYS = intPreferencesKey("backup_interval_days")
        val BACKUP_ENCRYPTION = booleanPreferencesKey("backup_encryption")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val EXTERNAL_PDF_IMAGE = booleanPreferencesKey("external_pdf_image")
        val PIN_ENABLED = booleanPreferencesKey("pin_enabled")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val LOCK_TIMEOUT_SEC = intPreferencesKey("lock_timeout_sec")
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val LOCKOUT_UNTIL_MS = longPreferencesKey("lockout_until_ms")
        val GOOGLE_EMAIL = stringPreferencesKey("google_email")
        val GOOGLE_NAME = stringPreferencesKey("google_name")
        val ENCRYPTED_ACCESS_TOKEN = stringPreferencesKey("encrypted_access_token")
        val DRIVE_CONSENT = booleanPreferencesKey("drive_consent")
        val DRIVE_ROOT_ID = stringPreferencesKey("drive_root_id")
        val DRIVE_KB_ID = stringPreferencesKey("drive_kb_id")
        val DRIVE_TASKS_ID = stringPreferencesKey("drive_tasks_id")
        val DRIVE_FILES_ID = stringPreferencesKey("drive_files_id")
        val DRIVE_NOTES_ID = stringPreferencesKey("drive_notes_id")
        val DRIVE_BACKUP_ID = stringPreferencesKey("drive_backup_id")
        val DRIVE_SHARED_ID = stringPreferencesKey("drive_shared_id")
        val DRIVE_MANIFESTS_ID = stringPreferencesKey("drive_manifests_id")
        val DRIVE_CHANGELOGS_ID = stringPreferencesKey("drive_changelogs_id")
        val DRIVE_ENC_BACKUPS_ID = stringPreferencesKey("drive_enc_backups_id")
        val CHANGES_PAGE_TOKEN = stringPreferencesKey("changes_page_token")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        val API_CALLS_TODAY = intPreferencesKey("api_calls_today")
        val API_CALLS_DAY_KEY = stringPreferencesKey("api_calls_day_key")
        val STORAGE_USED = longPreferencesKey("storage_used")
        val STORAGE_LIMIT = longPreferencesKey("storage_limit")
        val WRAPPED_LOCAL_DEK = stringPreferencesKey("wrapped_local_dek")
        val KEY_RING_JSON = stringPreferencesKey("key_ring_json")
        val ACTIVE_KEY_VERSION = intPreferencesKey("active_key_version")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val SETTINGS_UPDATED_AT = longPreferencesKey("settings_updated_at")
    }

    val stateFlow: Flow<UserPreferencesState> = context.dataStore.data.map { prefs ->
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val storedDay = prefs[Keys.API_CALLS_DAY_KEY] ?: dayKey
        val apiCalls = if (storedDay == dayKey) (prefs[Keys.API_CALLS_TODAY] ?: 0) else 0
        val keyRing = prefs[Keys.KEY_RING_JSON]
        UserPreferencesState(
            themePreset = runCatching { ThemePreset.valueOf(prefs[Keys.THEME_PRESET] ?: "OCEAN_BLUE") }
                .getOrDefault(ThemePreset.OCEAN_BLUE),
            customColorHex = prefs[Keys.CUSTOM_COLOR] ?: ThemePreset.OCEAN_BLUE.primaryHex,
            appearanceMode = runCatching { AppearanceMode.valueOf(prefs[Keys.APPEARANCE_MODE] ?: "SYSTEM") }
                .getOrDefault(AppearanceMode.SYSTEM),
            iconStyle = runCatching { CategoryIconStyle.valueOf(prefs[Keys.ICON_STYLE] ?: "FILLED") }
                .getOrDefault(CategoryIconStyle.FILLED),
            language = runCatching { AppLanguage.valueOf(prefs[Keys.LANGUAGE] ?: "BN") }
                .getOrDefault(AppLanguage.BN),
            taskViewMode = runCatching { TaskViewMode.valueOf(prefs[Keys.TASK_VIEW_MODE] ?: "CARD") }
                .getOrDefault(TaskViewMode.CARD),
            categoryViewMode = runCatching { CategoryViewMode.valueOf(prefs[Keys.CATEGORY_VIEW_MODE] ?: "GRID_3") }
                .getOrDefault(CategoryViewMode.GRID_3),
            headingOnlyContainers = prefs[Keys.HEADING_ONLY_CONTAINERS]
                ?.let { raw -> runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet()) }
                ?: emptySet(),
            syncTextOnMobileData = prefs[Keys.SYNC_TEXT_MOBILE] ?: true,
            uploadFilesOnMobileData = prefs[Keys.UPLOAD_FILES_MOBILE] ?: false,
            wifiPreferred = prefs[Keys.WIFI_PREFERRED] ?: true,
            largeFileThresholdBytes = prefs[Keys.LARGE_FILE_THRESHOLD] ?: 1_073_741_824L,
            backupIntervalDays = prefs[Keys.BACKUP_INTERVAL_DAYS] ?: 3,
            backupEncryptionEnabled = prefs[Keys.BACKUP_ENCRYPTION] ?: true,
            lastBackupAt = prefs[Keys.LAST_BACKUP_AT] ?: 0L,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            openExternalAlwaysForPdfAndImages = prefs[Keys.EXTERNAL_PDF_IMAGE] ?: false,
            pinEnabled = prefs[Keys.PIN_ENABLED] ?: false,
            lockTimeoutSeconds = prefs[Keys.LOCK_TIMEOUT_SEC] ?: 60,
            failedPinAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0,
            lockoutUntilMs = prefs[Keys.LOCKOUT_UNTIL_MS] ?: 0L,
            googleEmail = prefs[Keys.GOOGLE_EMAIL],
            googleName = prefs[Keys.GOOGLE_NAME],
            driveConsentGranted = prefs[Keys.DRIVE_CONSENT] ?: false,
            driveRootFolderId = prefs[Keys.DRIVE_ROOT_ID],
            driveKbFolderId = prefs[Keys.DRIVE_KB_ID],
            driveTasksFolderId = prefs[Keys.DRIVE_TASKS_ID],
            driveFilesFolderId = prefs[Keys.DRIVE_FILES_ID],
            driveNotesFolderId = prefs[Keys.DRIVE_NOTES_ID],
            driveBackupFolderId = prefs[Keys.DRIVE_BACKUP_ID],
            driveSharedDataFolderId = prefs[Keys.DRIVE_SHARED_ID],
            driveManifestsFolderId = prefs[Keys.DRIVE_MANIFESTS_ID],
            driveChangeLogsFolderId = prefs[Keys.DRIVE_CHANGELOGS_ID],
            driveEncryptedBackupsFolderId = prefs[Keys.DRIVE_ENC_BACKUPS_ID],
            lastChangesPageToken = prefs[Keys.CHANGES_PAGE_TOKEN],
            lastSyncAt = prefs[Keys.LAST_SYNC_AT] ?: 0L,
            apiCallsToday = apiCalls,
            driveStorageUsedBytes = prefs[Keys.STORAGE_USED] ?: 0L,
            driveStorageLimitBytes = prefs[Keys.STORAGE_LIMIT] ?: (15L * 1024L * 1024L * 1024L),
            activeKeyVersion = prefs[Keys.ACTIVE_KEY_VERSION] ?: 0,
            hasRecoveryPassphrase = !keyRing.isNullOrBlank(),
            deviceId = prefs[Keys.DEVICE_ID] ?: ""
        )
    }

    suspend fun ensureDeviceId(): String {
        val current = context.dataStore.data.first()[Keys.DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val created = "android-" + UUID.randomUUID().toString()
        context.dataStore.edit { it[Keys.DEVICE_ID] = created }
        return created
    }

    suspend fun updateTheme(preset: ThemePreset, customHex: Long, mode: AppearanceMode) {
        context.dataStore.edit {
            it[Keys.THEME_PRESET] = preset.name
            it[Keys.CUSTOM_COLOR] = customHex
            it[Keys.APPEARANCE_MODE] = mode.name
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun updateLanguage(language: AppLanguage) {
        context.dataStore.edit {
            it[Keys.LANGUAGE] = language.name
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun updateIconStyle(style: CategoryIconStyle) {
        context.dataStore.edit {
            it[Keys.ICON_STYLE] = style.name
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun updateTaskViewMode(mode: TaskViewMode) {
        context.dataStore.edit { it[Keys.TASK_VIEW_MODE] = mode.name }
    }

    suspend fun updateCategoryViewMode(mode: CategoryViewMode) {
        context.dataStore.edit { it[Keys.CATEGORY_VIEW_MODE] = mode.name }
    }

    suspend fun setContainerHeadingOnly(containerKey: String, headingOnly: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.HEADING_ONLY_CONTAINERS]
                ?.let { raw -> runCatching { json.decodeFromString<List<String>>(raw).toMutableSet() }.getOrDefault(mutableSetOf()) }
                ?: mutableSetOf()
            if (headingOnly) current.add(containerKey) else current.remove(containerKey)
            prefs[Keys.HEADING_ONLY_CONTAINERS] = json.encodeToString(current.toList())
        }
    }

    suspend fun updateSyncPreferences(
        syncTextMobile: Boolean,
        uploadFilesMobile: Boolean,
        wifiPreferred: Boolean,
        largeFileThresholdBytes: Long
    ) {
        context.dataStore.edit {
            it[Keys.SYNC_TEXT_MOBILE] = syncTextMobile
            it[Keys.UPLOAD_FILES_MOBILE] = uploadFilesMobile
            it[Keys.WIFI_PREFERRED] = wifiPreferred
            it[Keys.LARGE_FILE_THRESHOLD] = largeFileThresholdBytes
        }
    }

    suspend fun updateBackupSettings(intervalDays: Int, encryptionEnabled: Boolean) {
        context.dataStore.edit {
            it[Keys.BACKUP_INTERVAL_DAYS] = intervalDays
            it[Keys.BACKUP_ENCRYPTION] = encryptionEnabled
        }
    }

    suspend fun recordBackupTimestamp(timestamp: Long) {
        context.dataStore.edit { it[Keys.LAST_BACKUP_AT] = timestamp }
    }

    suspend fun updateNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun updateExternalFilePref(alwaysExternal: Boolean) {
        context.dataStore.edit { it[Keys.EXTERNAL_PDF_IMAGE] = alwaysExternal }
    }

    suspend fun savePin(pinHashB64: String, pinSaltB64: String, timeoutSeconds: Int) {
        val encHash = cryptoManager.encryptForLocalStorage(pinHashB64.toByteArray(Charsets.UTF_8))
        val encSalt = cryptoManager.encryptForLocalStorage(pinSaltB64.toByteArray(Charsets.UTF_8))
        context.dataStore.edit {
            it[Keys.PIN_ENABLED] = true
            it[Keys.PIN_HASH] = encHash
            it[Keys.PIN_SALT] = encSalt
            it[Keys.LOCK_TIMEOUT_SEC] = timeoutSeconds
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun disablePin() {
        context.dataStore.edit {
            it[Keys.PIN_ENABLED] = false
            it.remove(Keys.PIN_HASH)
            it.remove(Keys.PIN_SALT)
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun updateLockTimeout(timeoutSeconds: Int) {
        context.dataStore.edit { it[Keys.LOCK_TIMEOUT_SEC] = timeoutSeconds }
    }

    suspend fun getPinCredentials(): Pair<String, String>? {
        val prefs = context.dataStore.data.first()
        val encHash = prefs[Keys.PIN_HASH] ?: return null
        val encSalt = prefs[Keys.PIN_SALT] ?: return null
        return runCatching {
            val hash = String(cryptoManager.decryptFromLocalStorage(encHash), Charsets.UTF_8)
            val salt = String(cryptoManager.decryptFromLocalStorage(encSalt), Charsets.UTF_8)
            hash to salt
        }.getOrNull()
    }

    suspend fun recordPinAttempt(failedAttempts: Int, lockoutUntilMs: Long) {
        context.dataStore.edit {
            it[Keys.FAILED_PIN_ATTEMPTS] = failedAttempts
            it[Keys.LOCKOUT_UNTIL_MS] = lockoutUntilMs
        }
    }

    suspend fun saveGoogleAccountAndToken(
        email: String?,
        name: String?,
        accessToken: String?,
        driveConsentGranted: Boolean
    ) {
        val encryptedToken = accessToken?.let {
            cryptoManager.encryptForLocalStorage(it.toByteArray(Charsets.UTF_8))
        }
        context.dataStore.edit {
            if (email != null) it[Keys.GOOGLE_EMAIL] = email
            if (name != null) it[Keys.GOOGLE_NAME] = name
            if (encryptedToken != null) it[Keys.ENCRYPTED_ACCESS_TOKEN] = encryptedToken
            it[Keys.DRIVE_CONSENT] = driveConsentGranted
        }
    }

    suspend fun getAccessToken(): String? {
        val enc = context.dataStore.data.first()[Keys.ENCRYPTED_ACCESS_TOKEN] ?: return null
        return runCatching {
            String(cryptoManager.decryptFromLocalStorage(enc), Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun clearGoogleAuthOnly() {
        // Never deletes local Room data or local files!
        context.dataStore.edit {
            it.remove(Keys.GOOGLE_EMAIL)
            it.remove(Keys.GOOGLE_NAME)
            it.remove(Keys.ENCRYPTED_ACCESS_TOKEN)
            it[Keys.DRIVE_CONSENT] = false
        }
    }

    suspend fun saveDriveFolderIds(
        rootId: String,
        kbId: String,
        tasksId: String,
        filesId: String,
        notesId: String,
        backupId: String,
        sharedDataId: String,
        manifestsId: String,
        changeLogsId: String,
        encryptedBackupsId: String
    ) {
        context.dataStore.edit {
            it[Keys.DRIVE_ROOT_ID] = rootId
            it[Keys.DRIVE_KB_ID] = kbId
            it[Keys.DRIVE_TASKS_ID] = tasksId
            it[Keys.DRIVE_FILES_ID] = filesId
            it[Keys.DRIVE_NOTES_ID] = notesId
            it[Keys.DRIVE_BACKUP_ID] = backupId
            it[Keys.DRIVE_SHARED_ID] = sharedDataId
            it[Keys.DRIVE_MANIFESTS_ID] = manifestsId
            it[Keys.DRIVE_CHANGELOGS_ID] = changeLogsId
            it[Keys.DRIVE_ENC_BACKUPS_ID] = encryptedBackupsId
        }
    }

    suspend fun updateSyncTelemetry(pageToken: String?, syncAt: Long, storageUsed: Long?, storageLimit: Long?) {
        context.dataStore.edit {
            if (pageToken != null) it[Keys.CHANGES_PAGE_TOKEN] = pageToken
            it[Keys.LAST_SYNC_AT] = syncAt
            if (storageUsed != null) it[Keys.STORAGE_USED] = storageUsed
            if (storageLimit != null) it[Keys.STORAGE_LIMIT] = storageLimit
        }
    }

    suspend fun incrementApiCalls(count: Int = 1) {
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        context.dataStore.edit {
            val prevDay = it[Keys.API_CALLS_DAY_KEY]
            val prev = if (prevDay == dayKey) (it[Keys.API_CALLS_TODAY] ?: 0) else 0
            it[Keys.API_CALLS_DAY_KEY] = dayKey
            it[Keys.API_CALLS_TODAY] = prev + count
        }
    }

    suspend fun saveLocalDekAndKeyRing(dek: ByteArray, envelopes: List<KeyEnvelope>) {
        val wrapped = cryptoManager.encryptForLocalStorage(dek)
        val latestVersion = envelopes.maxOfOrNull { it.keyVersion } ?: 1
        context.dataStore.edit {
            it[Keys.WRAPPED_LOCAL_DEK] = wrapped
            it[Keys.KEY_RING_JSON] = json.encodeToString(envelopes)
            it[Keys.ACTIVE_KEY_VERSION] = latestVersion
        }
    }

    suspend fun getLocalDek(): ByteArray? {
        val enc = context.dataStore.data.first()[Keys.WRAPPED_LOCAL_DEK] ?: return null
        return runCatching { cryptoManager.decryptFromLocalStorage(enc) }.getOrNull()
    }

    suspend fun getKeyRing(): List<KeyEnvelope> {
        val raw = context.dataStore.data.first()[Keys.KEY_RING_JSON] ?: return emptyList()
        return runCatching { json.decodeFromString<List<KeyEnvelope>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun getSettingsUpdatedAt(): Long =
        context.dataStore.data.first()[Keys.SETTINGS_UPDATED_AT] ?: 0L
}
