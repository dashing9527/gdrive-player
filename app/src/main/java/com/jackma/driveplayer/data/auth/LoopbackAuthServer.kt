package com.jackma.driveplayer.data.auth

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException

class LoopbackAuthServer {
    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    var port: Int = 0
        private set

    suspend fun start(): Int = withContext(Dispatchers.IO) {
        stop()
        val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply {
            soTimeout = ACCEPT_POLL_MS
        }
        serverSocket = socket
        port = socket.localPort
        port
    }

    suspend fun awaitAuthResult(timeoutMs: Long = 180_000L): Uri? = withContext(Dispatchers.IO) {
        val socket = serverSocket ?: return@withContext null
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            while (isActive && !socket.isClosed && System.currentTimeMillis() < deadline) {
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: SocketException) {
                    return@withContext null
                }

                client.use { conn ->
                    conn.soTimeout = 5_000
                    val reader = BufferedReader(InputStreamReader(conn.getInputStream()))
                    val requestLine = reader.readLine().orEmpty()
                    val path = requestLine.split(" ").getOrNull(1).orEmpty()
                    val uri = Uri.parse("http://127.0.0.1:$port$path")

                    val isAuthCallback = uri.getQueryParameter("code") != null ||
                        uri.getQueryParameter("error") != null

                    if (isAuthCallback) {
                        writeHtmlResponse(conn.getOutputStream(), 200, "OK", SUCCESS_HTML)
                        return@withContext uri
                    } else {
                        writeHtmlResponse(conn.getOutputStream(), 404, "Not Found", NOT_FOUND_HTML)
                    }
                }
            }
            null
        } finally {
            stop()
        }
    }

    fun stop() {
        val socket = serverSocket
        serverSocket = null
        try {
            socket?.close()
        } catch (_: Exception) {
            // Ignore close errors
        }
    }

    private fun writeHtmlResponse(
        output: java.io.OutputStream,
        statusCode: Int,
        reason: String,
        body: String
    ) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode $reason\r\n")
            append("Content-Type: text/html; charset=UTF-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(headers.toByteArray(Charsets.US_ASCII))
        output.write(bodyBytes)
        output.flush()
    }

    companion object {
        private const val ACCEPT_POLL_MS = 1_000

        private const val SUCCESS_HTML = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <meta http-equiv="refresh" content="0;url=gdriveplayer://auth-done" />
  <title>授权完成</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, sans-serif; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; background: #121212; color: #f5f5f5; }
    .card { text-align: center; padding: 32px 24px; border-radius: 16px; background: #1e1e1e; max-width: 320px; width: 90%; }
    h2 { margin: 0 0 12px; font-size: 20px; }
    p { margin: 0 0 24px; color: #b3b3b3; font-size: 14px; }
    a.btn { display: inline-block; padding: 12px 24px; border-radius: 10px; background: #4c8bf5; color: #fff; text-decoration: none; font-weight: 600; }
  </style>
</head>
<body>
  <div class="card">
    <h2>Google 授权已完成</h2>
    <p>正在返回 GDrive Player，如未自动跳转请点击下方按钮。</p>
    <a class="btn" href="gdriveplayer://auth-done">返回 GDrive Player</a>
  </div>
</body>
</html>"""

        private const val NOT_FOUND_HTML = "<html><body>404 Not Found</body></html>"
    }
}
