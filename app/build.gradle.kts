plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "io.github.wearclash"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.wearclash"
        minSdk = 30 // Wear OS 3+
        targetSdk = 35
        // CI 打包时用 -PversionCode / -PversionName 覆盖（见 .github/workflows/build.yml）
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.2"
    }

    buildFeatures { compose = true }

    // 很多 Wear OS 手表虽然是 64 位芯片，系统却跑 32 位（armeabi-v7a），所以两种都带。
    // 除了同时带两种的 universal 包，还按架构各出一个小一点的包。
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = true
        }
    }

    // 正式包签名：从环境变量读 keystore，仓库里不放任何密钥。
    // 没配这些变量时 release 包不签名（app-release-unsigned.apk），不能直接安装。
    val ksFile = System.getenv("WEARCLASH_KEYSTORE_FILE")
    signingConfigs {
        if (ksFile != null) {
            create("release") {
                storeFile = file(ksFile)
                storePassword = System.getenv("WEARCLASH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WEARCLASH_KEY_ALIAS")
                keyPassword = System.getenv("WEARCLASH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (ksFile != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    testOptions { unitTests.isIncludeAndroidResources = true }

    packaging {
        // 内核 .so 解压后约 70 MB，压缩打包能把 APK 缩到 30 MB 以内，侧载更快
        jniLibs {
            useLegacyPackaging = true
            // 内核只有 ARM 版，别让依赖里的 x86 库把包标成支持 x86
            excludes += listOf("lib/x86/**", "lib/x86_64/**")
        }
    }
}

dependencies {
    // mihomo 内核，由 core/ 下的 Go 代码用 gomobile bind 编出来（见 scripts/build-core.sh）
    implementation(files("libs/core.aar"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.wear.compose:compose-material:1.4.0")
    implementation("androidx.wear.compose:compose-foundation:1.4.0")
    implementation("androidx.wear.compose:compose-navigation:1.4.0")
    implementation("androidx.wear:wear-input:1.1.0")
    implementation("androidx.wear.tiles:tiles:1.4.1")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("androidx.wear.protolayout:protolayout-material:1.2.1")
    implementation("androidx.concurrent:concurrent-futures:1.2.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    // 磁贴截图要用渲染器，它的资源类只有放进主依赖才会生成。
    // 只在截图时加：./gradlew :app:recordPaparazziDebug -Pscreenshots，平时的 APK 里没有它。
    if (project.hasProperty("screenshots")) {
        debugImplementation("androidx.wear.tiles:tiles-renderer:1.4.1")
        debugImplementation("com.google.guava:guava:33.3.1-android")
    } else {
        testCompileOnly("androidx.wear.tiles:tiles-renderer:1.4.1")
    }
}
