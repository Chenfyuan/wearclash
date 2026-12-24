package io.github.wearclash.profile

import android.content.Context
import io.github.wearclash.core.Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 只保存一份配置：订阅下载下来的 YAML，或者直接粘贴的 YAML。 */
object ProfileStore {
    private const val PREFS = "profile"
    private const val KEY_URL = "url"
    private const val KEY_UPDATED = "updated"
    private const val KEY_SOURCE = "source"
    private const val MAX_BYTES = 8 * 1024 * 1024

    private fun file(ctx: Context) = File(ctx.filesDir, "profile.yaml")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasProfile(ctx: Context) = file(ctx).exists()
    fun readConfig(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.readText()
    fun subscriptionUrl(ctx: Context): String? = prefs(ctx).getString(KEY_URL, null)
    fun updatedAt(ctx: Context): Long = prefs(ctx).getLong(KEY_UPDATED, 0)
    fun source(ctx: Context): String? = prefs(ctx).getString(KEY_SOURCE, null)

    /** 下载订阅、校验、保存。返回给用户看的结果。 */
    suspend fun importUrl(ctx: Context, url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val u = url.trim()
            require(u.startsWith("http://") || u.startsWith("https://")) { "链接要以 http:// 或 https:// 开头" }
            val body = download(u)
            save(ctx, body, url = u, source = "订阅")
            "订阅已导入"
        }
    }

    suspend fun importYaml(ctx: Context, yaml: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            save(ctx, yaml, url = null, source = "手动粘贴")
            "配置已导入"
        }
    }

    suspend fun refresh(ctx: Context): Result<String> {
        val u = subscriptionUrl(ctx) ?: return Result.failure(IllegalStateException("没有保存订阅链接"))
        return importUrl(ctx, u)
    }

    private fun save(ctx: Context, yaml: String, url: String?, source: String) {
        val err = Core.validate(yaml)
        require(err.isEmpty()) { "配置无法解析：$err" }
        val tmp = File(ctx.filesDir, "profile.yaml.tmp")
        tmp.writeText(yaml)
        check(tmp.renameTo(file(ctx))) { "保存失败" }
        prefs(ctx).edit()
            .putString(KEY_URL, url)
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .putString(KEY_SOURCE, source)
            .apply()
    }

    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        // 多数机场按 UA 里是否带 clash 决定返回 Clash 格式
        conn.setRequestProperty("User-Agent", "clash.meta mihomo/${Core.version()} WearClash/0.1")
        conn.instanceFollowRedirects = true
        try {
            val code = conn.responseCode
            require(code in 200..299) { "下载失败，HTTP $code" }
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    require(out.size() <= MAX_BYTES) { "订阅内容太大" }
                }
                return out.toString(Charsets.UTF_8.name())
            }
        } finally {
            conn.disconnect()
        }
    }
}
