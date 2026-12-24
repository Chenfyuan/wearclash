package io.github.wearclash.ui

import androidx.compose.runtime.mutableStateMapOf
import io.github.wearclash.core.Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class ProxyGroup(val name: String, val type: String, val now: String, val all: List<String>) {
    val selectable get() = type == "Selector"
    val typeLabel
        get() = when (type) {
            "Selector" -> "手动选择"
            "URLTest" -> "自动测速"
            "Fallback" -> "故障转移"
            "LoadBalance" -> "负载均衡"
            else -> type
        }
}

object GroupRepo {
    /** 本次进程里测过的延迟：节点名 -> 毫秒，-1 表示超时。只在用户点测速时更新。 */
    val delays = mutableStateMapOf<String, Int>()

    suspend fun load(): List<ProxyGroup> = withContext(Dispatchers.IO) {
        if (!Core.isRunning()) return@withContext emptyList()
        val root = JSONObject(Core.groups())
        val arr = root.optJSONArray("groups") ?: return@withContext emptyList()
        val nodes = root.optJSONObject("proxies")
        if (nodes != null) {
            for (k in nodes.keys()) {
                val d = nodes.getJSONObject(k).optInt("delay", 0)
                if (d > 0 && !delays.containsKey(k)) delays[k] = d
            }
        }
        (0 until arr.length()).map { i ->
            val g = arr.getJSONObject(i)
            val all = g.optJSONArray("all")
            ProxyGroup(
                name = g.getString("name"),
                type = g.optString("type"),
                now = g.optString("now"),
                all = if (all == null) emptyList() else (0 until all.length()).map { all.getString(it) },
            )
        }
    }

    suspend fun select(group: String, node: String): String = withContext(Dispatchers.IO) { Core.select(group, node) }

    /** 同时最多测 4 个，单个 5 秒超时。 */
    suspend fun testAll(names: List<String>) = withContext(Dispatchers.IO) {
        val sem = Semaphore(4)
        coroutineScope {
            names.filter { it != "DIRECT" && it != "REJECT" }.map { n ->
                async { sem.withPermit { delays[n] = Core.delay(n, "", 5000).toInt() } }
            }.awaitAll()
        }
    }
}
