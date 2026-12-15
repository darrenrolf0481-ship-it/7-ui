import java.io.File
import java.security.KeyStore
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

if (
    file("google-services.json").isFile ||
    file("src/debug/google-services.json").isFile ||
    file("src/release/google-services.json").isFile
) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.seven.companion"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.sevencompanion.kxmpzq"
        minSdk = 29
        targetSdk = 36
        versionCode = 20
        versionName = "20.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystoreProps = Properties().apply {
                listOf(
                    rootProject.file("keystore.properties"),
                    rootProject.file("signing.properties"),
                    rootProject.file("release.properties"),
                    rootProject.file("local.properties"),
                    rootProject.file(".env"),
                    file("keystore.properties"),
                    file("signing.properties")
                )
                    .filter { it.isFile }
                    .forEach { propsFile ->
                        runCatching {
                            propsFile.inputStream().use { load(it) }
                        }
                    }
            }

            fun normalizeKey(raw: String): String =
                raw.replace(Regex("([a-z])([A-Z])"), "$1_$2")
                    .uppercase()
                    .replace(Regex("[^A-Z0-9]+"), "_")
                    .trim('_')

            fun isExcludedKey(normalized: String): Boolean =
                listOf(
                    "DEBUG", "TRUST", "SSL", "TLS", "API_KEY", "GEMINI",
                    "FIREBASE", "OAUTH", "GITHUB", "SSH", "GPG", "HTTP", "PROXY"
                ).any { normalized.contains(it) }

            val candidateEntries: List<Pair<String, String>> = buildList {
                project.properties.forEach { (k, v) ->
                    val str = (v as? String)?.trim()
                    if (!str.isNullOrEmpty()) add(k to str)
                }
                System.getProperties().stringPropertyNames().forEach { k ->
                    val str = System.getProperty(k)?.trim()
                    if (!str.isNullOrEmpty()) add(k to str)
                }
                keystoreProps.stringPropertyNames().forEach { k ->
                    val str = keystoreProps.getProperty(k)?.trim()?.trim('"', '\'')
                    if (!str.isNullOrEmpty()) add(k to str)
                }
                System.getenv().forEach { (k, v) ->
                    val str = v.trim()
                    if (str.isNotEmpty()) add(k to str)
                }
            }

            fun findFirst(exactNames: List<String>, predicate: (String) -> Boolean): String? {
                for (name in exactNames) {
                    candidateEntries.firstOrNull { it.first == name }?.second?.let { return it }
                }
                return candidateEntries.firstOrNull { (k, _) ->
                    val norm = normalizeKey(k)
                    !isExcludedKey(norm) && predicate(norm)
                }?.second
            }

            val storeFilePath = findFirst(
                exactNames = listOf(
                    "android.injected.signing.store.file",
                    "RELEASE_STORE_FILE",
                    "RELEASE_STORE_PATH",
                    "RELEASE_KEYSTORE_FILE",
                    "RELEASE_KEYSTORE_PATH",
                    "KEYSTORE_FILE",
                    "KEYSTORE_PATH",
                    "KEY_STORE_FILE",
                    "KEY_STORE_PATH",
                    "SIGNING_STORE_FILE",
                    "SIGNING_STORE_PATH",
                    "SIGNING_KEYSTORE_FILE",
                    "SIGNING_KEYSTORE_PATH",
                    "SIGNING_KEY_STORE_FILE",
                    "SIGNING_KEY_STORE_PATH",
                    "ANDROID_KEYSTORE_PATH",
                    "ANDROID_KEYSTORE_FILE",
                    "UPLOAD_KEYSTORE_PATH",
                    "UPLOAD_KEYSTORE_FILE",
                    "UPLOAD_STORE_FILE",
                    "STORE_FILE",
                    "STORE_PATH",
                    "storeFile",
                    "storePath",
                    "keystoreFile",
                    "keystorePath"
                ),
                predicate = { norm ->
                    norm.endsWith("STORE_FILE") ||
                        norm.endsWith("STORE_PATH") ||
                        norm.endsWith("KEYSTORE_FILE") ||
                        norm.endsWith("KEYSTORE_PATH") ||
                        norm.endsWith("KEY_STORE_FILE") ||
                        norm.endsWith("KEY_STORE_PATH") ||
                        norm.endsWith("KEYSTORE_LOCATION") ||
                        norm == "KEYSTORE" ||
                        norm == "RELEASE_KEYSTORE" ||
                        norm == "UPLOAD_KEYSTORE" ||
                        norm == "SIGNING_KEYSTORE"
                }
            ) ?: listOf(
                rootProject.file("release.keystore"),
                rootProject.file("release.jks"),
                rootProject.file("upload.keystore"),
                rootProject.file("upload-keystore.jks"),
                rootProject.file("keystore.jks"),
                rootProject.file("signing.keystore"),
                file("release.keystore"),
                file("release.jks"),
                file("upload.keystore"),
                file("upload-keystore.jks"),
                file("keystore.jks")
            ).firstOrNull { it.isFile }?.absolutePath

            val candidateStoreFile = storeFilePath?.let { path ->
                val direct = File(path)
                when {
                    direct.isAbsolute -> direct
                    rootProject.file(path).isFile -> rootProject.file(path)
                    file(path).isFile -> file(path)
                    else -> rootProject.file(path)
                }
            }

            val resolvedStorePassword = findFirst(
                exactNames = listOf(
                    "android.injected.signing.store.password",
                    "RELEASE_STORE_PASSWORD",
                    "RELEASE_KEYSTORE_PASSWORD",
                    "RELEASE_STORE_PASS",
                    "RELEASE_KEYSTORE_PASS",
                    "RELEASE_PASSWORD",
                    "KEYSTORE_PASSWORD",
                    "KEYSTORE_PASS",
                    "KEYSTORE_PWD",
                    "KEY_STORE_PASSWORD",
                    "KEY_STORE_PASS",
                    "SIGNING_STORE_PASSWORD",
                    "SIGNING_KEYSTORE_PASSWORD",
                    "SIGNING_PASSWORD",
                    "ANDROID_KEYSTORE_PASSWORD",
                    "UPLOAD_KEYSTORE_PASSWORD",
                    "UPLOAD_STORE_PASSWORD",
                    "STORE_PASSWORD",
                    "STORE_PASS",
                    "STORE_PWD",
                    "storePassword",
                    "keystorePassword"
                ),
                predicate = { norm ->
                    norm.endsWith("STORE_PASSWORD") ||
                        norm.endsWith("STORE_PASS") ||
                        norm.endsWith("STORE_PWD") ||
                        norm.endsWith("KEYSTORE_PASSWORD") ||
                        norm.endsWith("KEYSTORE_PASS") ||
                        norm.endsWith("KEYSTORE_PWD") ||
                        norm.endsWith("KEY_STORE_PASSWORD") ||
                        norm.endsWith("KEY_STORE_PASS") ||
                        norm == "RELEASE_PASSWORD" ||
                        norm == "SIGNING_PASSWORD" ||
                        norm == "UPLOAD_PASSWORD"
                }
            )

            val resolvedKeyAlias = findFirst(
                exactNames = listOf(
                    "android.injected.signing.key.alias",
                    "RELEASE_KEY_ALIAS",
                    "RELEASE_ALIAS",
                    "KEY_ALIAS",
                    "KEYSTORE_ALIAS",
                    "KEY_STORE_ALIAS",
                    "STORE_ALIAS",
                    "SIGNING_KEY_ALIAS",
                    "SIGNING_ALIAS",
                    "ANDROID_KEY_ALIAS",
                    "UPLOAD_KEY_ALIAS",
                    "CERT_ALIAS",
                    "ALIAS",
                    "keyAlias",
                    "alias"
                ),
                predicate = { norm ->
                    norm.endsWith("KEY_ALIAS") ||
                        norm.endsWith("KEYSTORE_ALIAS") ||
                        norm.endsWith("STORE_ALIAS") ||
                        norm.endsWith("SIGNING_ALIAS") ||
                        norm.endsWith("RELEASE_ALIAS") ||
                        norm.endsWith("UPLOAD_ALIAS") ||
                        norm.endsWith("CERT_ALIAS") ||
                        norm == "ALIAS"
                }
            ) ?: if (candidateStoreFile != null && candidateStoreFile.isFile && !resolvedStorePassword.isNullOrBlank()) {
                runCatching {
                    val ks = KeyStore.getInstance(KeyStore.getDefaultType())
                    candidateStoreFile.inputStream().use { ks.load(it, resolvedStorePassword.toCharArray()) }
                    ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) }
                }.getOrNull()
            } else {
                null
            }

            val resolvedKeyPassword = findFirst(
                exactNames = listOf(
                    "android.injected.signing.key.password",
                    "RELEASE_KEY_PASSWORD",
                    "RELEASE_KEY_PASS",
                    "RELEASE_KEY_PWD",
                    "KEY_PASSWORD",
                    "KEY_PASS",
                    "KEY_PWD",
                    "SIGNING_KEY_PASSWORD",
                    "ANDROID_KEY_PASSWORD",
                    "UPLOAD_KEY_PASSWORD",
                    "keyPassword"
                ),
                predicate = { norm ->
                    (norm.endsWith("KEY_PASSWORD") || norm.endsWith("KEY_PASS") || norm.endsWith("KEY_PWD")) &&
                        !norm.endsWith("KEYSTORE_PASSWORD") &&
                        !norm.endsWith("KEYSTORE_PASS") &&
                        !norm.endsWith("KEYSTORE_PWD") &&
                        !norm.endsWith("STORE_PASSWORD") &&
                        !norm.endsWith("STORE_PASS") &&
                        !norm.endsWith("STORE_PWD")
                }
            ) ?: resolvedStorePassword

            if (
                candidateStoreFile != null &&
                candidateStoreFile.isFile &&
                !resolvedStorePassword.isNullOrBlank() &&
                !resolvedKeyAlias.isNullOrBlank() &&
                !resolvedKeyPassword.isNullOrBlank()
            ) {
                storeFile = candidateStoreFile
                storePassword = resolvedStorePassword
                keyAlias = resolvedKeyAlias
                keyPassword = resolvedKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

androidComponents {
    finalizeDsl { extension ->
        val releaseSigning = extension.signingConfigs.findByName("release")
        if (releaseSigning?.storeFile?.isFile != true) {
            extension.buildTypes.getByName("release").signingConfig = null
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.documentfile)

    implementation(libs.okhttp)
    implementation(libs.moshi)
    implementation(libs.moshi.kotlin)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime.ktx)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.ai)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.appcheck.recaptcha)
    implementation(libs.firebase.appcheck.debug)

    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
