# readout

> Read it in, speak it out. 从听读到内化的完整流水线，不只是点读器。

Android app for offline listening, shadowing, and graded writing/speaking practice
built on New Concept English lesson materials. No account, works offline.

> 完整设计与验收文档保存在本地 `docs/`，未纳入本仓库。

---

## 快速开始

```bash
./gradlew assembleDebug        # 调试包
./gradlew assembleRelease      # 发布包
./gradlew testDebugUnitTest    # 单元测试
```

产物在 `app/build/outputs/apk/`。

**环境要求**：
- JDK 17
- Android SDK（compileSdk 35 / NDK 27.1.12297006）

---

## 六个页面

| 页面 | 职责 |
|---|---|
| 书架 | 错题卡 / 继续学习 / 8 册 / 统计 |
| 课程列表 | 搜索 / 下载状态 / 字幕异常角标 |
| 课文页 | 逐句点读，**当前句 19px 灰底 + 蓝色短下划线**，其余降级到 14.5px |
| 作业页 | 六类练习，写/说统一，提交后批改 |
| 错题本 | 一张清单，不分组不筛选不提醒 |
| 设置 | 练习数据导入 / 语音模型 / AI 批改 / 下载管理 |

---

## 作业模块的六类练习

标签用 **PDF 原名**，不用自创译名：

1. `Comprehension questions` —— 与参考答案对照
2. `Asking questions: Ask me if…` —— 与参考问法对照
3. `Pattern drill` —— 示范 + 判句型结构
4. `Tell the story` —— 线索 + 覆盖计数
5. `Topics for discussion` —— 只给建议，不评判观点
6. `Key to Summary writing` —— 课本答案并排对照

**统一作答**：所有题都能写或说。写 → 文字进框；说 → 录音 → 本地 ASR 转写 → **同一个框**（可编辑）→ 同一套批改。录音永久保留，可回放。

**批改链路**：提交 → 「批改中…」约 1 秒 → 判定（✓ 正确 / △ 部分对 / ✗ 待重做）+ 一句 ≤30 字建议 → △✗ 自动进错题本。

**降级**：没填 LLM key 或离线 → 用本地判分器，有参考答案的题显示参考答案，功能不卡死。

---

## 技术选型

| 项 | 选型 | 理由 |
|---|---|---|
| UI | Kotlin + Jetpack Compose | 后台播放/通知/锁屏是原生能力 |
| 播放 | Media3 ExoPlayer | 6 种模式要频繁 seek，需要精确 seekTo |
| 数据 | Room + DataStore | 单模块自用，Room 最省事 |
| 依赖注入 | 手写 `AppContainer` | 省掉 Hilt + KSP 版本对齐成本 |
| 语音识别 | whisper.cpp + Whisper base.en q5_1（60MB） | 完全离线；tiny.en q5_1（32MB）低端机兜底 |
| LLM | 用户自带 key（百炼 / OpenAI 兼容） | 月成本 ¥0.3~1；key 存 Keystore 不上传 |

---

## 目录结构

```
app/src/main/java/com/lj/nce/
├── data/
│   ├── local/{AppDatabase.kt, dao/, entity/}   7 张表
│   ├── prefs/PrefsStore.kt
│   ├── remote/{CatalogApi, NetworkClient, LlmGrader, UrlBuilder}.kt
│   ├── repo/{CatalogRepository, HomeworkImporter, LocalGrader,
│   │          MediaRepo, ProgressRepo, MdHomeworkParser}.kt
│   └── voice/{Recorder, WhisperAsrEngine, AsrEngine,
│              whisper/{WhisperNative, AudioConverter}}.kt
├── player/{PlaybackController, PlaybackService,
│           NceNotificationProvider, LrcParser, PlayMode}.kt
├── ui/{shelf, units, reader, exercise, settings, wrong, components, theme}/
├── work/{DownloadWorker, DownloadScheduler}.kt
└── di/AppContainer.kt

app/src/main/cpp/
├── CMakeLists.txt          whisper.cpp 手工集成
├── whisper_jni.c           JNI 封装（init / transcribe / free）
└── whisper_{src,ggml,include}/   whisper.cpp 源码（gitignore）
```

---

## 数据表

| 表 | 用途 |
|---|---|
| `book` / `unit` | 目录缓存，8 册 559 单元 |
| `line` | LRC 解析缓存（.lrc 文件才是权威副本） |
| `progress` | 播放进度 |
| `exercise` / `exercise_item` | 六类练习及其条目 |
| `answer` | 作答：mode / text / recordingPath / verdict / feedback |

---

## 已知限制

见 `docs/10-开发验收清单.md` 第四节。要点：whisper 单线程未优化、ASR 无 VAD 分段、导出与睡眠定时器未实现、译文模式 UI 未接。
