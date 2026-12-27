import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.bacosta.d.box"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.bacosta.d.box"
        minSdk = 26
        targetSdk = 37
        versionCode = 76
        versionName = "1.9.30"
    }

    signingConfigs {
        create("release") {
            storeFile = keystoreProps.getProperty("storeFile")?.let { file(it) }
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // 开发阶段用 debug；签名与包名和 release 保持一致，
            // 这样能直接覆盖安装，root 授权也沿用同一个 uid。
            signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":prism"))
    // 公共层：全 App 统一的产物路径规则（app / lan 共用）
    implementation(project(":core"))
    // 幽灵模式：Foxlape/GhostMode 的核心层移植（预设、快照恢复、root shell）
    implementation(project(":ghost"))
    // 临时邮箱：Mail.tm API
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 局域网会话：Mosend 安卓端的前后端（协议 / 发现 / 传输 / 界面）
    implementation(project(":lan"))
    // 云盘解析与视频解析：YunX 的解析层移植（夸克 / UC / 蓝奏 / 抖音 / 快手 / 微博 / B 站 …）
    implementation(project(":parse"))
    // 小说阅读器：书源规则解析（Jsoup 选择器 / XPath / JSONPath）
    implementation("org.jsoup:jsoup:1.17.2")
    implementation("com.jayway.jsonpath:json-path:2.9.0")
    implementation("cn.wanghaomiao:JsoupXpath:2.5.2")
    implementation("androidx.palette:palette:1.0.0")
    // 二维码生成：只用 zxing core，不引 CameraX / ML Kit
    implementation("com.google.zxing:core:3.5.3")
    // 音乐工具（musicsquare 移植）的播放器：ExoPlayer 走 MediaCodec 硬解，
    // session 给后台播放与系统媒体通知；guava 只为 MediaController.buildAsync 的 ListenableFuture。
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("com.google.guava:guava:33.4.8-jre")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    // collectAsStateWithLifecycle：页面不可见时自动停止收集
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    // 密码管理：调用系统生物识别 / 锁屏凭据解锁
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    testImplementation("junit:junit:4.13.2")
}
