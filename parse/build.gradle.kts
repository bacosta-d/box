import java.util.Properties

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bacosta.d.box.parse"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    buildFeatures {
        compose = true
    }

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
    // 解析层只需要数据能力，界面在 :app 里用 prism 画
    api(project(":prism"))

    // 公共层：UA 等「我们是谁」的常量与产物路径规则，与 app 侧一致
    implementation(project(":core"))

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    // 网络层与 YunX 保持一致：需要读 Set-Cookie、不跟随重定向、POST JSON body、HEAD 探测
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 抖音解析要靠 WebView 跑 JS，并对齐 client hints / navigator.platform
    implementation("androidx.webkit:webkit:1.12.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
