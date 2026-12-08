pluginManagement {
    repositories {
        // 国内网络优先走阿里云镜像，dl.google.com 在部分网络下会超时。
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        google()
        mavenCentral()
        // T08611：requery 的 FTS5 SQLite 只发布在 JitPack；不放在 pluginManagement。
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "MorningBriefAndroid"

include(":app")
include(":core:model")
include(":core:common")
include(":core:network")
include(":core:database")
include(":core:datastore")
include(":core:data")
include(":core:player")
include(":core:designsystem")
include(":feature:home")
include(":feature:detail")
include(":feature:player")
include(":feature:library")
include(":feature:course")
include(":feature:search")
include(":feature:profile")
