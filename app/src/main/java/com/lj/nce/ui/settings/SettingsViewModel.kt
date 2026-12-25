package com.lj.nce.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lj.nce.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class SettingsUiState(
    val wrongCount: Int = 0,
    val asrDownloaded: Boolean = false,
    val asrModel: String = "base.en",
    val asrDownloading: Boolean = false,
    val asrDownloadProgress: Float = 0f,
    val llmConfigured: Boolean = false,
    val llmKey: String = "",
    val llmBaseUrl: String = "",
    val llmModel: String = "",
    val recordingBytes: Long = 0,
    val recordingCount: Int = 0,
    val catalogUrl: String = "",
    /** 自定义 ASR 模型地址（空 = 默认三源） */
    val asrModelUrl: String = "",
    val message: String? = null,
    val busy: Boolean = false
)

class SettingsViewModel(
    app: Application,
    private val container: AppContainer
) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val recordings = container.recorder.allRecordings()
            _state.value = _state.value.copy(
                wrongCount = container.database.exerciseItemDao().wrongItems().first().size,
                asrDownloaded = container.prefsStore.asrDownloaded.first(),
                asrModel = container.prefsStore.asrModelOnce(),
                llmConfigured = !container.prefsStore.llmKeyOnce().isNullOrBlank(),
                llmKey = container.prefsStore.llmKeyOnce().orEmpty(),
                llmBaseUrl = container.prefsStore.llmBaseUrlOnce(),
                llmModel = container.prefsStore.llmModelOnce(),
                recordingBytes = recordings.sumOf { it.length() },
                recordingCount = recordings.size,
                catalogUrl = container.prefsStore.catalogUrlOnce(),
                asrModelUrl = container.prefsStore.asrModelUrlOnce()
            )
        }
    }

    /**
     * 保存 AI 批改配置。
     *
     * key 存加密存储（见 PrefsStore），baseUrl / model 存普通偏好。
     */
    fun saveLlmKey(key: String, baseUrl: String, model: String) {
        viewModelScope.launch {
            container.prefsStore.setLlmKey(key.trim())
            container.prefsStore.setLlmBaseUrl(baseUrl.trim())
            container.prefsStore.setLlmModel(model.trim())
            _state.value = _state.value.copy(
                llmConfigured = key.isNotBlank(),
                message = if (key.isBlank()) "已清除 AI 批改配置" else "AI 批改已配置"
            )
            refresh()
        }
    }

    /** 下载 ASR 模型。首次点「说」时也会触发，这里是手动入口。 */
    fun downloadAsr() {
        viewModelScope.launch {
            _state.value = _state.value.copy(asrDownloading = true, asrDownloadProgress = 0f, message = null)
            val ok = container.asrEngine.downloadModel { done, total ->
                val p = if (total > 0) done.toFloat() / total else 0f
                _state.value = _state.value.copy(asrDownloadProgress = p)
            }
            if (ok) {
                container.prefsStore.setAsrDownloaded(true)
                _state.value = _state.value.copy(
                    asrDownloading = false,
                    message = "语音模型已就绪，可以点「说」了"
                )
            } else {
                // 明确告诉用户下一步做什么，而不是静默失败
                _state.value = _state.value.copy(
                    asrDownloading = false,
                    message = "三个源都下载失败。检查网络，或在设置里填自定义模型地址，也可把 ggml-base.en-q5_1.bin 放到 Download 目录后从文件导入"
                )
            }
            refresh()
        }
    }

    /**
     * 从 Download 目录导入语音模型（docs/15 §5）。
     *
     * 下载失败时的兜底：用户手动把 ggml-*.bin 放进 Download，
     * 这里扫出来导入 —— 不用改代码、不用 root。
     *
     * 上轮精简设置页时误删了这个入口，导致失败提示「可从 Download 导入」
     * 在界面上根本找不到对应按钮。
     */
    fun importAsrFromDownload() {
        viewModelScope.launch {
            val candidates = listOf(
                java.io.File(
                    android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS
                    ), "ggml-base.en-q5_1.bin"
                ),
                java.io.File(
                    android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_DOWNLOADS
                    ), "ggml-base.en.bin"
                )
            )
            val source = candidates.firstOrNull { it.exists() && it.length() > 1_000_000 }
            if (source == null) {
                _state.value = _state.value.copy(
                    message = "Download 目录里没有找到 ggml-base.en-q5_1.bin（需 >1MB）"
                )
                return@launch
            }
            val ok = container.asrEngine.importModelFrom(source)
            if (ok) {
                container.prefsStore.setAsrDownloaded(true)
                _state.value = _state.value.copy(message = "已从 Download 导入语音模型")
            } else {
                _state.value = _state.value.copy(message = "模型文件校验失败：需要 GGML 格式且 >1MB")
            }
            refresh()
        }
    }

    fun clearRecordings() {
        viewModelScope.launch {
            val n = container.recorder.deleteAll()
            _state.value = _state.value.copy(message = "已删除 $n 个录音")
            refresh()
        }
    }

    fun setCatalogUrl(url: String) {
        viewModelScope.launch {
            container.prefsStore.setCatalogUrl(url.trim())
            _state.value = _state.value.copy(catalogUrl = url.trim(), message = "资源源已更新")
        }
    }

    /** 设置自定义模型下载地址（国内可填可达镜像） */
    fun setAsrModelUrl(url: String) {
        viewModelScope.launch {
            val v = url.trim()
            // 落盘，重启后仍在（此前只改内存，重启就丢）
            container.prefsStore.setAsrModelUrl(v)
            container.asrEngine.customModelUrl = v
            _state.value = _state.value.copy(
                asrModelUrl = v,
                message = if (v.isBlank()) "已恢复默认模型源" else "模型源已设置"
            )
        }
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }
}
