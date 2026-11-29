plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.metro)
    id("android-module-dependencies")
    id("test-module-dependencies")
    id("jacoco-module-dependencies")
}

android {
    namespace = "app.aaps.plugins.pebble"
}

dependencies {
    implementation(project(":core:interfaces"))
    implementation(project(":core:keys"))
    implementation(project(":core:objects"))
    implementation(project(":core:data"))
    implementation(project(":shared:impl"))
    implementation(project(":core:ui"))
    implementation(libs.androidx.preference)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation("io.rebble.pebblekit2:client:1.3.2")

    testImplementation(libs.org.junit.jupiter.api)
    testRuntimeOnly(libs.org.junit.jupiter.engine)
    testImplementation(libs.org.mockito.kotlin)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":shared:tests"))
}
