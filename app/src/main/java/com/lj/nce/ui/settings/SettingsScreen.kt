package com.lj.nce.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lj.nce.ui.components.TopBar
import com.lj.nce.ui.theme.NceColors

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onOpenAsr: () -> Unit,
    onOpenLlm: () -> Unit,
    onClearRecordings: () -> Unit,
    onSetCatalogUrl: (String) -> Unit,
    onSaveLlm: (String, String, String) -> Unit,
    onSetAsrModelUrl: (String) -> Unit,
    onImportAsrFromFile: () -> Unit
) {
    var showLlmDialog by remember { mutableStateOf(false) }
    var showCatalogDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showAsrDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(NceColors.Bg)) {
        TopBar(title = "设置", onBack = onBack)

        if (state.message != null) {
            Text(
                state.message!!,
                fontSize = 12.sp,
                color = NceColors.Accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(NceColors.AccentSoft)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }

        LazyColumn(Modifier.fillMaxSize()) {
            item {
                // 设计稿：一个圆角 Panel 卡片包裹所有行，行间分隔线
                Column(
                    Modifier
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NceColors.Panel)
                ) {
                    // ★ 只剩四行（2026-12-16 精简，docs/14 §4）
                    // 删除的：练习数据（已内置自动导入）、播放偏好（与课文页重复）、
                    //           导入/导出（纯冗余）、下载管理（与课本页提示重复）
                    val rows = listOf(
                        "语音模型" to (if (state.asrDownloaded) "${state.asrModel} · 60MB" else "未下载"),
                        "AI 批改" to (if (state.llmConfigured) "已配置" else "未配置"),
                        "资源源" to "官方源",
                        "关于" to "译文为机器翻译，仅供参考"
                    )
                    rows.forEachIndexed { i, (label, value) ->
                        val onClick: () -> Unit = when (label) {
                            "语音模型" -> { { showAsrDialog = true } }
                            "AI 批改" -> { { showLlmDialog = true } }
                            "资源源" -> { { showCatalogDialog = true } }
                            "关于" -> { { showAboutDialog = true } }
                            else -> { {} }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onClick() }
                                .padding(horizontal = 15.dp, vertical = 14.dp)
                                .then(
                                    if (i < rows.size - 1) {
                                        // 设计稿：底部一条 1px 分隔线（不是四边框）
                                        Modifier.drawBehind {
                                            val y = size.height - 0.5f
                                            drawLine(
                                                color = NceColors.Rule,
                                                start = Offset(0f, y),
                                                end = Offset(size.width, y),
                                                strokeWidth = 1f
                                            )
                                        }
                                    } else Modifier
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, fontSize = 14.5.sp, color = NceColors.Ink)
                            Text(
                                "$value ›",
                                fontSize = 12.5.sp,
                                color = NceColors.Ink3
                            )
                        }
                    }
                }
                // 设计稿底部版权说明
                Text(
                    "中文译文由机器生成，仅供参考。\n资源版权归原作者所有。",
                    fontSize = 12.5.sp,
                    color = NceColors.Ink3,
                    lineHeight = 23.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
            }
        }

        // 三个弹窗（之前改卡片布局时误删，点击行没反应）
        if (showLlmDialog) {
            LlmKeyDialog(
                state = state,
                onDismiss = { showLlmDialog = false },
                onSave = { key, baseUrl, model ->
                    onSaveLlm(key, baseUrl, model)
                    showLlmDialog = false
                }
            )
        }
        if (showCatalogDialog) {
            TextInputDialog(
                title = "资源源",
                label = "catalog 地址",
                initial = state.catalogUrl,
                onDismiss = { showCatalogDialog = false },
                onConfirm = {
                    onSetCatalogUrl(it)
                    showCatalogDialog = false
                }
            )
        }
        if (showAboutDialog) {
            AboutDialog(onDismiss = { showAboutDialog = false })
        }
        if (showAsrDialog) {
            AsrModelDialog(
                state = state,
                onDismiss = { showAsrDialog = false },
                onDownload = {
                    showAsrDialog = false
                    onOpenAsr()
                },
                onSetModelUrl = onSetAsrModelUrl,
                onImportFromFile = onImportAsrFromFile
            )
        }
    }
}

