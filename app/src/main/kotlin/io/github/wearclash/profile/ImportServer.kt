package io.github.wearclash.profile

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * 只在「导入配置」页面打开时运行的局域网小网页：手机和手表连同一个 Wi‑Fi，
 * 手机浏览器打开地址，粘贴订阅链接或 YAML 提交，手表收到后下载、校验、保存。
 *
 * 地址里带一段随机口令，同一网络里的其他人猜不到；离开页面就关掉。
 */
class ImportServer(
    private val ctx: Context,
    private val onResult: (String) -> Unit,
) {
    val token: String = ByteArray(6).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }

    private var server: ServerSocket? = null
    private var job: Job? = null

    var port: Int = 0
        private set

    fun start(scope: CoroutineScope) {
        val s = runCatching { ServerSocket(PORT_PREFERRED) }.getOrElse { ServerSocket(0) }
        server = s
        port = s.localPort
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val sock = runCatching { s.accept() }.getOrNull() ?: break
                launch { runCatching { handle(sock) }; runCatching { sock.close() } }
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        job?.cancel()
    }

    /** 手表 Wi‑Fi 的 IPv4 地址；没连 Wi‑Fi 时返回 null。 */
    fun wifiAddress(): String? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            ) continue
            val lp = cm.getLinkProperties(n) ?: continue
            lp.linkAddresses.map { it.address }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.let { return it.hostAddress }
        }
        return null
    }

    fun url(): String? = wifiAddress()?.let { "http://$it:$port/$token" }

    private fun handle(sock: Socket) {
        sock.soTimeout = 15_000
        val input = BufferedInputStream(sock.getInputStream())
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val path = parts[1].substringBefore('?')
        var length = 0
        while (true) {
            val h = readLine(input) ?: return
            if (h.isEmpty()) break
            val (k, v) = h.split(":", limit = 2).let { it[0].trim().lowercase() to it.getOrElse(1) { "" }.trim() }
            if (k == "content-length") length = v.toIntOrNull() ?: 0
        }
        if (path != "/$token" && path != "/$token/") {
            respond(sock, 404, "<p>地址不对，请扫手表上的二维码。</p>")
            return
        }
        when (method) {
            "GET" -> respond(sock, 200, FORM)
            "POST" -> {
                if (length <= 0 || length > MAX_BODY) {
                    respond(sock, 413, "<p>内容为空或太大。</p>"); return
                }
                val body = ByteArray(length)
                var read = 0
                while (read < length) {
                    val n = input.read(body, read, length - read)
                    if (n < 0) break
                    read += n
                }
                val fields = String(body, 0, read, Charsets.UTF_8).split("&").associate {
                    val kv = it.split("=", limit = 2)
                    URLDecoder.decode(kv[0], "UTF-8") to URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
                }
                val url = fields["url"]?.trim().orEmpty()
                val yaml = fields["yaml"].orEmpty()
                val result = runBlocking {
                    when {
                        url.isNotEmpty() -> ProfileStore.importUrl(ctx, url)
                        yaml.isNotBlank() -> ProfileStore.importYaml(ctx, yaml)
                        else -> Result.failure(IllegalArgumentException("没有填内容"))
                    }
                }
                val msg = result.fold({ it }, { "导入失败：${it.message}" })
                onResult(msg)
                respond(sock, 200, "<p>${escape(msg)}</p><p><a href=\"/$token\">返回</a></p>")
            }
            else -> respond(sock, 405, "<p>不支持</p>")
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 8192) return null
        }
        return out.toString("UTF-8")
    }

    private fun respond(sock: Socket, code: Int, html: String) {
        val page = "<!doctype html><html><head><meta charset=utf-8>" +
            "<meta name=viewport content=\"width=device-width,initial-scale=1\">" +
            "<title>WearClash 导入配置</title><style>$CSS</style></head><body>$html</body></html>"
        val bytes = page.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        sock.getOutputStream().apply {
            write(head.toByteArray(Charsets.US_ASCII)); write(bytes); flush()
        }
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    companion object {
        private const val PORT_PREFERRED = 8964
        private const val MAX_BODY = 4 * 1024 * 1024
        private const val CSS = "body{font-family:system-ui,sans-serif;max-width:560px;margin:24px auto;padding:0 16px}" +
            "input,textarea{width:100%;box-sizing:border-box;font-size:16px;padding:8px;margin:6px 0}" +
            "textarea{height:180px;font-family:monospace}button{font-size:16px;padding:10px 18px}"
        private const val FORM = "<h2>给手表导入配置</h2>" +
            "<form method=post><p>订阅链接（Clash / mihomo 格式）</p>" +
            "<input name=url placeholder=\"https://...\" autocomplete=off>" +
            "<p>或者直接粘贴 YAML 配置</p><textarea name=yaml></textarea>" +
            "<p><button type=submit>发送到手表</button></p></form>" +
            "<p>提交后手表会自己下载订阅并检查格式，结果会显示在这里和手表上。</p>"
    }
}
