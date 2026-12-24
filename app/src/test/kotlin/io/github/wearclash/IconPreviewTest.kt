package io.github.wearclash

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

private data class IconSet(val key: String, @DrawableRes val bg: Int, @DrawableRes val fg: Int, @DrawableRes val mono: Int)

private val sets = listOf(
    IconSet("final", R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground, R.drawable.ic_launcher_monochrome),
)

/** 和启动器一样：两层叠起来，按圆形裁切。图层是 108dp，可见区域是中间 72dp，所以放大 1.5 倍再裁。 */
@Composable
private fun AppIcon(s: IconSet, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        val layer = Modifier.requiredSize(size * 1.5f)
        Image(painterResource(s.bg), null, layer)
        Image(painterResource(s.fg), null, layer)
    }
}

@Composable
private fun MonoIcon(s: IconSet, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color(0xFF2B2F36)), contentAlignment = Alignment.Center) {
        Image(painterResource(s.mono), null, Modifier.requiredSize(size * 1.5f), colorFilter = ColorFilter.tint(Color(0xFFC9D7FF)))
    }
}

/** 大图：大图标、常见尺寸、单色版。 */
class IconHeroTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, theme = "android:Theme.Material.NoActionBar")

    private fun hero(s: IconSet) {
        val view = ComposeView(paparazzi.context).apply {
            setContent {
                Box(Modifier.fillMaxSize().background(Color(0xFFF2F2F5)), contentAlignment = Alignment.TopStart) {
                    Column(Modifier.width(360.dp).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        AppIcon(s, 220.dp)
                        Spacer(Modifier.size(20.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            AppIcon(s, 64.dp); AppIcon(s, 48.dp); AppIcon(s, 32.dp)
                            Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFF111318)).padding(8.dp)) {
                                MonoIcon(s, 48.dp)
                            }
                        }
                    }
                }
            }
        }
        paparazzi.snapshot(view, "hero_${s.key}")
    }

    @Test fun hero() = hero(sets[0])
}

/** 手表应用列表里的样子（旁边的应用是假的，用纯色圆点代替）。 */
class IconLauncherTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.WEAR_OS_SMALL_ROUND, theme = "android:Theme.DeviceDefault")

    @Composable
    private fun Dot(color: Long, letter: String) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(color)), contentAlignment = Alignment.Center) {
            Text(letter, fontSize = 16.sp, color = Color.White)
        }
    }

    @Composable
    private fun Row(icon: @Composable () -> Unit, name: String) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon(); Spacer(Modifier.width(12.dp)); Text(name, fontSize = 16.sp)
        }
    }

    private fun launcher(s: IconSet) {
        val view = ComposeView(paparazzi.context).apply {
            setContent {
                MaterialTheme {
                    Scaffold(timeText = { TimeText() }) {
                        ScalingLazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            state = rememberScalingLazyListState(initialCenterItemIndex = 0),
                            anchorType = ScalingLazyListAnchorType.ItemStart,
                            autoCentering = null,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(top = 34.dp, bottom = 40.dp, start = 22.dp, end = 10.dp),
                        ) {
                            item { Row({ Dot(0xFF5F6368, "设") }, "设置") }
                            item { Row({ Dot(0xFF1E88E5, "天") }, "天气") }
                            item { Row({ AppIcon(s, 40.dp) }, "WearClash") }
                            item { Row({ Dot(0xFFE53935, "运") }, "运动") }
                            item { Row({ Dot(0xFF43A047, "计") }, "计时器") }
                        }
                    }
                }
            }
        }
        paparazzi.gif(view, "launcher_${s.key}", start = 0, end = 1000, fps = 2)
    }

    @Test fun launcher() = launcher(sets[0])
}
