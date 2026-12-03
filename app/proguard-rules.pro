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
