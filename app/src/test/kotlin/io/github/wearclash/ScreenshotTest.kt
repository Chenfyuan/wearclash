package io.github.wearclash

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.tiles.renderer.TileRenderer
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import io.github.wearclash.tile.ClashTileService
import io.github.wearclash.ui.GroupContent
import io.github.wearclash.ui.GroupsContent
import io.github.wearclash.ui.HomeContent
import io.github.wearclash.ui.HomeModel
import io.github.wearclash.ui.ImportContent
import io.github.wearclash.ui.ProxyGroup
import io.github.wearclash.ui.qrBitmap
import io.github.wearclash.vpn.Phase
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * 把手表界面渲染成 PNG，不用模拟器也不用手表。数据全是假的，不加载 mihomo 内核。
 * 运行：./gradlew :app:recordPaparazziDebug
 * 输出：app/src/test/snapshots/images/
 */
class ScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.WEAR_OS_SMALL_ROUND,
        theme = "android:Theme.DeviceDefault",
    )

    private val groups = listOf(
        ProxyGroup("节点选择", "Selector", "🇸🇬 新加坡 01", listOf("自动选择", "🇸🇬 新加坡 01", "🇸🇬 新加坡 02", "🇭🇰 香港 01", "🇯🇵 日本 01", "🇺🇸 美国 01", "DIRECT")),
        ProxyGroup("自动选择", "URLTest", "🇸🇬 新加坡 02", listOf("🇸🇬 新加坡 01", "🇸🇬 新加坡 02", "🇭🇰 香港 01", "🇯🇵 日本 01")),
        ProxyGroup("AI 服务", "Selector", "🇺🇸 美国 01", listOf("🇺🇸 美国 01", "🇯🇵 日本 01")),
        ProxyGroup("漏网之鱼", "Fallback", "节点选择", listOf("节点选择", "DIRECT")),
    )
    private val delays = mapOf("🇸🇬 新加坡 01" to 38, "🇸🇬 新加坡 02" to 45, "🇭🇰 香港 01" to 92, "🇯🇵 日本 01" to 121, "🇺🇸 美国 01" to -1)

    private val running = HomeModel(
        phase = Phase.Running, hasProfile = true, current = "节点选择：🇸🇬 新加坡 01",
        profileLabel = "订阅 · 12-24 10:30", hasUrl = true, traffic = "↑ 1.2 MB  ↓ 18.6 MB",
        coreVersion = "v1.19.35",
    )

    // 用 gif 往前推 1 秒，让列表完成首次布局和滚动。输出是 APNG，scripts/export-screenshots.py 取最后一帧。
    private fun shot(name: String, content: @Composable () -> Unit) {
        val view = ComposeView(paparazzi.context).apply {
            setContent { MaterialTheme { content() } }
        }
        paparazzi.gif(view, name, start = 0, end = 1000, fps = 2)
    }

    @Test fun home_running() = shot("1_home_running") { HomeContent(running) }


    @Test fun home_running_scrolled() = shot("2_home_scrolled") {
        val s = rememberScalingLazyListState(initialCenterItemIndex = 0)
        LaunchedEffect(Unit) { s.scrollToItem(4) }
        HomeContent(running, state = s)
    }

    @Test fun home_stopped() = shot("3_home_stopped") {
        HomeContent(running.copy(phase = Phase.Stopped, current = null, traffic = null))
    }

    @Test fun home_error() = shot("4_home_error") {
        HomeContent(
            running.copy(
                phase = Phase.Stopped, current = null, traffic = null,
                error = "配置无法解析：proxy 0: missing type",
            )
        )
    }

    @Test fun home_first_run() = shot("5_home_first_run") {
        HomeContent(HomeModel(phase = Phase.Stopped, hasProfile = false, profileLabel = "还没有导入", coreVersion = "v1.19.35"))
    }

    @Test fun groups() = shot("6_groups") { GroupsContent(groups) }

    @Test fun group_selector() = shot("7_group_selector") {
        val s = rememberScalingLazyListState(initialCenterItemIndex = 0)
        LaunchedEffect(Unit) { s.scrollToItem(3) }
        GroupContent("节点选择", groups[0], delays, testing = false, state = s)
    }

    @Test fun group_testing() = shot("8_group_testing") {
        GroupContent("节点选择", groups[0], delays, testing = true)
    }

    @Test fun group_urltest() = shot("9_group_urltest") {
        GroupContent("自动选择", groups[1], delays, testing = false)
    }

    @Test fun import_qr() = shot("10_import_qr") {
        val url = "http://192.168.1.23:8964/3f9a1c7e02bd"
        ImportContent(url, qrBitmap(url).asImageBitmap(), message = null, busy = false)
    }

    @Test fun import_done() = shot("11_import_done") {
        val s = rememberScalingLazyListState(initialCenterItemIndex = 0)
        LaunchedEffect(Unit) { s.scrollToItem(4) }
        val url = "http://192.168.1.23:8964/3f9a1c7e02bd"
        ImportContent(url, qrBitmap(url).asImageBitmap(), message = "订阅已导入", busy = false, state = s)
    }

    @Test fun import_no_wifi() = shot("12_import_no_wifi") {
        ImportContent(null, null, message = null, busy = false)
    }

    private fun tile(name: String, phase: Phase) {
        val ctx = paparazzi.context
        val device = DeviceParametersBuilders.DeviceParameters.Builder()
            .setScreenWidthDp(192).setScreenHeightDp(192).setScreenDensity(2f)
            .setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND)
            .setDevicePlatform(DeviceParametersBuilders.DEVICE_PLATFORM_WEAR_OS)
            .build()
        val layout = LayoutElementBuilders.Layout.Builder()
            .setRoot(ClashTileService.layout(ctx, device, phase, ctx.packageName)).build()
        val parent = FrameLayout(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(0xFF000000.toInt())
        }
        val direct = Executor { it.run() }
        val renderer = TileRenderer(ctx, direct) { }
        val res = ResourceBuilders.Resources.Builder().setVersion("1").build()
        renderer.inflateAsync(layout, res, parent).get(10, TimeUnit.SECONDS)
        paparazzi.snapshot(parent as View, name)
    }

    @Test fun tile_stopped() = tile("13_tile_stopped", Phase.Stopped)
    @Test fun tile_running() = tile("14_tile_running", Phase.Running)
}
