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

rootProject.name = "doublepan-android"
include(":app")

// Java 25 makes Gradle 8.13 fail later with the message "25". Stop here instead.
val javaMajor = (System.getProperty("java.specification.version") ?: "")
    .substringBefore('.')
    .toIntOrNull()
if (javaMajor != 17) {
    error("请使用 JDK 17。把 JAVA_HOME 指到 JDK 17，Android Studio 的 Gradle JDK 也选 JDK 17。")
}
