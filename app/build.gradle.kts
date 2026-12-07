import java.net.URI
import org.gradle.kotlin.dsl.support.serviceOf
import com.mikepenz.aboutlibraries.plugin.DuplicateMode

plugins {
    alias(libs.plugins.aboutLibs)
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kapt)
    alias(libs.plugins.kotlin)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.ksp)
}

android {
    compileSdk = 36

    namespace = "at.bitfire.icsdroid"

    defaultConfig {
        applicationId = "at.bitfire.icsdroid"
        minSdk = 23
        targetSdk = 36

        versionCode = 94
        versionName = "2.4.5"

        setProperty("archivesBaseName", "icsx5-$versionCode-$versionName")

        testInstrumentationRunner = "at.bitfire.icsdroid.HiltTestRunner"

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true

        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    java {
        toolchain {
            languageVersion = JavaLanguageVersion.of(21)
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("standard") {}
        create("gplay") {}
    }

    signingConfigs {
        create("bitfire_apk") {
            storeFile = file(System.getenv("ANDROID_KEYSTORE") ?: "/dev/null")
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
        create("bitfire_aab") {
            storeFile = file(System.getenv("ANDROID_KEYSTORE") ?: "/dev/null")
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("UPLOAD_KEY_ALIAS")
            keyPassword = System.getenv("UPLOAD_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android.txt"), "proguard-rules.pro")

            productFlavors.getByName("standard").signingConfig = signingConfigs.getByName("bitfire_apk")
            productFlavors.getByName("gplay").signingConfig = signingConfigs.getByName("bitfire_aab")
        }
    }

    lint {
        disable.addAll(
            listOf("ExtraTranslation", "MissingTranslation", "InvalidPackage", "OnClick")
        )
    }

    packaging {
        resources {
            excludes += "META-INF/*.md"
        }
    }

    androidResources {
        @Suppress("UnstableApiUsage")
        generateLocaleConfig = true
    }
}

/*
 * "Convert To TZ": download the latest IANA tz database and the Unicode CLDR Windows→IANA
 * mapping at build time and compile them into app assets, so every build ships current rules
 * (independent of the tz data on the device). Override with -PtzdataUrl=… if needed.
 */
val tzdbOutDir = layout.buildDirectory.dir("generated/tzdb/assets")
val tzdbCompiler: Configuration by configurations.creating
dependencies { tzdbCompiler(libs.threetenbp) }

val compileIanaTzdb by tasks.registering {
    val tzdataUrl = (findProperty("tzdataUrl") as String?) ?: "https://data.iana.org/time-zones/tzdata-latest.tar.gz"
    val windowsZonesUrl = "https://raw.githubusercontent.com/unicode-org/cldr/main/common/supplemental/windowsZones.xml"
    val outDir = tzdbOutDir
    val compilerCp: FileCollection = files(tzdbCompiler)
    val execOps = project.serviceOf<org.gradle.process.ExecOperations>()
    val work = layout.buildDirectory.dir("tzdb-work")
    outputs.dir(outDir)
    outputs.upToDateWhen { false }      // always fetch the latest release
    doLast {
        val workDir = work.get().asFile.apply { deleteRecursively(); mkdirs() }
        val tarball = File(workDir, "tzdata.tar.gz")
        URI(tzdataUrl).toURL().openStream().use { input -> tarball.outputStream().use { input.copyTo(it) } }
        val extract = File(workDir, "src").apply { mkdirs() }
        execOps.exec { commandLine("tar", "xzf", tarball.absolutePath, "-C", extract.absolutePath) }
        val version = File(extract, "version").readText().trim()
        val versionDir = File(workDir, "compile/$version").apply { mkdirs() }
        listOf("africa", "antarctica", "asia", "australasia", "backward", "etcetera", "europe", "northamerica", "southamerica", "leapseconds")
            .forEach { File(extract, it).copyTo(File(versionDir, it), overwrite = true) }
        val datDir = File(workDir, "dat")
        execOps.javaexec {
            classpath = compilerCp
            mainClass.set("org.threeten.bp.zone.TzdbZoneRulesCompiler")
            args("-srcdir", File(workDir, "compile").absolutePath, "-dstdir", datDir.absolutePath, "-unpacked")
        }
        val dest = File(outDir.get().asFile, "tzdb").apply { deleteRecursively(); mkdirs() }
        File(datDir, "TZDB.dat").copyTo(File(dest, "TZDB.dat"), overwrite = true)
        File(extract, "zone1970.tab").copyTo(File(dest, "zone1970.tab"), overwrite = true)
        File(dest, "version").writeText(version)
        URI(windowsZonesUrl).toURL().openStream().use { input -> File(dest, "windowsZones.xml").outputStream().use { input.copyTo(it) } }
        println("Bundled IANA tzdata $version")
    }
}

android.sourceSets.getByName("main").assets.srcDir(tzdbOutDir)
tasks.named("preBuild") { dependsOn(compileIanaTzdb) }

configurations {
    configureEach {
        // exclude modules which are in conflict with system libraries
        exclude(module = "commons-logging")
        exclude(group = "org.json", module = "json")

        // Groovy requires SDK 26+, and it"s not required, so exclude it
        exclude(group = "org.codehaus.groovy")
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines)
    coreLibraryDesugaring(libs.desugaring)

    // Force this Conscrypt version for 16Kb page size
    // This is not-needed after upgrading to the latest synctools version
    implementation("org.conscrypt:conscrypt-android:2.5.3")

    implementation(libs.bitfire.cert4android)
    implementation(libs.bitfire.synctools)
    // IANA time zone rules for "Convert To TZ"; data is compiled from latest tzdata, see compileIanaTzdb
    implementation(variantOf(libs.threetenbp) { classifier("no-tzdb") })

    implementation(libs.compose.dialogs.color)
    implementation(libs.compose.dialogs.core)

    // Hilt
    implementation(libs.hilt.android.base)
    ksp(libs.androidx.hilt.compiler)
    ksp(libs.hilt.android.compiler)

    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.activityCompose)
    implementation(libs.androidx.appCompat)
    implementation(libs.androidx.core)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.work.runtime)

    // Jetpack Compose
    implementation(libs.compose.material3)
    implementation(libs.compose.materialIconsExtended)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.ui.toolingPreview)
    implementation(libs.compose.runtime.livedata)

    implementation(libs.aboutLibs.core)
    implementation(libs.aboutLibs.compose)
    implementation(libs.aboutLibs.compose.core)
    implementation(libs.jodaTime)

    implementation(libs.ktor.core)
    implementation(libs.ktor.okhttp)
    implementation(libs.okhttp.brotli)

    // Room Database
    implementation(libs.room.base)
    ksp(libs.room.compiler)

    implementation(libs.confettiKit)

    implementation(libs.kotlinx.serialization.core)

    // for tests
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.arch.core.testing)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.ktor.mock)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.hilt.android.testing)

    testImplementation(libs.junit)
}

aboutLibraries {
    library.duplicationMode = DuplicateMode.MERGE
    collect.includePlatform = false
}
