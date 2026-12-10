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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.MorningBriefSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon

private val feedbackCategories = listOf("内容错误", "播放问题", "功能建议", "其他")

@Composable
fun FeedbackScreen(container: AppDataContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("feedback_local", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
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
                MBIconAction(
                    icon = MBIcon.Back,
                    contentDescription = "返回",
                    onClick = onBack,
                )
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
                    MBIconAction(
                        icon = MBIcon.Send,
                        contentDescription = "提交反馈",
                        onClick = {
                            val trimmed = text.trim()
                            if (trimmed.length < 10) {
                                message = "请至少填写 10 个字（与服务端校验一致）"
                            } else {
                                scope.launch {
                                    val contactValue = contact.trim().ifBlank { null }
                                    container.submitFeedback(category, trimmed, contactValue).fold(
                                        onSuccess = { feedbackId ->
                                            val record = FeedbackRecord(
                                                id = feedbackId,
                                                category = category,
                                                text = trimmed,
                                                contact = contact.trim(),
                                                createdAt = System.currentTimeMillis(),
                                                synced = true,
                                            )
                                            records = listOf(record) + records
                                            saveFeedback(prefs, records)
                                            text = ""
                                            contact = ""
                                            message = "已提交反馈 ${record.id}"
                                        },
                                        onFailure = { error ->
                                            val record = FeedbackRecord(
                                                id = "FB-${System.currentTimeMillis().toString().takeLast(6)}",
                                                category = category,
                                                text = trimmed,
                                                contact = contact.trim(),
                                                createdAt = System.currentTimeMillis(),
                                                synced = false,
                                            )
                                            records = listOf(record) + records
                                            saveFeedback(prefs, records)
                                            text = ""
                                            contact = ""
                                            message = "已保存到本机，服务端提交失败：${error.message}"
                                        },
                                    )
                                }
                            }
                        },
                        style = MBIconActionStyle.Pill,
                        modifier = Modifier.fillMaxWidth(),
                        testTagName = "feedback-submit",
                    )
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
                        Text("${record.id} · ${record.category} · ${if (record.synced) "已提交" else "待上传"}", fontWeight = FontWeight.SemiBold)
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
                "边界：不含截图附件（P1）；在线时提交到服务端，离线失败会保留本机待上传记录。",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class FeedbackRecord(
    val id: String,
    val category: String,
    val text: String,
    val contact: String,
    val createdAt: Long,
    val synced: Boolean,
)

private fun loadFeedback(prefs: android.content.SharedPreferences): List<FeedbackRecord> =
    prefs.getString("records", null)?.split("\n")?.mapNotNull { line ->
        val parts = line.split("\u001F")
        if (parts.size < 5) null else FeedbackRecord(
            id = parts[0],
            category = parts[1],
            text = parts[2],
            contact = parts[3],
            createdAt = parts[4].toLongOrNull() ?: 0L,
            synced = parts.getOrNull(5) == "1",
        )
    }.orEmpty()

private fun saveFeedback(prefs: android.content.SharedPreferences, records: List<FeedbackRecord>) {
    prefs.edit().putString("records", records.joinToString("\n") {
        listOf(
            it.id,
            it.category,
            it.text.replace("\n", " ").replace("\u001F", " "),
            it.contact,
            it.createdAt.toString(),
            if (it.synced) "1" else "0",
        ).joinToString("\u001F")
    }).apply()
}

private fun formatFeedbackTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
