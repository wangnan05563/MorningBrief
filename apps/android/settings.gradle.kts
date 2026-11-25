pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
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
