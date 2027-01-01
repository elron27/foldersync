pluginManagement { repositories { google { content { includeGroupByRegex("androidx.*"); includeGroupByRegex("com\\.android.*"); includeGroupByRegex("com\\.google.*") } }; mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google { content { includeGroupByRegex("androidx.*"); includeGroupByRegex("com\\.android.*"); includeGroupByRegex("com\\.google.*") } }; mavenCentral() } }
rootProject.name = "fotoabgleich"
include(":kern", ":smb")
// Der Android-Teil braucht das Android-SDK. Ohne SDK lassen sich Kern, SMB und deren Tests trotzdem bauen.
val sdk = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
if (sdk != null || file("local.properties").exists()) include(":app")
