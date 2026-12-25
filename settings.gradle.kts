pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "MetroplexPals"
include(":app", ":spikephone") // :spikephone is the throwaway link speed test
