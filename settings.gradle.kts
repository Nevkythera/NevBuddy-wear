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
// foojay 工具链自动下载插件已移除：本项目显式使用 JAVA_HOME=/opt/jdk25，
// 且无 jvmToolchain DSL，无需自动配置 JDK；同时该插件标记在离线缓存中不可用。
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "NevBuddy"
include(":wear")
 