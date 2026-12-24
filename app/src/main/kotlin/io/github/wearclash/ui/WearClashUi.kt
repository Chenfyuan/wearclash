package io.github.wearclash.ui

import android.app.Activity
import android.app.RemoteInput
import android.content.Context
import android.net.Uri
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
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
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import io.github.wearclash.CrashLog
import io.github.wearclash.core.Core
import io.github.wearclash.profile.ImportServer
import io.github.wearclash.profile.ProfileStore
import io.github.wearclash.vpn.ClashVpnService
import io.github.wearclash.vpn.CoreState
import io.github.wearclash.vpn.Phase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WearClashUi(initialAction: String?) {
    MaterialTheme {
        val nav = rememberSwipeDismissableNavController()
        // 导入配置后递增，让首页重新读配置信息
        var profileVersion by remember { mutableIntStateOf(0) }
        val ctx = LocalContext.current
        val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK) ClashVpnService.start(ctx)
            else toast(ctx, "没有授予 VPN 权限")
        }
        val requestStart: () -> Unit = requestStart@{
            if (!ProfileStore.hasProfile(ctx)) {
                toast(ctx, "先导入配置")
                nav.navigate("import")
            } else {
                val i = runCatching { VpnService.prepare(ctx) }
                    .getOrElse { CoreState.reportError("系统拒绝了 VPN：$it"); return@requestStart }
                if (i == null) {
                    ClashVpnService.start(ctx)
                } else {
                    // 有些 Wear OS 手表没有系统的 VPN 授权弹窗，直接打开会闪退
                    runCatching { vpnLauncher.launch(i) }.onFailure { CoreState.reportError(NO_VPN_DIALOG) }
                }
            }
        }
        LaunchedEffect(Unit) {
            when (initialAction) {
                "import" -> nav.navigate("import")
                "start" -> requestStart()
            }
        }
        SwipeDismissableNavHost(navController = nav, startDestination = "home") {
            composable("home") { HomeScreen(nav, profileVersion, requestStart) }
            composable("groups") { GroupsScreen(nav) }
            composable("group/{name}") { entry ->
                GroupScreen(Uri.decode(entry.arguments?.getString("name").orEmpty()))
            }
            composable("import") { ImportScreen(onImported = { profileVersion++ }) }
            composable("crash") { CrashScreen(onCleared = { profileVersion++; nav.popBackStack() }) }
        }
    }
}

@Composable
private fun HomeScreen(nav: NavHostController, profileVersion: Int, requestStart: () -> Unit) {
    val ctx = LocalContext.current
    val phase by CoreState.phase.collectAsStateWithLifecycle()
    val error by CoreState.error.collectAsStateWithLifecycle()
    var traffic by remember { mutableStateOf<String?>(null) }
    var current by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // 只在界面亮着、内核在跑时读流量和当前节点；熄屏或退到后台就停。
    LaunchedEffect(phase) {
        if (phase != Phase.Running) { traffic = null; current = null; return@LaunchedEffect }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            current = GroupRepo.load().firstOrNull()?.let { "${it.name}：${it.now}" }
            while (true) {
                val (up, down) = Core.traffic().split(",").map { it.toLongOrNull() ?: 0L }
                traffic = "↑ ${bytes(up)}  ↓ ${bytes(down)}"
                delay(3000)
            }
        }
    }

    val hasProfile = remember(profileVersion) { ProfileStore.hasProfile(ctx) }
    val profileLabel = remember(profileVersion) {
        if (!ProfileStore.hasProfile(ctx)) "还没有导入"
        else "${ProfileStore.source(ctx) ?: "配置"} · ${formatTime(ctx, ProfileStore.updatedAt(ctx))}"
    }
    val hasUrl = remember(profileVersion) { ProfileStore.subscriptionUrl(ctx) != null }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hasCrash = remember(profileVersion) { CrashLog.read(ctx) != null }

    HomeContent(
        m = HomeModel(
            phase = phase, error = error, hasProfile = hasProfile, current = current,
            profileLabel = profileLabel, hasUrl = hasUrl, refreshing = refreshing,
            traffic = traffic, coreVersion = remember { Core.version() }, hasCrash = hasCrash,
        ),
        onCrash = { nav.navigate("crash") },
        onToggle = { if (it) requestStart() else ClashVpnService.stop(ctx) },
        onNodes = { nav.navigate("groups") },
        onImport = { nav.navigate("import") },
        onRefresh = {
            refreshing = true
            scope.launch {
                val r = ProfileStore.refresh(ctx)
                refreshing = false
                toast(ctx, r.fold({ "$it，重新连接后生效" }, { "更新失败：${it.message}" }))
            }
        },
    )
}

