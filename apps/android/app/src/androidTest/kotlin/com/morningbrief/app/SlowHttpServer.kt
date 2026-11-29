package com.morningbrief.app

import java.io.Closeable
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.math.min

/**
 * 测试专用慢速 HTTP 服务：分块发送并 sleep，让 batch 下载稳定停在 DOWNLOADING 态，
 * 用于验证 delete/enqueue 的 cancel+join 与不复活。
 */
internal class SlowHttpServer(
    private val totalBytes: Int = 2 * 1024 * 1024,
    private val chunkBytes: Int = 8 * 1024,
    private val chunkDelayMs: Long = 30L,
) : Closeable {
    private val server = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
    private val workers = mutableListOf<Thread>()

    @Volatile
    private var closed = false

    val port: Int = server.localPort

    init {
        thread(start = true, isDaemon = true, name = "slow-http-accept") {
            while (!closed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                val worker = thread(start = true, isDaemon = true, name = "slow-http-client") {
                    serve(socket)
                }
                synchronized(workers) { workers += worker }
            }
        }
    }

    fun url(path: String = "/slow.wav"): String = "http://127.0.0.1:$port$path"

    private fun serve(socket: Socket) {
        try {
            socket.use { client ->
                client.soTimeout = 2_000
                client.getInputStream().read(ByteArray(4096))
                val output = client.getOutputStream()
                output.write(
                    (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: audio/wav\r\n" +
                            "Content-Length: $totalBytes\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(),
                )
                output.flush()
                var remaining = totalBytes
                val chunk = ByteArray(min(chunkBytes, totalBytes))
                while (remaining > 0 && !closed) {
                    val count = min(chunk.size, remaining)
                    output.write(chunk, 0, count)
                    output.flush()
                    remaining -= count
                    Thread.sleep(chunkDelayMs)
                }
            }
        } catch (_: IOException) {
            // 客户端 cancel/delete 后会断连，属于预期。
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    override fun close() {
        closed = true
        try {
            server.close()
        } catch (_: IOException) {
        }
        synchronized(workers) {
            workers.forEach { it.interrupt() }
            workers.clear()
        }
    }
}
