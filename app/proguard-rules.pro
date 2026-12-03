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

# ── C-07：EMAS 官方 keeplist（Sophix 热修复 + 移动用户反馈）──────────────────
# 与 docs/EMAS-云服务配置教程.md §1 对应。SDK 默认未启用（app/build.gradle.kts
# 依赖注释 + settings 仓库待 lead 添加），下列规则匹配不到类 → 空操作，
# 现有 CI 构建行为不变。
-keep class com.taobao.sophix.**{*;}
-keep class com.ta.utdid2.device.**{*;}
-keep class com.alibaba.sdk.android.feedback.impl.**{*;}
-dontwarn com.alibaba.sdk.android.**
-dontwarn com.taobao.**
-dontwarn android.taobao.**
# EMAS 文档提示：热修复补丁可能被方法内联/优化破坏，启用后建议加 -dontoptimize。
# 与 minify 的关系：本项目 release 用 proguard-android-optimize.txt（优化开），
# -dontoptimize 只关「优化」步骤，不影响 R8 的混淆与 shrink（minify 仍生效），
# C-08：热修复补丁需方法体不被内联改写，随 hotfix 依赖启用
-dontoptimize
# 代价是 APK 少一层优化（D-21 体积不设上限，可接受）。
