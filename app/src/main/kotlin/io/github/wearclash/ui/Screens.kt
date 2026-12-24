package io.github.wearclash.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.RadioButton
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import io.github.wearclash.vpn.Phase

// 只负责画界面的无状态组件：真界面（WearClashUi.kt）和截图测试共用。

@Composable
internal fun ListScreen(
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
    content: ScalingLazyListScope.() -> Unit,
) {
    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = state) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            horizontalAlignment = Alignment.CenterHorizontally,
            // 从顶部开始排，标题在时间下面，不和时间叠在一起
            anchorType = ScalingLazyListAnchorType.ItemStart,
            autoCentering = null,
            contentPadding = PaddingValues(top = 32.dp, bottom = 48.dp, start = 10.dp, end = 10.dp),
            content = content,
        )
    }
}

data class HomeModel(
    val phase: Phase,
    val error: String? = null,
    val hasProfile: Boolean,
    val current: String? = null,
    val profileLabel: String,
    val hasUrl: Boolean = false,
    val refreshing: Boolean = false,
    val traffic: String? = null,
    val coreVersion: String,
    val hasCrash: Boolean = false,
)

@Composable
fun HomeContent(
    m: HomeModel,
    onToggle: (Boolean) -> Unit = {},
    onNodes: () -> Unit = {},
    onImport: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onCrash: () -> Unit = {},
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
) {
    ListScreen(state) {
        item { ListHeader { Text("WearClash") } }
        if (m.hasCrash) {
            item {
                Chip(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onCrash,
                    label = { Text("上次闪退了") },
                    secondaryLabel = { Text("点开看原因") },
                    colors = ChipDefaults.chipColors(backgroundColor = MaterialTheme.colors.error.copy(alpha = 0.35f)),
                )
            }
        }
        item {
            val on = m.phase == Phase.Running || m.phase == Phase.Starting
            ToggleChip(
                modifier = Modifier.fillMaxWidth(),
                checked = on,
                enabled = m.phase != Phase.Stopping,
                onCheckedChange = onToggle,
                label = { Text("代理") },
                secondaryLabel = {
                    Text(
                        when (m.phase) {
                            Phase.Running -> "已连接"
                            Phase.Starting -> "连接中…"
                            Phase.Stopping -> "正在断开…"
                            Phase.Stopped -> if (m.hasProfile) "未连接" else "先导入配置"
                        }
                    )
                },
                toggleControl = { Switch(checked = on) },
            )
        }
        m.error?.let { e ->
            item {
                Text(
                    "启动失败：$e", color = MaterialTheme.colors.error, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.caption2, maxLines = 12, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        item {
            Chip(
                modifier = Modifier.fillMaxWidth(),
                onClick = onNodes,
                enabled = m.phase == Phase.Running,
                label = { Text("节点") },
                secondaryLabel = { Text(m.current ?: "连接后可选", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = ChipDefaults.secondaryChipColors(),
            )
        }
        item {
            Chip(
                modifier = Modifier.fillMaxWidth(),
                onClick = onImport,
                label = { Text("导入配置") },
                secondaryLabel = { Text(m.profileLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = ChipDefaults.secondaryChipColors(),
            )
        }
        if (m.hasUrl) {
            item {
                Chip(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !m.refreshing,
                    onClick = onRefresh,
                    label = { Text(if (m.refreshing) "更新中…" else "更新订阅") },
                    colors = ChipDefaults.secondaryChipColors(),
                )
            }
        }
        m.traffic?.let { t -> item { Text(t, style = MaterialTheme.typography.caption2) } }
        item {
            Text(
                "内核 mihomo ${m.coreVersion}", style = MaterialTheme.typography.caption3,
                color = MaterialTheme.colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun GroupsContent(
    groups: List<ProxyGroup>?,
    onOpen: (ProxyGroup) -> Unit = {},
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
) {
    ListScreen(state) {
        item { ListHeader { Text("代理组") } }
        when {
            groups == null -> item { Text("读取中…") }
            groups.isEmpty() -> item { Text("没有代理组，确认代理已开启", textAlign = TextAlign.Center) }
            else -> items(groups) { g ->
                Chip(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpen(g) },
                    label = { Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text("${g.typeLabel} · ${g.now}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = ChipDefaults.secondaryChipColors(),
                )
            }
        }
    }
}

@Composable
fun GroupContent(
    name: String,
    group: ProxyGroup?,
    delays: Map<String, Int>,
    testing: Boolean,
    onTest: () -> Unit = {},
    onSelect: (String) -> Unit = {},
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
) {
    ListScreen(state) {
        item { ListHeader { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
        if (group == null) {
            item { Text("读取中…") }
            return@ListScreen
        }
        item {
            Chip(
                modifier = Modifier.fillMaxWidth(),
                enabled = !testing,
                onClick = onTest,
                label = { Text(if (testing) "测速中…" else "测延迟") },
                colors = ChipDefaults.primaryChipColors(),
            )
        }
        if (!group.selectable) {
            item {
                Text(
                    "这是${group.typeLabel}组，由内核自动挑节点", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.caption2,
                )
            }
        }
        items(group.all) { node ->
            val d = delays[node]
            ToggleChip(
                modifier = Modifier.fillMaxWidth(),
                checked = node == group.now,
                enabled = group.selectable,
                onCheckedChange = { onSelect(node) },
                label = { Text(node, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                secondaryLabel = {
                    Text(
                        when {
                            d == null -> "—"
                            d < 0 -> "超时"
                            else -> "$d ms"
                        }
                    )
                },
                toggleControl = { RadioButton(selected = node == group.now) },
            )
        }
    }
}

@Composable
fun ImportContent(
    url: String?,
    qr: ImageBitmap?,
    message: String?,
    busy: Boolean,
    onInput: () -> Unit = {},
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
) {
    ListScreen(state) {
        if (url != null && qr != null) {
            // 二维码放在最上面，打开页面不用滑就能扫
            item { Text("扫码导入配置", style = MaterialTheme.typography.caption1) }
            item {
                Box(contentAlignment = Alignment.Center) {
                    Image(bitmap = qr, contentDescription = "导入地址二维码", modifier = Modifier.size(108.dp))
                }
            }
            item {
                Text(
                    "手机连同一个 Wi‑Fi，扫码后粘贴订阅链接", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.caption2,
                )
            }
            item { Text(url, style = MaterialTheme.typography.caption3, textAlign = TextAlign.Center) }
        } else {
            item { ListHeader { Text("导入配置") } }
            item {
                Text(
                    "手表没连 Wi‑Fi，扫码导入用不了。可以在手表上输入链接。", textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.caption2,
                )
            }
        }
        item {
            Chip(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                enabled = !busy,
                onClick = onInput,
                label = { Text(if (busy) "导入中…" else "在手表上输入链接") },
                colors = ChipDefaults.secondaryChipColors(),
            )
        }
        message?.let { msg -> item { Text(msg, textAlign = TextAlign.Center, style = MaterialTheme.typography.caption2) } }
        item {
            Text(
                "导入后要重新连接才会生效", style = MaterialTheme.typography.caption3,
                color = MaterialTheme.colors.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun CrashContent(
    text: String,
    onClear: () -> Unit = {},
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
) {
    ListScreen(state) {
        item { ListHeader { Text("闪退原因") } }
        item {
            Text(
                "截图发给开发者，或者用 adb 抓日志", textAlign = TextAlign.Center,
                style = MaterialTheme.typography.caption2,
            )
        }
        // 分段显示，长文本在手表上一个 item 里放不下
        items(text.chunked(400)) { part ->
            Text(part, style = MaterialTheme.typography.caption3, modifier = Modifier.fillMaxWidth())
        }
        item {
            Chip(
                modifier = Modifier.fillMaxWidth(),
                onClick = onClear,
                label = { Text("清除记录") },
                colors = ChipDefaults.secondaryChipColors(),
            )
        }
    }
}
