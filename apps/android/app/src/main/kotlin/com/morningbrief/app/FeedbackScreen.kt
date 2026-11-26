package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.morningbrief.core.designsystem.MorningBriefSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val feedbackCategories = listOf("内容错误", "播放问题", "功能建议", "其他")

@Composable
fun FeedbackScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("feedback_local", android.content.Context.MODE_PRIVATE) }
    var records by remember { mutableStateOf(loadFeedback(prefs)) }
    var category by remember { mutableStateOf(feedbackCategories.first()) }
    var text by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("feedback-screen"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("返回") }
                Text("意见反馈", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(MorningBriefSpacing.md), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    Text("反馈分类", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                        feedbackCategories.forEach { item ->
                            FilterChip(
                                selected = category == item,
                                onClick = { category = item },
                                label = { Text(item) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; message = null },
                        modifier = Modifier.fillMaxWidth().testTag("feedback-input"),
                        placeholder = { Text("请描述问题或建议（至少 5 个字）") },
                        maxLines = 5,
                    )
                    OutlinedTextField(
                        value = contact,
                        onValueChange = { contact = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("联系方式（可选，便于回访）") },
                        singleLine = true,
                    )
                    Button(
                        onClick = {
                            val trimmed = text.trim()
                            message = when {
                                trimmed.length < 5 -> "请至少填写 5 个字"
                                else -> {
                                    val record = FeedbackRecord(
                                        id = "FB-${System.currentTimeMillis().toString().takeLast(6)}",
                                        category = category,
                                        text = trimmed,
                                        contact = contact.trim(),
                                        createdAt = System.currentTimeMillis(),
                                    )
                                    records = listOf(record) + records
                                    saveFeedback(prefs, records)
                                    text = ""
                                    contact = ""
                                    "已记录反馈 ${record.id}（本地待上传，后端接入后自动提交）"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("feedback-submit"),
                    ) { Text("提交反馈") }
                    message?.let {
                        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Text(
                "历史反馈（本机）",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (records.isEmpty()) {
            item {
                Text(
                    "还没有提交过反馈。",
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(records, key = { it.id }) { record ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
                        Text("${record.id} · ${record.category}", fontWeight = FontWeight.SemiBold)
                        Text(record.text, style = MaterialTheme.typography.bodySmall)
                        Text(
                            formatFeedbackTime(record.createdAt) + if (record.contact.isBlank()) "" else " · ${record.contact}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Text(
                "边界：不含截图附件（P1）；当前仅本地保存，未上传服务端。",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class FeedbackRecord(val id: String, val category: String, val text: String, val contact: String, val createdAt: Long)

private fun loadFeedback(prefs: android.content.SharedPreferences): List<FeedbackRecord> =
    prefs.getString("records", null)?.split("\n")?.mapNotNull { line ->
        val parts = line.split("\u001F")
        if (parts.size < 5) null else FeedbackRecord(parts[0], parts[1], parts[2], parts[3], parts[4].toLongOrNull() ?: 0L)
    }.orEmpty()

private fun saveFeedback(prefs: android.content.SharedPreferences, records: List<FeedbackRecord>) {
    prefs.edit().putString("records", records.joinToString("\n") {
        listOf(it.id, it.category, it.text.replace("\n", " ").replace("\u001F", " "), it.contact, it.createdAt.toString())
            .joinToString("\u001F")
    }).apply()
}

private fun formatFeedbackTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
