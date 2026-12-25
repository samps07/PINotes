package com.example.sync

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Manages automatic attachment and recovery of Firebase project configs per account email.
 *
 * Compatible with PINotes Web (`web/src/services/accountConfigService.ts`):
 * - Local per-email vault so re-logging in on the same device never asks for Firebase config again.
 * - Authenticated Firestore backup at `users/{uid}/config/firebaseProject`.
 * - Portable Account Code (`PINOTES1:...`) and `#fb=` / `#account=` quick-login link parsing.
 * - Optional encrypted cloud directory (`pinotes_account_directory`) protected by
 *   PBKDF2-HMAC-SHA256 (100,000 iterations) + AES-256-GCM when a registry project is configured.
 */
object AccountConfigStore {
    private const val PREFS_NAME = "firebase_sync_prefs"
    private const val KEY_ACCOUNT_VAULT = "account_config_vault_json"
    private const val KEY_REGISTRY_API_KEY = "registry_api_key"
    private const val KEY_REGISTRY_APP_ID = "registry_app_id"
    private const val KEY_REGISTRY_PROJECT_ID = "registry_project_id"
    private const val KEY_REGISTRY_STORAGE_BUCKET = "registry_storage_bucket"
    private const val REGISTRY_APP_NAME = "PINotesAccountDirectory"
    private const val PBKDF2_ITERATIONS = 100_000
    private const val AES_KEY_BITS = 256
    private const val GCM_TAG_BITS = 128

    fun saveConfigForEmail(context: Context, email: String, config: FirebaseConfig) {
        val cleanEmail = email.trim().lowercase()
        val cleanCfg = FirebaseConfig.sanitized(config)
        if (cleanEmail.isBlank() || !cleanCfg.isValid()) return

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val root = try {
            val raw = prefs.getString(KEY_ACCOUNT_VAULT, null)
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }

        val entry = JSONObject().apply {
            put("apiKey", cleanCfg.apiKey)
            put("appId", cleanCfg.appId)
            put("projectId", cleanCfg.projectId)
            put("storageBucket", cleanCfg.storageBucket)
            put("updatedAt", System.currentTimeMillis())
        }
        root.put(cleanEmail, entry)
        prefs.edit().putString(KEY_ACCOUNT_VAULT, root.toString()).apply()
    }

