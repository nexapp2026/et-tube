pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "E.T Tube"
include(":app")

// A stand-in for WhatsApp, only for the automatic test of the caller banner. Never published.
if (System.getenv("ETTUBE_FAKECALL") == "1") include(":fakecall")
