package com.lj.nce.data.voice.whisper

/**
 * whisper.cpp 的 JNI 桥。只做三件事：初始化、识别、释放。
 *
 * 音频必须是 16kHz / 单声道 / 16bit PCM —— whisper.cpp 的硬性要求。
 */
object WhisperNative {

    init {
        try {
            System.loadLibrary("whisper")
        } catch (e: UnsatisfiedLinkError) {
            // 引擎不可用时上层会走降级
        }
    }

    @Volatile
    private var contextPtr: Long = 0L

    val isLoaded: Boolean get() = contextPtr != 0L

    /** 加载模型；返回 false 表示模型文件有问题 */
    fun load(modelPath: String): Boolean {
        if (contextPtr != 0L) return true
        val ptr = nativeInit(modelPath)
        contextPtr = ptr
        return ptr != 0L
    }

    fun release() {
        if (contextPtr != 0L) {
            nativeFree(contextPtr)
            contextPtr = 0L
        }
    }

    /** 识别 16kHz 单声道 16bit PCM */
    fun transcribe(pcm: ByteArray, hotwords: String = ""): String {
        if (contextPtr == 0L) return ""
        return nativeTranscribe(contextPtr, pcm, hotwords).orEmpty()
    }

    @JvmStatic private external fun nativeInit(modelPath: String): Long
    @JvmStatic private external fun nativeFree(ctx: Long)
    @JvmStatic private external fun nativeTranscribe(ctx: Long, pcm: ByteArray, hotwords: String): String?
}
