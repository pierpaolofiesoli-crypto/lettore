pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
        // Mirror di Maven Central: serve quando il repository principale
        // risponde 429 ai runner di integrazione continua.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
    }
}

rootProject.name = "Lettore"
include(":app")
