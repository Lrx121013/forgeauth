# 保留领域模型（kotlinx-serialization 反射路径在 Android 走 generated serializer，
# @Serializable 已生成 $$serializer，无需额外 keep；但保留以防 R8 裁剪）
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.lrxstudio.forgeauth.core.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.lrxstudio.forgeauth.core.** { *; }
# Miuix / Compose 官方消费者规则已由 library 自带，一般无需手写
# ── triage: R8 全模式下 androidx.startup/profileinstaller 经典启动崩溃
#    （compose-ui 1.12 传递引入 profileinstaller；InitializationProvider
#     反射收集 Initializer，缺 keep 规则 → Application 前进程死）
-keep class androidx.startup.** { *; }
-keep class androidx.profileinstaller.** { *; }
-keepnames class * implements androidx.startup.Initializer
