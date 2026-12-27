import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.connectan.lumen"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.connectan.claudehome"
        minSdk = 29
        targetSdk = 34
        versionCode = 19
        versionName = "4.0"
        resourceConfigurations += listOf("en", "ja", "zh-rCN", "zh-rTW", "ko", "es", "fr", "de", "pt-rBR", "ru")
    }

    // Two builds of the same app, differing only in where "recent apps" come from.
    // A (usage): the system's usage history — needs the user to grant "Usage access".
    // B (local): apps opened from Claude Home itself — no permission.
    flavorDimensions += listOf("recents", "edition")
    productFlavors {
        create("usage") { dimension = "recents" }
        create("local") { dimension = "recents" }
        // Two editions that can be installed side by side: the plain one, and the one for Nothing
        // phones (dot icons, collaboration wallpapers, Glyph Toys).
        create("standard") {
            dimension = "edition"
            buildConfigField("boolean", "NOTHING", "false")
        }
        create("nothing") {
            dimension = "edition"
            applicationIdSuffix = ".nothing"
            versionCode = 7
            versionName = "2.0"
            buildConfigField("boolean", "NOTHING", "true")
        }
    }

    // Local-only extras (git-ignored, never uploaded): built in only with -PcrossPet, so a normal build,
    // the kind that goes into a release, never carries them.
    if (providers.gradleProperty("crossPet").isPresent && file("src/crosspet").isDirectory) {
        sourceSets.getByName("main") {
            java.srcDir("src/crosspet/java")
            assets.srcDir("src/crosspet/assets")
        }
        // A separate app (its own id and name), so it sits beside the public build instead of replacing it.
        defaultConfig {
            versionNameSuffix = "-claude"
            applicationIdSuffix = ".claude"
        }
        sourceSets.getByName("main").res.srcDir("src/crosspet/res")
        sourceSets.maybeCreate("localStandard").res.srcDir("src/crosspet/res-standard")
        sourceSets.maybeCreate("localNothing").res.srcDir("src/crosspet/res-nothing")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the local debug key so the APK installs directly (no store upload).
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources { excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/*.kotlin_module", "META-INF/versions/**") }
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        htmlReport = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
}

// 笏笏 Power rules guard (CLAUDE.md) 笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏笏
// Fails the release build if the merged manifest, the sources or the dependency
// graph contain anything the power rules forbid.

abstract class PowerRulesCheck : DefaultTask() {
    @get:InputFile abstract val manifest: RegularFileProperty
    @get:InputFiles abstract val sources: ConfigurableFileCollection
    @get:Input abstract val dependencies: ListProperty<String>
    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val problems = mutableListOf<String>()
        val xml = manifest.get().asFile.readText()
        listOf(
            "android.permission.INTERNET", "android.permission.WAKE_LOCK", "android.permission.FOREGROUND_SERVICE",
            "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.USE_EXACT_ALARM", "<receiver",
        ).forEach { if (xml.contains(it)) problems += "manifest contains $it" }

        // The island's two event-driven services are the only ones allowed (CLAUDE.md).
        val allowed = setOf("IslandOverlayService", "IslandMediaService")
        Regex("<service\\b[^>]*?android:name=\"([^\"]+)\"").findAll(xml)
            .map { it.groupValues[1] }.filter { it.substringAfterLast('.') !in allowed }
            .forEach { problems += "manifest has service $it" }

        val forbiddenCode = listOf(
            "AlarmManager", "WorkManager", "JobScheduler", "newWakeLock", "startForegroundService", "startService(",
            "infiniteRepeatable", "rememberInfiniteTransition", "java.util.Timer",
            "scheduleAtFixedRate", "LiveWallpaper", "WallpaperService",
        )
        sources.asFileTree.matching { include("**/*.kt", "**/*.java") }.forEach { f ->
            val text = f.readText()
            forbiddenCode.forEach { if (text.contains(it)) problems += "${f.name} uses $it" }
            if (f.parentFile.name != "island") listOf("AccessibilityService", "NotificationListenerService")
                .forEach { if (text.contains(it)) problems += "${f.name} uses $it" }
        }

        val deps = dependencies.get()
        deps.filter { it.startsWith("com.google.android.gms") || it.startsWith("com.google.firebase") || it.contains("ads") && it.startsWith("com.google") }
            .forEach { problems += "forbidden dependency $it" }
        val thirdParty = deps.filterNot { it.startsWith("androidx.") || it.startsWith("org.jetbrains") || it.startsWith("com.google.guava:listenablefuture") || it.startsWith("project ") }

        val out = buildString {
            appendLine("Power rules check")
            appendLine("dependencies: ${deps.size}")
            if (thirdParty.isNotEmpty()) appendLine("non-AndroidX/Kotlin (review): $thirdParty")
            if (problems.isEmpty()) appendLine("OK") else problems.forEach { appendLine("FAIL: $it") }
        }
        report.get().asFile.writeText(out)
        if (problems.isNotEmpty()) throw GradleException(out)
        logger.lifecycle(out.trim())
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        tasks.register<PowerRulesCheck>("check${name}PowerRules") {
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            sources.from(fileTree("src") { include("main/java/**", "usage/java/**", "local/java/**", "nothing/java/**") })
            dependencies.set(provider {
                configurations.getByName("${variant.name}RuntimeClasspath").incoming.resolutionResult.allComponents
                    .map { it.id.displayName }
            })
            report.set(layout.buildDirectory.file("reports/power-rules-${variant.name}.txt"))
        }
    }
}
// Every release APK (assembleUsageRelease, assembleLocalRelease) runs its own check first.
tasks.matching { it.name.startsWith("assemble") && it.name.endsWith("Release") && it.name != "assembleRelease" }
    .configureEach { dependsOn("check" + name.removePrefix("assemble") + "PowerRules") }
