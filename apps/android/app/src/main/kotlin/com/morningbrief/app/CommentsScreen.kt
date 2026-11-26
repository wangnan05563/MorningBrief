package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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

@Composable
fun CommentsScreen(
    episodeId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember { CommentStore(context) }
    var comments by remember { mutableStateOf(store.load(episodeId)) }
    var page by remember { mutableStateOf(1) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    val visible = comments.take(page * PAGE_SIZE)

    Column(modifier = Modifier.fillMaxSize().testTag("comments-screen")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("返回") }
            Column {
                Text("评论", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${comments.size} 条 · 每页 $PAGE_SIZE 条 · 本地原型",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = MorningBriefSpacing.lg),
        ) {
            items(visible, key = { it.id }) { comment ->
                CommentCard(
                    comment = comment,
                    onLike = { comments = store.toggleLike(episodeId, comment.id) },
                    onDelete = { pendingDelete = comment.id },
                )
            }
            if (visible.size < comments.size) {
                item {
                    TextButton(
                        onClick = { page += 1 },
                        modifier = Modifier.fillMaxWidth().testTag("comments-load-more"),
                    ) { Text("加载更多（剩余 ${comments.size - visible.size}）") }
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it; error = null },
                modifier = Modifier.fillMaxWidth().testTag("comment-input"),
                placeholder = { Text("友善发言，敏感词会被本地拦截（1–200 字）") },
                maxLines = 3,
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = {
                    store.add(episodeId, draft).fold(
                        onSuccess = { comment ->
                            comments = listOf(comment) + comments
                            draft = ""
                            page = 1
                        },
                        onFailure = { error = it.message },
                    )
                },
                modifier = Modifier.fillMaxWidth().testTag("comment-publish"),
            ) { Text("发布") }
        }
    }

    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这条评论？") },
            text = { Text("删除后不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    store.delete(episodeId, pendingDelete.orEmpty())
                    comments = store.load(episodeId)
                    pendingDelete = null
                }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun CommentCard(comment: LocalComment, onLike: () -> Unit, onDelete: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("comment-${comment.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(MorningBriefSpacing.md), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(comment.author, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(formatCommentTime(comment.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(comment.text, style = MaterialTheme.typography.bodyMedium)
            Row {
                TextButton(onClick = onLike, modifier = Modifier.testTag("like-${comment.id}")) {
                    Text(if (comment.liked) "已赞 ${comment.likes}" else "赞 ${comment.likes}")
                }
                if (comment.mine) {
                    TextButton(onClick = onDelete, modifier = Modifier.testTag("delete-${comment.id}")) { Text("删除") }
                }
            }
        }
    }
}

private fun formatCommentTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))

private const val PAGE_SIZE = 5
