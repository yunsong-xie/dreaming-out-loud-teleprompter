// Google's mirror of Maven Central, which limits busy addresses.
pluginManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/") } }
rootProject.name = "teleprompter"
include(":app")
