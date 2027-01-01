plugins { alias(libs.plugins.app) }

android {
    namespace = "com.tree.slipring.studio"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.tree.slipring.studio"   // phone and watch must match to talk to each other
        minSdk = 29
        targetSdk = 36
        versionCode = 100031
        versionName = "3.1"
    }
    signingConfigs {
        create("studio") {
            storeFile = rootProject.file("studio.keystore")
            storePassword = "android"
            keyAlias = "studio"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("studio") }
        release { signingConfig = signingConfigs.getByName("studio") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources { excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST", "META-INF/versions/*/OSGI-INF/MANIFEST.MF", "META-INF/{AL2.0,LGPL2.1}") } }
    // The whole studio (web/) ships inside the app and works offline
    sourceSets["main"].assets.srcDir(rootProject.file("../web"))
    // ...and so does the finished watch app, for the phone to install
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("watch-app").get().asFile)
    androidResources { noCompress += "apk" }
}

val watchApp by tasks.registering(Copy::class) {
    dependsOn(":wear:assembleDebug")
    from(project(":wear").layout.buildDirectory.file("outputs/apk/debug/wear-debug.apk"))
    into(layout.buildDirectory.dir("watch-app"))
    rename { "watch.apk" }
}
tasks.configureEach { if (name.startsWith("merge") && name.endsWith("Assets") || name.startsWith("lint") || name.startsWith("generate") && name.contains("Lint")) dependsOn(watchApp) }

dependencies {
    implementation(libs.bouncy)
    implementation(libs.activity)
    implementation(libs.core)
    implementation(libs.wearable)
    implementation(libs.tasks)
    implementation(libs.webkit)
    implementation(libs.validator)
}

// Guava already contains this class; the separate copy would clash with it
configurations.matching { it.name.endsWith("RuntimeClasspath") }.configureEach {
    exclude(group = "com.google.guava", module = "listenablefuture")
}
