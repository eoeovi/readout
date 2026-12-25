package com.lj.nce.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "nce_prefs")

/** 偏好存储。用 DataStore 而不是 SharedPreferences（docs/02 §4.2）。 */
class PrefsStore(private val context: Context) {

    private object Keys {
        val PLAY_MODE = stringPreferencesKey("playMode")
        val SPEED = floatPreferencesKey("speed")
        val TRANSLATION_MODE = stringPreferencesKey("translationMode")
        val LAST_BOOK_KEY = stringPreferencesKey("lastBookKey")
        val LAST_UNIT_IDX = intPreferencesKey("lastUnitIdx")
        val CATALOG_URL = stringPreferencesKey("catalogUrl")
        val LLM_BASE_URL = stringPreferencesKey("llmBaseUrl")
        val LLM_MODEL = stringPreferencesKey("llmModel")
        val ASR_MODEL = stringPreferencesKey("asrModel")
        /** 自定义 ASR 模型下载地址（国内可填可达镜像）；空 = 用默认三源 */
        val ASR_MODEL_URL = stringPreferencesKey("asrModelUrl")
        val ASR_DOWNLOADED = booleanPreferencesKey("asrDownloaded")

        /**
         * 六类练习的题量记忆值。
         *
         * 按类记、跨课共享：用户在某一课把「② 提问」改成 4，其他课的 ② 也是 4。
         * 没有全局设置页，步进器就是编辑器。
         */
        val EX_COUNT_CQ = intPreferencesKey("exCountCq")
        val EX_COUNT_AM = intPreferencesKey("exCountAm")
        val EX_COUNT_PD = intPreferencesKey("exCountPd")
        val EX_COUNT_TS = intPreferencesKey("exCountTs")
        val EX_COUNT_TP = intPreferencesKey("exCountTp")
        val EX_COUNT_SW = intPreferencesKey("exCountSw")

        /** 内置 md 是否已导入过（首次启动导入一次，之后不再重复） */
        val BUILTIN_HW_IMPORTED = booleanPreferencesKey("builtinHwImported")
    }

    // ── LLM key 的加密存储 ──────────────────────────────────────────────
    //
    // key 不能明文存（docs/08 §3.4/§6.2 承诺用 Keystore 加密）。
    // 用 EncryptedSharedPreferences：密钥由 Android Keystore 持有，
    // 即使设备被 root、/data 被 dump，拿到的也是密文。

