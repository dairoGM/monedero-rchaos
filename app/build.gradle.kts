import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Clave de firma propia, fuera de git. Sin ella no se pueden publicar actualizaciones.
val signing = Properties().apply {
    rootProject.file("keystore/keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// Direccion y clave publica del servidor, fuera de git. Ver supabase.properties.example.
val supabase = Properties().apply {
    val f = rootProject.file("supabase.properties")
    if (!f.exists()) error("Falta supabase.properties: copia supabase.properties.example y rellénalo.")
    f.inputStream().use { load(it) }
}

// La app de los clientes va dentro de esta, para compartirla. Es un proyecto aparte, en la carpeta de al lado.
val clientProject = rootProject.file("../Monedero-RChaos-Cliente")
val clientVersion = clientProject.resolve("package.json").takeIf { it.exists() }?.let { Regex("\"version\": \"([^\"]+)\"").find(it.readText())?.groupValues?.get(1) }
    ?: error("Falta el proyecto de la app de clientes en $clientProject.")

abstract class BundleClientApp : DefaultTask() {
    @get:InputFiles abstract val apk: ConfigurableFileCollection
    @get:OutputDirectory abstract val out: DirectoryProperty
    @TaskAction fun copy() {
        val f = apk.singleFile
        if (!f.exists()) error("Falta ${f.name}: ejecuta «npm run apk -- --real» en ${f.parent}.")
        f.copyTo(out.file("mi-monedero.apk").get().asFile, overwrite = true)
    }
}
val bundleClientApp = tasks.register<BundleClientApp>("bundleClientApp") { apk.from(clientProject.resolve("MiMonederoRChaos-$clientVersion.apk")) }
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(bundleClientApp, BundleClientApp::out) } }

android {
    namespace = "com.rchaos.monedero"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rchaos.monedero"
        minSdk = 26
        targetSdk = 36
        versionCode = 24
        versionName = "1.8.10"
        buildConfigField("String", "CLIENT_VERSION", "\"$clientVersion\"")
        buildConfigField("String", "SUPABASE_URL", "\"${supabase.getProperty("url")}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${supabase.getProperty("key")}\"")
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file("keystore/monedero.jks")
            storePassword = signing.getProperty("password")
            keyAlias = "monedero"
            keyPassword = signing.getProperty("password")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "1536m"
            it.maxParallelForks = 2
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("monedero.url", System.getenv("MONEDERO_URL") ?: "")
            // Servidor propio para el recorrido: asi corre a la vez que las pruebas de sincronizacion.
            it.systemProperty("monedero.url2", System.getenv("MONEDERO_URL_2") ?: "")
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("monedero.shots", rootProject.file("capturas").absolutePath)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    implementation(libs.retrofit.core)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.security.crypto)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime.ktx)

    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.mlkit.barcode) // modelo incluido en la APK: lee sin conexion
    implementation(libs.zxing.core) // crea el QR de las tarjetas; ML Kit solo lee

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }
