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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.morningbrief.core.network.CommentDto
import com.morningbrief.core.designsystem.MorningBriefSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun CommentsScreen(
    episodeId: String,
    container: AppDataContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember { CommentStore(context) }
    val scope = rememberCoroutineScope()
    var comments by remember { mutableStateOf(emptyList<LocalComment>()) }
    var page by remember { mutableStateOf(1) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var remote by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val visible = comments.take(page * PAGE_SIZE)
    val episodeIdInt = episodeId.toIntOrNull()

    LaunchedEffect(episodeId) {
        loading = true
        val remoteList = if (episodeIdInt != null) container.loadComments(episodeIdInt) else null
        remote = remoteList != null
        comments = remoteList?.list?.map(::toLocalComment) ?: store.load(episodeId)
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize().testTag("comments-screen")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("返回") }
            Column {
                Text("评论", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    if (loading) "加载中…" else {
                        val source = if (remote) "服务端" else "本地缓存"
                        "${comments.size} 条 · 每页 $PAGE_SIZE 条 · $source"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            contentPadding = PaddingValues(horizontal = MorningBriefSpacing.lg),
        ) {
            items(visible, key = { it.id }) { comment ->
                CommentCard(
                    comment = comment,
                    onLike = {
                        val remoteId = comment.id.toIntOrNull()
                        if (!remote || remoteId == null) {
                            comments = store.toggleLike(episodeId, comment.id)
                        } else {
                            scope.launch {
                                container.likeComment(remoteId, liked = !comment.liked).fold(
                                    onSuccess = { result ->
                                        comments = comments.map {
                                            if (it.id == comment.id) {
                                                it.copy(liked = result.liked, likes = result.likeCount)
                                            } else it
                                        }
                                    },
                                    onFailure = { error = it.message },
                                )
                            }
                        }
                    },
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
                placeholder = { Text("友善发言，服务端会拦截敏感词（1–200 字）") },
                maxLines = 3,
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = {
                    val trimmed = draft.trim()
                    if (episodeIdInt == null) {
                        error = "节目 ID 无效，无法发布"
                        return@Button
                    }
                    scope.launch {
                        container.addComment(episodeIdInt, trimmed).fold(
                            onSuccess = { dto ->
                                comments = listOf(toLocalComment(dto)) + comments
                                draft = ""
                                page = 1
                                remote = true
                            },
                            onFailure = { error = it.message },
                        )
                    }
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
                    val id = pendingDelete.orEmpty()
                    val remoteId = id.toIntOrNull()
                    if (!remote || remoteId == null) {
                        store.delete(episodeId, id)
                        comments = comments.filterNot { it.id == id }
                        pendingDelete = null
                    } else {
                        scope.launch {
                            container.deleteComment(remoteId).fold(
                                onSuccess = {
                                    comments = comments.filterNot { it.id == id }
                                    pendingDelete = null
                                },
                                onFailure = {
                                    error = it.message
                                    pendingDelete = null
                                },
                            )
                        }
                    }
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

private fun toLocalComment(dto: CommentDto): LocalComment = LocalComment(
    id = dto.id.toString(),
    episodeId = dto.episodeId.toString(),
    author = dto.userName,
    text = dto.content,
    likes = dto.likeCount,
    liked = dto.liked,
    mine = dto.mine,
    createdAt = parseCommentTime(dto.createdAt),
)

private fun parseCommentTime(value: String?): Long {
    if (value.isNullOrBlank()) return System.currentTimeMillis()
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).parse(value)?.time
    }.getOrNull() ?: System.currentTimeMillis()
}

private fun formatCommentTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))

private const val PAGE_SIZE = 5