@Composable
private fun CrashScreen(onCleared: () -> Unit) {
    val ctx = LocalContext.current
    val text = remember { CrashLog.read(ctx).orEmpty() }
    CrashContent(text = text, onClear = { CrashLog.clear(ctx); onCleared() })
}

@Composable
private fun GroupsScreen(nav: NavHostController) {
    var groups by remember { mutableStateOf<List<ProxyGroup>?>(null) }
    LaunchedEffect(Unit) { groups = GroupRepo.load() }
    GroupsContent(groups, onOpen = { g -> nav.navigate("group/" + Uri.encode(g.name)) })
}

@Composable
private fun GroupScreen(name: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var group by remember { mutableStateOf<ProxyGroup?>(null) }
    var testing by remember { mutableStateOf(false) }
    LaunchedEffect(name) { group = GroupRepo.load().firstOrNull { it.name == name } }
    GroupContent(
        name = name, group = group, delays = GroupRepo.delays, testing = testing,
        onTest = {
            val g = group ?: return@GroupContent
            testing = true
            scope.launch { GroupRepo.testAll(g.all); testing = false }
        },
        onSelect = { node ->
            val g = group ?: return@GroupContent
            scope.launch {
                val err = GroupRepo.select(g.name, node)
                if (err.isNotEmpty()) toast(ctx, err)
                group = GroupRepo.load().firstOrNull { it.name == name }
            }
        },
    )
}

@Composable
private fun ImportScreen(onImported: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val main = remember { Handler(Looper.getMainLooper()) }
    val server = remember {
        ImportServer(ctx) { msg -> main.post { message = msg; onImported() } }
    }
    var url by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        runCatching { server.start(scope) }.onFailure { message = "局域网导入开不了：${it.message}" }
        url = runCatching { server.url() }.getOrNull()
        onDispose { server.stop() }
    }
    val inputLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence("url")?.toString()
        if (!text.isNullOrBlank()) {
            busy = true
            scope.launch {
                message = ProfileStore.importUrl(ctx, text).fold({ it }, { "导入失败：${it.message}" })
                busy = false
                onImported()
            }
        }
    }
    val u = url
    val qr = remember(u) { u?.let { qrBitmap(it).asImageBitmap() } }
    ImportContent(
        url = u, qr = qr, message = message, busy = busy,
        onInput = {
            val i = RemoteInputIntentHelper.createActionRemoteInputIntent()
            RemoteInputIntentHelper.putRemoteInputsExtra(
                i, listOf(RemoteInput.Builder("url").setLabel("订阅链接").build())
            )
            inputLauncher.launch(i)
        },
    )
}

private const val NO_VPN_DIALOG =
    "这块手表没有系统的 VPN 授权弹窗。用电脑连上手表运行：adb shell appops set io.github.wearclash ACTIVATE_VPN allow ，再打开代理"

private fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

private fun bytes(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0)
    n < 1024L * 1024 * 1024 -> "%.1f MB".format(n / 1024.0 / 1024)
    else -> "%.2f GB".format(n / 1024.0 / 1024 / 1024)
}

private fun formatTime(ctx: Context, ms: Long): String =
    if (ms <= 0) "" else DateFormat.format("MM-dd HH:mm", ms).toString()
