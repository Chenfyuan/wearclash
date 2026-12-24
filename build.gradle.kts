plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    // 截图测试：不用模拟器把界面渲染成 PNG（见 app/src/test）
    id("app.cash.paparazzi") version "1.3.5" apply false
}
