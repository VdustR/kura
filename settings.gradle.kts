pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "kura"

include(":app")
include(":core:model")
include(":core:media-resolver")
include(":core:network")
include(":core:prefetch")
include(":core:database")
include(":core:download")
include(":core:ui")
include(":source:api")
include(":source:ptt")
include(":source:jkf")
include(":source:dcard")
include(":source:everia")
include(":source:buondua")
include(":source:v2ph")
include(":source:cosplaytele")
include(":source:fourkhd")
include(":source:misskon")
include(":source:elitebabes")
include(":source:pornpics")
include(":feature:feed")
include(":feature:reader")
include(":feature:vault")
