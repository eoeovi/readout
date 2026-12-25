package com.lj.nce.data.voice

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * 录音器。录音文件永久保留在本地私有目录（docs/08 §7 第 5 条：保留，提供手动清理入口）。
 * 口语练习的核心反馈是「听自己说」，转写只是副产品。
 */
class Recorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    val isRecording: Boolean get() = recorder != null

    fun start(itemId: String): File {
        stop()
        val dir = File(context.filesDir, "recordings").apply { mkdirs() }
        val safeId = itemId.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        val file = File(dir, "$safeId-${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64_000)
            setAudioSamplingRate(44_100)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        currentFile = file
        return file
    }

    /** 返回录音文件路径；失败返回 null */
    fun stop(): String? {
        val mr = recorder ?: return null
        val file = currentFile
        return try {
            mr.stop()
            mr.release()
            recorder = null
            currentFile = null
            file?.takeIf { it.exists() && it.length() > 0 }?.absolutePath
        } catch (e: Exception) {
            // 录音时长过短等情况会抛异常，此时文件无效
            runCatching { mr.release() }
            recorder = null
            currentFile = null
            file?.delete()
            null
        }
    }

    fun cancel() {
        val mr = recorder ?: return
        runCatching { mr.stop() }
        runCatching { mr.release() }
        recorder = null
        currentFile?.delete()
        currentFile = null
    }

    /** 清理录音文件（设置页手动入口） */
    fun allRecordings(): List<File> {
        val dir = File(context.filesDir, "recordings")
        return dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun deleteAll(): Int {
        val files = allRecordings()
        var deleted = 0
        files.forEach { if (it.delete()) deleted++ }
        return deleted
    }

    fun totalBytes(): Long = allRecordings().sumOf { it.length() }
}
