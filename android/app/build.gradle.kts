import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun localProp(name: String): String = localProps.getProperty(name, "")

android {
    namespace = "lt.vu.transitticket"
    // Current AndroidX (core 1.19, Compose 1.13) requires compileSdk 37.1
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "lt.vu.transitticket"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
        buildConfigField("String", "REOWN_PROJECT_ID", "\"${localProp("REOWN_PROJECT_ID")}\"")
    }

    flavorDimensions += "network"
    productFlavors {
        create("local") {
            dimension = "network"
            applicationIdSuffix = ".local"
            resValue("string", "app_name", "Transit (local)")
            manifestPlaceholders["deepLinkScheme"] = "transitticket-local"
            buildConfigField("String", "DEEP_LINK", "\"transitticket-local://request\"")
            buildConfigField("String", "RPC_URL", "\"http://127.0.0.1:8545\"")
            buildConfigField("long", "CHAIN_ID", "31337L")
            buildConfigField("String", "CHAIN_NAME", "\"Hardhat Local\"")
            buildConfigField("String", "EXPLORER_URL", "\"\"")
        }
        create("sepolia") {
            dimension = "network"
            applicationIdSuffix = ".sepolia"
            resValue("string", "app_name", "Transit (Sepolia)")
            manifestPlaceholders["deepLinkScheme"] = "transitticket-sepolia"
            buildConfigField("String", "DEEP_LINK", "\"transitticket-sepolia://request\"")
            buildConfigField("String", "RPC_URL", "\"${localProp("SEPOLIA_RPC_URL")}\"")
            buildConfigField("long", "CHAIN_ID", "11155111L")
            buildConfigField("String", "CHAIN_NAME", "\"Sepolia\"")
            buildConfigField("String", "EXPLORER_URL", "\"https://sepolia.etherscan.io\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    // web3j pulls in libraries with clashing license files
    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
                "META-INF/INDEX.LIST", "META-INF/io.netty.versions.properties",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.material3)
    implementation(platform(libs.reown.bom))
    implementation(libs.reown.core)
    implementation(libs.reown.appkit)
    implementation(libs.web3j.core)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.material.navigation)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.material3.navigation.suite)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.zxing.embedded)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)   // Android's org.json is a stub in plain unit tests
}
