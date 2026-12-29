plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 液态玻璃底栏（从 LiquidDemo 抽出来的 Compose 库）。
//
// 这里保持成一个普通的 Android library：Compose/miuix 的资源、R 类、so 全都交给 AGP
// 合并进 :module，对外只暴露 HyperGlassBarView（Android View，Java 友好）。
android {
    namespace = "io.github.zpan2327.hyperhand.glass"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        // miuix-blur 要求 33，见 :module 里的同一条注释。
        minSdk = 33
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        // 这个库只是把一个 Compose 组件包成 View，没有资源/API 兼容性负担要挡构建。
        abortOnError = false
    }
}

dependencies {
    // :module 是纯 Java，javac 编译 MainActivity 时需要在 classpath 上看到
    // HyperGlassBarView 的父类 AbstractComposeView，所以 compose 必须是 api 而不是 implementation。
    api(platform("androidx.compose:compose-bom:2026.11.01"))
    api("androidx.compose.ui:ui")
    api("androidx.compose.foundation:foundation")
    // 智能按键映射的页内导航需要 AnimatedContent / slideIn 等过渡动画。
    api("androidx.compose.animation:animation")
    // SmartKeyActivity 用 setContent 承载纯 Compose 页面。
    api("androidx.activity:activity-compose:1.13.0")

    // OS4 Glass Component 样式（miuix 0.9.5）：ui / blur / preference / glass / material。
    val miuixVersion = "0.9.5-rc07"
    api("top.yukonga.miuix.kmp:miuix-ui-android:$miuixVersion")
    // OverlayDropdownPopup / OverlayDropdownPreference 在独立的 preference 构件里
    api("top.yukonga.miuix.kmp:miuix-preference-android:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-blur-android:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-glass-android:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-material-android:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-squircle-android:$miuixVersion")
    // miuix 官方页面导航 / 转场（NavDisplay + NavTransitions.MiuixDefault，带圆角裁切/预测性返回）。
    api("top.yukonga.miuix.kmp:miuix-nav-android:$miuixVersion")
    // rc07 的符号图标（MiuixIcons.Symbol.*），与 OS4 Glass 组件一致。
    // 旧 miuix-icons-android 只发到 rc02，其 MiuixIcons.Regular 已在 rc07 删除，不能混用。
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:$miuixVersion")
}


kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}