    fun getConfigForEmail(context: Context, email: String): FirebaseConfig? {
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isBlank()) return null

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ACCOUNT_VAULT, null) ?: return null
        return try {
            val root = JSONObject(raw)
            if (!root.has(cleanEmail)) return null
            val entry = root.getJSONObject(cleanEmail)
            val projectId = entry.optString("projectId", "").trim()
            val cfg = FirebaseConfig.sanitized(
                FirebaseConfig(
                    apiKey = entry.optString("apiKey", ""),
                    appId = entry.optString("appId", ""),
                    projectId = projectId,
                    storageBucket = entry.optString("storageBucket", ""),
                    isEnabled = true,
                    userEmail = email.trim()
                )
            )
            if (cfg.isValid()) cfg else null
        } catch (_: Exception) {
            null
        }
    }

    fun buildPortableAccountCode(config: FirebaseConfig): String {
        val cleanCfg = FirebaseConfig.sanitized(config)
        val json = JSONObject().apply {
            put("k", cleanCfg.apiKey)
            put("a", cleanCfg.appId)
            put("p", cleanCfg.projectId)
            put("b", cleanCfg.storageBucket)
        }.toString()
        val encoded = Base64.encodeToString(json.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        return "PINOTES1:$encoded"
    }

    fun parsePortableAccountCodeOrUrl(raw: String): FirebaseConfig? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // 1. Portable Account Code: PINOTES1:<base64>
        val codeRegex = Regex("PINOTES1:([A-Za-z0-9+/=_-]+)")
        val codeMatch = codeRegex.find(trimmed)
        if (codeMatch != null) {
            try {
                val b64 = codeMatch.groupValues[1]
                val decodedBytes = decodeBase64Flexible(b64)
                val obj = JSONObject(String(decodedBytes, StandardCharsets.UTF_8))
                val cfg = configFromJsonObject(obj)
                if (cfg != null) return cfg
            } catch (_: Exception) {
                // Fall through
            }
        }

        // 2. Quick-Login URL with #fb= or #account=
        val hashRegex = Regex("[#&](?:fb|account)=([^&\\s]+)")
        val hashMatch = hashRegex.find(trimmed)
        if (hashMatch != null) {
            try {
                val decodedParam = Uri.decode(hashMatch.groupValues[1])
                if (decodedParam.startsWith("PINOTES1:")) {
                    return parsePortableAccountCodeOrUrl(decodedParam)
                }
                val decodedBytes = decodeBase64Flexible(decodedParam)
                val obj = JSONObject(String(decodedBytes, StandardCharsets.UTF_8))
                val cfg = configFromJsonObject(obj)
                if (cfg != null) return cfg
            } catch (_: Exception) {
                // Fall through
            }
        }

        // 3. Raw JSON object snippet pasted directly
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                val obj = JSONObject(trimmed)
                val cfg = configFromJsonObject(obj)
                if (cfg != null) return cfg
            } catch (_: Exception) {
                // Fall through
            }
        }

        return null
    }

    private fun configFromJsonObject(obj: JSONObject): FirebaseConfig? {
        val apiKey = obj.optString("k", obj.optString("apiKey", "")).trim()
        val appId = obj.optString("a", obj.optString("appId", "")).trim()
        val projectId = obj.optString("p", obj.optString("projectId", "")).trim()
        val storageBucket = obj.optString("b", obj.optString("storageBucket", "")).trim()
        val cfg = FirebaseConfig.sanitized(
            FirebaseConfig(
                apiKey = apiKey,
                appId = appId,
                projectId = projectId,
                storageBucket = storageBucket,
                isEnabled = true
            )
        )
        return if (cfg.isValid()) cfg else null
    }

    private fun decodeBase64Flexible(input: String): ByteArray {
        val normalized = input.replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return Base64.decode(padded, Base64.DEFAULT)
    }

    suspend fun saveAccountConfigToUserDoc(
        app: FirebaseApp,
        uid: String,
        email: String,
        config: FirebaseConfig
    ) {
        val cleanCfg = FirebaseConfig.sanitized(config)
        if (!cleanCfg.isValid()) return
        try {
            val firestore = FirebaseFirestore.getInstance(app)
            val data = mapOf(
                "email" to email.trim().lowercase(),
                "apiKey" to cleanCfg.apiKey,
                "appId" to cleanCfg.appId,
                "projectId" to cleanCfg.projectId,
                "storageBucket" to cleanCfg.storageBucket,
                "updatedAt" to System.currentTimeMillis()
            )
            firestore.collection("users").document(uid)
                .collection("config").document("firebaseProject")
                .set(data, SetOptions.merge())
                .await()
        } catch (_: Throwable) {
            // Non-fatal if rules aren't updated yet
        }
    }

    suspend fun loadAccountConfigFromUserDoc(
        app: FirebaseApp,
        uid: String
    ): FirebaseConfig? {
        return try {
            val firestore = FirebaseFirestore.getInstance(app)
            val snap = firestore.collection("users").document(uid)
                .collection("config").document("firebaseProject")
                .get()
                .await()
            if (!snap.exists()) return null
            val cfg = FirebaseConfig.sanitized(
                FirebaseConfig(
                    apiKey = snap.getString("apiKey") ?: "",
                    appId = snap.getString("appId") ?: "",
                    projectId = snap.getString("projectId") ?: "",
                    storageBucket = snap.getString("storageBucket") ?: "",
                    isEnabled = true,
                    userEmail = snap.getString("email") ?: ""
                )
            )
            if (cfg.isValid()) cfg else null
        } catch (_: Throwable) {
            null
        }
    }

    fun getDefaultFirebaseConfig(): FirebaseConfig? {
        val cfg = FirebaseConfig.sanitized(
            FirebaseConfig(
                apiKey = BuildConfig.DEFAULT_FIREBASE_API_KEY,
                appId = BuildConfig.DEFAULT_FIREBASE_APP_ID,
                projectId = BuildConfig.DEFAULT_FIREBASE_PROJECT_ID,
                storageBucket = BuildConfig.DEFAULT_FIREBASE_STORAGE_BUCKET,
                isEnabled = true
            )
        )
        return if (cfg.isValid()) cfg else null
    }

    fun hasRegistryOrDefaultConfig(context: Context): Boolean {
        return getRegistryFirebaseConfig(context) != null || getDefaultFirebaseConfig() != null
    }

    private fun getRegistryFirebaseConfig(context: Context): FirebaseConfig? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fromPrefs = FirebaseConfig.sanitized(
            FirebaseConfig(
                apiKey = prefs.getString(KEY_REGISTRY_API_KEY, "") ?: "",
                appId = prefs.getString(KEY_REGISTRY_APP_ID, "") ?: "",
                projectId = prefs.getString(KEY_REGISTRY_PROJECT_ID, "") ?: "",
                storageBucket = prefs.getString(KEY_REGISTRY_STORAGE_BUCKET, "") ?: "",
                isEnabled = true
            )
        )
        if (fromPrefs.isValid()) return fromPrefs

        val fromBuildRegistry = FirebaseConfig.sanitized(
            FirebaseConfig(
                apiKey = BuildConfig.REGISTRY_FIREBASE_API_KEY,
                appId = BuildConfig.REGISTRY_FIREBASE_APP_ID,
                projectId = BuildConfig.REGISTRY_FIREBASE_PROJECT_ID,
                storageBucket = BuildConfig.REGISTRY_FIREBASE_STORAGE_BUCKET,
                isEnabled = true
            )
        )
        if (fromBuildRegistry.isValid()) return fromBuildRegistry

        return getDefaultFirebaseConfig()
    }

    private fun getRegistryFirestore(context: Context): FirebaseFirestore? {
        val cfg = getRegistryFirebaseConfig(context) ?: return null
        return try {
            val app = try {
                FirebaseApp.getInstance(REGISTRY_APP_NAME)
            } catch (_: Exception) {
                val builder = FirebaseOptions.Builder()
                    .setApiKey(cfg.apiKey)
                    .setApplicationId(cfg.appId)
                    .setProjectId(cfg.projectId)
                if (cfg.storageBucket.isNotBlank()) {
                    builder.setStorageBucket(cfg.storageBucket)
                }
                FirebaseApp.initializeApp(context.applicationContext, builder.build(), REGISTRY_APP_NAME)
            }
            FirebaseFirestore.getInstance(app)
        } catch (_: Throwable) {
            null
        }
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun deriveAesKey(email: String, password: String, salt: ByteArray): SecretKeySpec {
        val chars = "${email.trim().lowercase()}::$password".toCharArray()
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, AES_KEY_BITS)
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    suspend fun saveEncryptedConfigToDirectory(
        context: Context,
        email: String,
        password: String,
        config: FirebaseConfig
    ) {
        val cleanEmail = email.trim().lowercase()
        val cleanCfg = FirebaseConfig.sanitized(config)
        if (cleanEmail.isBlank() || password.isEmpty() || !cleanCfg.isValid()) return
        val dirDb = getRegistryFirestore(context) ?: return

        try {
            val emailHash = sha256Hex("pinotes_dir_v1::$cleanEmail")
            val random = SecureRandom()
            val salt = ByteArray(16).also { random.nextBytes(it) }
            val iv = ByteArray(12).also { random.nextBytes(it) }
            val aesKey = deriveAesKey(cleanEmail, password, salt)

            val plainJson = JSONObject().apply {
                put("apiKey", cleanCfg.apiKey)
                put("appId", cleanCfg.appId)
                put("projectId", cleanCfg.projectId)
                put("storageBucket", cleanCfg.storageBucket)
            }.toString()

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val cipherBytes = cipher.doFinal(plainJson.toByteArray(StandardCharsets.UTF_8))

            val payload = mapOf(
                "ciphertext" to Base64.encodeToString(cipherBytes, Base64.NO_WRAP),
                "iv" to Base64.encodeToString(iv, Base64.NO_WRAP),
                "salt" to Base64.encodeToString(salt, Base64.NO_WRAP),
                "updatedAt" to System.currentTimeMillis()
            )
            dirDb.collection("pinotes_account_directory").document(emailHash)
                .set(payload, SetOptions.merge())
                .await()
        } catch (_: Throwable) {
            // Silently ignore if directory rules are not enabled or device API < 26
        }
    }

    suspend fun lookupEncryptedConfigFromDirectory(
        context: Context,
        email: String,
        password: String
    ): FirebaseConfig? {
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isBlank() || password.isEmpty()) return null
        val dirDb = getRegistryFirestore(context) ?: return null

        return try {
            val emailHash = sha256Hex("pinotes_dir_v1::$cleanEmail")
            val snap = dirDb.collection("pinotes_account_directory").document(emailHash)
                .get()
                .await()
            if (!snap.exists()) return null

            val ciphertextB64 = snap.getString("ciphertext") ?: return null
            val ivB64 = snap.getString("iv") ?: return null
            val saltB64 = snap.getString("salt") ?: return null

            val salt = Base64.decode(saltB64, Base64.DEFAULT)
            val iv = Base64.decode(ivB64, Base64.DEFAULT)
            val cipherBytes = Base64.decode(ciphertextB64, Base64.DEFAULT)
            val aesKey = deriveAesKey(cleanEmail, password, salt)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(cipherBytes)
            val obj = JSONObject(String(plainBytes, StandardCharsets.UTF_8))
            configFromJsonObject(obj)?.copy(userEmail = email.trim())
        } catch (_: Throwable) {
            null
        }
    }
}
