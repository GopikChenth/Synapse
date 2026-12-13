package com.arcadelabs.synapse.core.network

import android.content.Context
import com.arcadelabs.synapse.core.prefs.PreferencesHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

private val API_KEY_REGEX = "(?i)<apikey(?:\\s+[^>]*)?>\\s*([^<\\s]+)\\s*</apikey>".toRegex()

// Private application storage, excluded from backup by the app manifest.
@Synchronized
fun managedApiKey(context: Context): String {
    val prefs = context.getSharedPreferences("managed_engine", Context.MODE_PRIVATE)
    prefs.getString("token", null)?.let { return it }
    val random = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
    val key = android.util.Base64.encodeToString(random, android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING)
    check(prefs.edit().putString("token", key).commit()) { "Failed to persist engine credential" }
    return key
}

fun PreferencesHelper.usesManagedEngine(context: Context): Boolean =
    apiBaseUrl.trimEnd('/') == "http://127.0.0.1:8384" && configFilePath.isBlank() &&
        File(context.applicationInfo.nativeLibraryDir, "libsynapse.so").isFile

class AndroidApiKeyProvider(
    private val context: Context,
    private val preferencesHelper: PreferencesHelper
) : ApiKeyProvider {
    override suspend fun getApiKey(): String? = withContext(Dispatchers.IO) {
        if (preferencesHelper.usesManagedEngine(context)) return@withContext managedApiKey(context)
        val customPath = preferencesHelper.configFilePath.trim()
        val configFile = if (customPath.isNotEmpty()) {
            File(customPath)
        } else {
            File(context.filesDir, "config.xml")
        }

        repeat(10) {
            if (configFile.exists()) {
                val content = try { configFile.readText() } catch (_: Exception) { "" }
                val match = API_KEY_REGEX.find(content)
                val key = match?.groupValues?.get(1)?.trim()
                if (!key.isNullOrEmpty()) {
                    return@withContext key
                }
            }
            delay(500)
        }
        null
    }
}
