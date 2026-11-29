package com.morningbrief.core.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.morningbrief.core.database.DownloadEntity
import com.morningbrief.core.model.DownloadedEpisode
import com.morningbrief.core.model.Episode
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * T06369：单集/批量下载、断点续传、仅 Wi-Fi、空间预检与索引对账。
 * 下载文件落在 app 私有 files/downloads，Room 只存索引；失败时不保留半文件。
 */
class DownloadManager(
    private val context: Context,
    private val repository: ContentRepository,
    private val settingsRepository: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val jobs = ConcurrentHashMap<String, Job>()
    private val episodeLocks = ConcurrentHashMap<String, Mutex>()

    /**
     * 删除竞态墓碑：delete 先登记再取消协程，downloadBatch 在 join 后据此丢弃
     * 刚刚被删除的集，避免批量结果读到 delete 删除记录前的瞬时快照。
     */
    private val deletedEpisodes = ConcurrentHashMap.newKeySet<String>()

    /** 配额检查 + 占位写入必须原子化，避免两个不同 episode 并发启动时同时通过检查。 */
    private val quotaMutex = Mutex()

    private fun lockFor(episodeId: String): Mutex =
        episodeLocks.computeIfAbsent(episodeId) { Mutex() }

    private suspend fun downloadWithLock(episodeId: String) {
        lockFor(episodeId).withLock { download(episodeId) }
    }

    fun enqueue(episodeId: String) {
        if (jobs[episodeId]?.isActive == true) return
        deletedEpisodes.remove(episodeId)
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                downloadWithLock(episodeId)
            } finally {
                currentCoroutineContext()[Job]?.let { current -> jobs.remove(episodeId, current) }
            }
        }
        jobs[episodeId] = job
        job.start()
    }

    fun enqueueAll(episodeIds: List<String>) {
        episodeIds.forEach(::enqueue)
    }

    /**
     * T06565：WorkManager 晨间离线包使用的前台可等待批量下载。
     * 外部批量下载也注册到 [jobs] 并复用 per-episode [Mutex]，
     * 保证 UI 的删除/暂停/重试不会与 Worker 写同一集。
     */
    suspend fun downloadBatch(episodeIds: List<String>): List<DownloadedEpisode> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            episodeIds.distinct().mapNotNull { episodeId ->
                coroutineScope {
                    val existing = jobs[episodeId]
                    if (existing?.isActive == true) {
                        existing.join()
                    } else {
                        deletedEpisodes.remove(episodeId)
                        val job = launch(start = CoroutineStart.LAZY) {
                            try {
                                downloadWithLock(episodeId)
                            } finally {
                                currentCoroutineContext()[Job]?.let { current ->
                                    jobs.remove(episodeId, current)
                                }
                            }
                        }
                        jobs[episodeId] = job
                        job.start()
                        job.join()
                        jobs.remove(episodeId, job)
                    }
                    if (deletedEpisodes.contains(episodeId)) {
                        null
                    } else {
                        repository.downloadRecord(episodeId)?.let { record ->
                            DownloadedEpisode(
                                episodeId = record.episodeId,
                                state = record.state,
                                bytes = record.bytes,
                                totalBytes = record.totalBytes,
                                localUri = record.localUri,
                                error = record.error,
                            )
                        }
                    }
                }
            }
        }

    fun pause(episodeId: String) {
        val job = jobs.remove(episodeId) ?: return
        scope.launch(Dispatchers.IO) {
            // 先等下载协程真正退出，再写 PAUSED，避免暂停态被后续进度覆盖。
            job.cancelAndJoin()
            lockFor(episodeId).withLock {
                val record = repository.downloadRecord(episodeId) ?: return@withLock
                if (record.state == "DOWNLOADING" || record.state == "QUEUED") {
                    repository.updateDownloadState(episodeId, "PAUSED", record.bytes)
                }
            }
        }
    }

    fun isActive(episodeId: String): Boolean = jobs[episodeId]?.isActive == true

    suspend fun delete(episodeId: String) {
        // 删除必须等待写入协程退出并拿到同一把 episode 锁，否则 RandomAccessFile
        // 可能在记录删除后继续写回 .part/target。
        deletedEpisodes.add(episodeId)
        jobs.remove(episodeId)?.cancelAndJoin()
        lockFor(episodeId).withLock {
            fileFor(episodeId).delete()
            partFor(episodeId).delete()
            repository.removeDownloadRecord(episodeId)
        }
    }

    /** 删除全部下载；先 cancel+join 所有任务，再清理文件和索引。 */
    suspend fun deleteAllAndJoin() = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val active = jobs.values.toList()
        jobs.keys.toList().forEach { deletedEpisodes.add(it) }
        jobs.clear()
        active.forEach { it.cancelAndJoin() }
        repository.allDownloadRecords().forEach { record ->
            deletedEpisodes.add(record.episodeId)
            repository.removeDownloadRecord(record.episodeId)
        }
        File(context.filesDir, "downloads").listFiles()?.forEach { file ->
            file.deleteRecursively()
        }
    }

    /** 索引对账：完成态却找不到文件时标记为 FAILED，避免离线播放指向不存在的 URI。 */
    suspend fun reconcile() {
        repository.allDownloadRecords().forEach { record ->
            if (record.state == "COMPLETED") {
                val file = record.localUri?.let { Uri.parse(it).path }?.let(::File) ?: fileFor(record.episodeId)
                if (!file.exists() || file.length() == 0L) {
                    repository.updateDownloadState(
                        record.episodeId,
                        "FAILED",
                        0L,
                        "ERR_FILE_MISSING|已下载文件被系统清理，请重新下载",
                    )
                }
            }
        }
    }

    /** 进程重建后，把上次仍在进行/排队的下载重新入队；用户主动暂停的 PAUSED 不复活。 */
    suspend fun resumePending() {
        repository.allDownloadRecords()
            .filter { it.state == "QUEUED" || it.state == "DOWNLOADING" }
            .forEach { enqueue(it.episodeId) }
    }

    suspend fun localUriFor(episodeId: String): String? {
        val record = repository.downloadRecord(episodeId) ?: return null
        if (record.state != "COMPLETED") return null
        val path = record.localUri?.let { Uri.parse(it).path } ?: return null
        return if (File(path).exists()) record.localUri else null
    }

    private suspend fun download(episodeId: String) {
        val episode = repository.episode(episodeId) ?: return
        val existing = repository.downloadRecord(episodeId)
        val settings = settingsRepository.current()
        if (settings.wifiOnlyDownload && !isUnmeteredNetwork()) {
            fail(episodeId, "ERR_WIFI_REQUIRED|已开启仅 Wi-Fi 下载，请连接 Wi-Fi 后重试")
            return
        }
        if (!networkAvailable() && !episode.audioUrl.startsWith("asset://")) {
            fail(episodeId, "ERR_NETWORK_OFFLINE|网络不可用，请检查网络")
            return
        }

        val target = fileFor(episodeId)
        val part = partFor(episodeId)
        target.parentFile?.mkdirs()
        val estimated = existing?.totalBytes?.takeIf { it > 0 }
            ?: if (episode.audioUrl.startsWith("asset://")) assetSize(episode.audioUrl) else 8L * 1024 * 1024
        val required = (estimated * 1.2).toLong()
        if ((part.parentFile?.usableSpace ?: 0L) < required) {
            fail(episodeId, "ERR_SPACE|存储空间不足，需要约 ${formatBytes(required)}")
            return
        }

        val reserved = quotaMutex.withLock {
            val completed = repository.completedDownloadBytes()
            val otherReserved = repository.allDownloadRecords()
                .filter {
                    it.episodeId != episodeId &&
                        it.state in setOf("QUEUED", "DOWNLOADING", "PAUSED")
                }
                .sumOf { record -> record.totalBytes.takeIf { it > 0L } ?: record.bytes }
            val currentBytes = repository.downloadRecord(episodeId)?.bytes ?: 0L
            val quotaLeft = downloadQuotaLeftBytes(
                limitBytes = settings.downloadLimitBytes,
                completedBytes = completed,
                reservedBytes = otherReserved,
                currentBytes = currentBytes,
            )
            if (quotaLeft < estimated) {
                false
            } else {
                repository.saveDownloadRecord(
                    DownloadEntity(
                        episodeId = episodeId,
                        state = "DOWNLOADING",
                        bytes = part.takeIf { it.exists() }?.length() ?: 0L,
                        totalBytes = estimated,
                        localUri = null,
                        quality = existing?.quality ?: "standard",
                        error = null,
                        createdAt = existing?.createdAt?.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                true
            }
        }
        if (!reserved) {
            fail(episodeId, "ERR_QUOTA|已超过下载配额，可在设置中清理或调高上限")
            return
        }

        try {
            val total = when {
                episode.audioUrl.startsWith("asset://") -> copyAsset(episode, part)
                episode.audioUrl.startsWith("file://") -> copyFile(episode, part)
                else -> downloadHttp(episode, part, episodeId, settings.wifiOnlyDownload)
            }
            require(part.length() > 0) { "empty file" }
            currentCoroutineContext().ensureActive()
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            currentCoroutineContext().ensureActive()
            repository.saveDownloadRecord(
                DownloadEntity(
                    episodeId = episodeId,
                    state = "COMPLETED",
                    bytes = target.length(),
                    totalBytes = total.takeIf { it > 0 } ?: target.length(),
                    localUri = Uri.fromFile(target).toString(),
                    quality = "standard",
                    error = null,
                    createdAt = existing?.createdAt?.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        } catch (cancel: CancellationException) {
            // 暂停/删除由调用方写状态；这里不删 .part，保证继续下载能断点续传。
            throw cancel
        } catch (error: Exception) {
            part.delete()
            val code = when {
                error is WifiPolicyException -> "ERR_WIFI_REQUIRED|网络已切换为非 Wi-Fi，已停止下载"
                error.message?.contains("404") == true -> "ERR_HTTP_404|内容已下架，请稍后重试"
                error is java.net.SocketTimeoutException -> "ERR_TIMEOUT|下载超时，请重试"
                error is java.net.UnknownHostException -> "ERR_NETWORK|无法连接服务器，请检查网络"
                else -> "ERR_IO|下载失败：${error.message.orEmpty().take(80)}"
            }
            fail(episodeId, code)
        }
    }

    private suspend fun copyAsset(episode: Episode, part: File): Long {
        val assetPath = episode.audioUrl.removePrefix("asset:///")
        context.assets.open(assetPath).use { input ->
            part.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        return part.length()
    }

    private suspend fun copyFile(episode: Episode, part: File): Long {
        val source = File(Uri.parse(episode.audioUrl).path ?: error("bad file uri"))
        source.copyTo(part, overwrite = true)
        return part.length()
    }

    private suspend fun downloadHttp(
        episode: Episode,
        part: File,
        episodeId: String,
        wifiOnlyDownload: Boolean,
    ): Long {
        val existingBytes = part.takeIf { it.exists() }?.length() ?: 0L
        val connection = (URL(episode.audioUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept-Encoding", "identity")
            if (existingBytes > 0) setRequestProperty("Range", "bytes=$existingBytes-")
        }
        try {
            val response = connection.responseCode
            if (response !in 200..299) error("HTTP $response")
            val append = response == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0
            val contentLength = connection.contentLengthLong.takeIf { it > 0 } ?: 0L
            val total = if (append) existingBytes + contentLength else contentLength
            repository.saveDownloadRecord(
                DownloadEntity(
                    episodeId = episodeId,
                    state = "DOWNLOADING",
                    bytes = existingBytes,
                    totalBytes = total,
                    localUri = null,
                    quality = "standard",
                    error = null,
                    createdAt = repository.downloadRecord(episodeId)?.createdAt?.takeIf { it > 0L }
                        ?: System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            RandomAccessFile(part, "rw").use { file ->
                if (!append) file.setLength(0)
                file.seek(if (append) existingBytes else 0L)
                var written = if (append) existingBytes else 0L
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (wifiOnlyDownload && !isUnmeteredNetwork()) {
                            throw WifiPolicyException()
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        file.write(buffer, 0, read)
                        written += read
                        if (written % (256L * 1024) < 64L * 1024) {
                            repository.updateDownloadProgress(episodeId, written)
                        }
                    }
                }
            }
            return total
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun fail(episodeId: String, code: String) {
        val existing = repository.downloadRecord(episodeId)
        repository.saveDownloadRecord(
            DownloadEntity(
                episodeId = episodeId,
                state = "FAILED",
                bytes = 0L,
                totalBytes = existing?.totalBytes ?: 0L,
                localUri = null,
                quality = existing?.quality ?: "standard",
                error = code,
                createdAt = existing?.createdAt?.takeIf { it > 0L } ?: System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun fileFor(episodeId: String): File =
        File(context.filesDir, "downloads/${safeName(episodeId)}.bin")

    private fun partFor(episodeId: String): File =
        File(context.filesDir, "downloads/${safeName(episodeId)}.bin.part")

    private fun safeName(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun assetSize(uri: String): Long = runCatching {
        context.assets.openFd(uri.removePrefix("asset:///")).use { it.length }
    }.getOrDefault(640_044L)

    private fun networkAvailable(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun isUnmeteredNetwork(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private class WifiPolicyException : IOException("Wi-Fi policy changed during download")

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> "%.1fGB".format(bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> "%.1fMB".format(bytes / (1024.0 * 1024))
        else -> "${bytes / 1024}KB"
    }
}
