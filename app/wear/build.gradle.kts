plugins { alias(libs.plugins.app) }

android {
    namespace = "com.tree.slipring.studio"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.tree.slipring.studio"   // phone and watch must match to talk to each other
        minSdk = 36
        targetSdk = 36
        versionCode = 200031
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
    packaging { resources { excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/{AL2.0,LGPL2.1}") } }

    testOptions { unitTests { isIncludeAndroidResources = true; isReturnDefaultValues = true } }
    // The tiles are written in the lettering of the face
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("tile-fonts").get().asFile)
}

val tileFonts by tasks.registering(Copy::class) {
    from(rootProject.file("../web/fonts")) { include("*.ttf") }
    into(layout.buildDirectory.dir("tile-fonts/fonts"))
}
tasks.configureEach { if (name.startsWith("merge") && name.endsWith("Assets") || name.startsWith("lint") || name.startsWith("generate") && name.contains("Lint")) dependsOn(tileFonts) }

dependencies {
    implementation(libs.activity)
    implementation(libs.core)
    implementation(libs.wearable)
    implementation(libs.tasks)
    implementation(libs.push)
    implementation(libs.tiles)
    implementation(libs.protolayout)
    implementation(libs.health)
    implementation(libs.futures)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
