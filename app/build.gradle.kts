import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

/** 发布签名：存在 keystore.properties 则用之，否则 debug 兜底（A-08） */
val keystorePropsFile = rootProject.file("keystore.properties")
val ksProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "com.lrxstudio.forgeauth"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.lrxstudio.forgeauth"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (ksProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(ksProps.getProperty("storeFile"))
                storePassword = ksProps.getProperty("storePassword")
                keyAlias = ksProps.getProperty("keyAlias")
                keyPassword = ksProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (ksProps.isNotEmpty()) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.vm)
    implementation(libs.androidx.navigation)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.glance)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.ui)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.zxing.embedded)
    // ── C-07 EMAS 运维 SDK（Sophix 热修复 / 移动用户反馈）──────────────────
    // 启用两步（缺一不可，否则 :app 依赖解析失败、CI 断）：
    //   1) settings.gradle.kts dependencyResolutionManagement.repositories 加
    //      maven("https://maven.aliyun.com/repository/public")（lead 所有）
    //   2) 解开下面两行注释
    // EmasInit 用反射调 SDK：不解注释也能编（类缺失→运行时静默跳过），
    // 离线路径与现有 CI 构建行为完全不变。热修复功能默认开（C-07 口径），
    // 反馈开关在 CloudPrefs（默认关，D-27）。
    implementation(libs.emas.hotfix)          // C-08 D-26 热修复（免费基础版）
    // implementation(libs.emas.feedback)    // C-09 暂缓：AAR 自动并入录音/相机等权限违背 D-22，反馈改走云函数 sendFeedback
    debugImplementation(compose.uiTooling)
}
