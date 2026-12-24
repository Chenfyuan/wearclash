package io.github.wearclash.tile

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.Chip
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.Colors
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.concurrent.futures.CallbackToFutureAdapter
import com.google.common.util.concurrent.ListenableFuture
import io.github.wearclash.ui.ToggleActivity
import io.github.wearclash.vpn.CoreState
import io.github.wearclash.vpn.Phase

/** 表盘磁贴：显示开关状态，点按钮切换。磁贴不定时刷新，只在状态变化时由服务通知更新。 */
class ClashTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val layout = layout(this, requestParams.deviceConfiguration, CoreState.phase.value, packageName)
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RES_VERSION)
            .setFreshnessIntervalMillis(0)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
            .build()
        return done(tile)
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        done(ResourceBuilders.Resources.Builder().setVersion(RES_VERSION).build())

    private fun <T> done(value: T): ListenableFuture<T> =
        CallbackToFutureAdapter.getFuture { it.set(value); "tile" }

    companion object {
        private const val RES_VERSION = "1"
        /** 磁贴的布局，单独拿出来方便截图测试。 */
        fun layout(
            ctx: Context,
            device: DeviceParametersBuilders.DeviceParameters,
            phase: Phase,
            pkg: String,
        ): LayoutElementBuilders.LayoutElement {
            val (status, button) = when (phase) {
                Phase.Running -> "已连接" to "停止"
                Phase.Starting -> "连接中…" to "停止"
                Phase.Stopping -> "正在断开…" to "启动"
                Phase.Stopped -> "未连接" to "启动"
            }
            val click = ModifiersBuilders.Clickable.Builder()
                .setId("toggle")
                .setOnClick(
                    ActionBuilders.LaunchAction.Builder()
                        .setAndroidActivity(
                            ActionBuilders.AndroidActivity.Builder()
                                .setPackageName(pkg)
                                .setClassName(ToggleActivity::class.java.name)
                                .build()
                        ).build()
                ).build()
            val chipColors = if (phase == Phase.Running) ChipColors.secondaryChipColors(Colors.DEFAULT)
            else ChipColors.primaryChipColors(Colors.DEFAULT)
            return PrimaryLayout.Builder(device)
                .setResponsiveContentInsetEnabled(true)
                .setPrimaryLabelTextContent(
                    Text.Builder(ctx, "WearClash")
                        .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                        .setColor(argb(Colors.DEFAULT.primary))
                        .build()
                )
                .setContent(
                    Text.Builder(ctx, status)
                        .setTypography(Typography.TYPOGRAPHY_TITLE2)
                        .setColor(argb(0xFFFFFFFF.toInt()))
                        .build()
                )
                .setPrimaryChipContent(
                    Chip.Builder(ctx, click, device)
                        .setPrimaryLabelContent(button)
                        .setChipColors(chipColors)
                        .build()
                )
                .build()
        }

        fun refresh(ctx: Context) {
            runCatching { getUpdater(ctx).requestUpdate(ClashTileService::class.java) }
        }
    }
}