/**
 * 语音模型。
 *
 * 下载失败的提示里写着「在设置里填自定义模型地址，也可从 Download 目录导入」，
 * 但之前设置页根本没有这个入口 —— 用户照着提示找不到地方。
 */
@Composable
private fun AsrModelDialog(
    state: SettingsUiState,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onSetModelUrl: (String) -> Unit,
    onImportFromFile: () -> Unit
) {
    var url by remember(state.asrModelUrl) { mutableStateOf(state.asrModelUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NceColors.Bg,
        title = { Text("语音模型", fontSize = 16.sp, color = NceColors.Ink) },
        text = {
            Column {
                Text(
                    if (state.asrDownloaded) {
                        "已就绪：${state.asrModel} · 60MB"
                    } else {
                        "还没下载。下载后「说」模式才能用。\n" +
                            "下载失败时可以自己填模型地址，或把\n" +
                            "ggml-base.en-q5_1.bin 放到 Download 目录。"
                    },
                    fontSize = 12.sp,
                    color = NceColors.Ink3,
                    lineHeight = 20.sp
                )
                DialogField("自定义模型地址（可留空）", url) { url = it }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    onSetModelUrl(url)
                    onDismiss()
                }) {
                    Text("保存地址", color = NceColors.Ink3, fontSize = 14.sp)
                }
                TextButton(onClick = onDownload) {
                    Text(
                        if (state.asrDownloaded) "重新下载" else "下载",
                        color = NceColors.Accent,
                        fontSize = 14.sp
                    )
                }
                // 下载失败时的兜底：从 Download 目录导入（docs/15 §5）
                TextButton(onClick = onImportFromFile) {
                    Text("从文件导入", color = NceColors.Ink2, fontSize = 14.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = NceColors.Ink3, fontSize = 14.sp)
            }
        }
    )
}

/** 关于 */
@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NceColors.Bg,
        title = { Text("关于", fontSize = 16.sp, color = NceColors.Ink) },
        text = {
            Column {
                Text("readout", fontSize = 13.5.sp, color = NceColors.Ink)
                Text(
                    "课文与练习资源来自公开网络站点，版权归原作者所有。\n\n" +
                        "中文译文由机器生成，仅供参考。\n\n" +
                        "录音只保存在本机，不上传。\n" +
                        "配置 AI 批改后，题目生成与批改会发送到你的 API 服务。",
                    fontSize = 12.sp,
                    color = NceColors.Ink3,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("好", color = NceColors.Accent, fontSize = 14.sp)
            }
        }
    )
}

@Composable
private fun LlmKeyDialog(
    state: SettingsUiState,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var key by remember { mutableStateOf(state.llmKey) }
    var baseUrl by remember { mutableStateOf(state.llmBaseUrl) }
    var model by remember { mutableStateOf(state.llmModel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NceColors.Bg,
        title = { Text("AI 批改配置", fontSize = 16.sp, color = NceColors.Ink) },
        text = {
            Column {
                Text(
                    "填自己的 API key（存本地，不上传）。没有 key 时批改降级为显示参考答案。",
                    fontSize = 12.sp,
                    color = NceColors.Ink3,
                    lineHeight = 18.sp
                )
                DialogField("API Key", key) { key = it }
                DialogField("Base URL", baseUrl) { baseUrl = it }
                DialogField("模型", model) { model = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(key, baseUrl, model) }) {
                Text("保存", color = NceColors.Accent, fontSize = 14.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = NceColors.Ink3, fontSize = 14.sp)
            }
        }
    )
}

@Composable
private fun DialogField(label: String, value: String, onChange: (String) -> Unit) {
    Column(Modifier.padding(top = 10.dp)) {
        Text(label, fontSize = 11.sp, color = NceColors.Ink3)
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(NceColors.Panel)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                textStyle = TextStyle(fontSize = 13.sp, color = NceColors.Ink),
                cursorBrush = SolidColor(NceColors.Accent),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) Text("未设置", fontSize = 13.sp, color = NceColors.Ink3)
                    inner()
                }
            )
        }
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NceColors.Bg,
        title = { Text(title, fontSize = 16.sp, color = NceColors.Ink) },
        text = { DialogField(label, value) { value = it } },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) {
                Text("保存", color = NceColors.Accent, fontSize = 14.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = NceColors.Ink3, fontSize = 14.sp)
            }
        }
    )
}