    private val securePrefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "nce_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private companion object {
        const val SECURE_LLM_KEY = "llmKey"
    }

    val playMode: Flow<String> = context.dataStore.data.map { it[Keys.PLAY_MODE] ?: "单句循环" }
    val speed: Flow<Float> = context.dataStore.data.map { it[Keys.SPEED] ?: 1f }
    val translationMode: Flow<String> = context.dataStore.data.map { it[Keys.TRANSLATION_MODE] ?: "双语" }
    val lastBookKey: Flow<String?> = context.dataStore.data.map { it[Keys.LAST_BOOK_KEY] }
    val lastUnitIdx: Flow<Int> = context.dataStore.data.map { it[Keys.LAST_UNIT_IDX] ?: 0 }
    val catalogUrl: Flow<String> = context.dataStore.data.map { it[Keys.CATALOG_URL] ?: "https://nce.ichochy.com/data.json" }
    val llmBaseUrl: Flow<String> = context.dataStore.data.map { it[Keys.LLM_BASE_URL] ?: "https://dashscope.aliyuncs.com/compatible-mode/v1" }
    val llmModel: Flow<String> = context.dataStore.data.map { it[Keys.LLM_MODEL] ?: "qwen-plus" }
    val asrModel: Flow<String> = context.dataStore.data.map { it[Keys.ASR_MODEL] ?: "base.en" }
    val asrModelUrl: Flow<String> = context.dataStore.data.map { it[Keys.ASR_MODEL_URL] ?: "" }
    val asrDownloaded: Flow<Boolean> = context.dataStore.data.map { it[Keys.ASR_DOWNLOADED] ?: false }

    // ── 六类题量记忆值 ──────────────────────────────────────────────
    // 初始值取 NCE2 各类中位数（95 课统计），用户一改就永久生效。
    // 句型的单位是「组」，一组约 4 道 drill。
    val exCountCq: Flow<Int> = context.dataStore.data.map { it[Keys.EX_COUNT_CQ] ?: 13 }
    val exCountAm: Flow<Int> = context.dataStore.data.map { it[Keys.EX_COUNT_AM] ?: 10 }
    val exCountPd: Flow<Int> = context.dataStore.data.map { it[Keys.EX_COUNT_PD] ?: 4 }
    val exCountTs: Flow<Int> = context.dataStore.data.map { it[Keys.EX_COUNT_TS] ?: 9 }
    val exCountTp: Flow<Int> = context.dataStore.data.map { it[Keys.EX_COUNT_TP] ?: 3 }
    val exCountSw: Flow<Int> = context.dataStore.data.map { it[Keys.EX_COUNT_SW] ?: 1 }
    val builtinHomeworkImported: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.BUILTIN_HW_IMPORTED] ?: false }

    suspend fun setPlayMode(v: String) = put(Keys.PLAY_MODE, v)
    suspend fun setSpeed(v: Float) = put(Keys.SPEED, v)
    suspend fun setTranslationMode(v: String) = put(Keys.TRANSLATION_MODE, v)
    suspend fun setLastPosition(bookKey: String, idx: Int) = edit {
        it[Keys.LAST_BOOK_KEY] = bookKey
        it[Keys.LAST_UNIT_IDX] = idx
    }
    suspend fun setCatalogUrl(v: String) = put(Keys.CATALOG_URL, v)
    suspend fun setLlmBaseUrl(v: String) = put(Keys.LLM_BASE_URL, v)
    suspend fun setLlmModel(v: String) = put(Keys.LLM_MODEL, v)
    suspend fun setAsrModel(v: String) = put(Keys.ASR_MODEL, v)
    suspend fun setAsrModelUrl(v: String) = put(Keys.ASR_MODEL_URL, v)
    suspend fun asrModelUrlOnce(): String = asrModelUrl.first()
    suspend fun setAsrDownloaded(v: Boolean) = put(Keys.ASR_DOWNLOADED, v)
    // 注：原先的 setExerciseImported / exerciseImported 已随「练习数据」设置项删除
    //     —— NCE2 练习是内置自动导入的，不再需要手动导入的标记。

    /** 写某一类的题量记忆值 —— 跨课共享 */
    suspend fun setExerciseCount(kind: String, value: Int) = edit {
        when (kind) {
            "cq" -> it[Keys.EX_COUNT_CQ] = value
            "am" -> it[Keys.EX_COUNT_AM] = value
            "pd" -> it[Keys.EX_COUNT_PD] = value
            "ts" -> it[Keys.EX_COUNT_TS] = value
            "tp" -> it[Keys.EX_COUNT_TP] = value
            "sw" -> it[Keys.EX_COUNT_SW] = value
        }
    }

    /** 读某一类的题量记忆值 */
    suspend fun exerciseCountOnce(kind: String): Int {
        val p = context.dataStore.data.first()
        return when (kind) {
            "cq" -> p[Keys.EX_COUNT_CQ] ?: 13
            "am" -> p[Keys.EX_COUNT_AM] ?: 10
            "pd" -> p[Keys.EX_COUNT_PD] ?: 4
            "ts" -> p[Keys.EX_COUNT_TS] ?: 9
            "tp" -> p[Keys.EX_COUNT_TP] ?: 3
            else -> p[Keys.EX_COUNT_SW] ?: 1
        }
    }

    suspend fun setBuiltinHomeworkImported(v: Boolean) = put(Keys.BUILTIN_HW_IMPORTED, v)
    suspend fun builtinHomeworkImportedOnce(): Boolean = builtinHomeworkImported.first()

    /** 一次性读取（给非 Flow 的调用方用） */
    suspend fun catalogUrlOnce(): String = catalogUrl.first()
    suspend fun llmBaseUrlOnce(): String = llmBaseUrl.first()
    suspend fun llmModelOnce(): String = llmModel.first()
    suspend fun playModeOnce(): String = playMode.first()
    suspend fun speedOnce(): Float = speed.first()
    suspend fun asrModelOnce(): String = asrModel.first()
    suspend fun asrDownloadedOnce(): Boolean = asrDownloaded.first()

    // ── LLM key：加密存储（docs/14 §9） ────────────────────────────────

    /**
     * 读 API key。空串表示未配置。
     *
     * key 存在 `EncryptedSharedPreferences` 里 —— 密钥由 Android Keystore 持有，
     * 即使设备被 root、/data 被 dump，拿到的也是密文。
     *
     * 若旧版本曾以明文存进 DataStore，这里读不到就当未配置（用户重填一次即可）。
     */
    suspend fun llmKeyOnce(): String? = try {
        securePrefs.getString(SECURE_LLM_KEY, "")?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    }

    suspend fun setLlmKey(v: String) {
        try {
            securePrefs.edit().putString(SECURE_LLM_KEY, v).apply()
        } catch (e: Exception) {
            // Keystore 异常（如设备锁屏状态变化）不应让 App 崩
        }
    }

    private suspend fun <T> put(key: androidx.datastore.preferences.core.Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }
}
