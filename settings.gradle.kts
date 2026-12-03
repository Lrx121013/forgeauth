pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven("https://maven.aliyun.com/repository/public") // C-07：EMAS SDK 仅阿里云仓库（Maven Central numFound=0）
    }
}
rootProject.name = "ForgeAuth"
include(":app")
include(":core")
