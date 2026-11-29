import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

interface PackagingServices {
    @get:Inject val execOperations: ExecOperations
}
val packagingExec = objects.newInstance<PackagingServices>().execOperations

// Single source of truth for the app version: the Android versionName AND the in-app "About" version both
// derive from this (the latter via the generated constant below, so it can never drift — which is how it
// got stuck at 0.1.0). Keep in lockstep with the iOS CFBundleShortVersionString in iosApp/iosApp/Info.plist.
val appVersionName = "2.6.7"
extra["appVersionName"] = appVersionName

// Emit a commonMain constant from [appVersionName] so the displayed version always matches the build.
val generateAppVersion by tasks.registering {
    val outDir = layout.buildDirectory.dir("generated/appversion")
    inputs.property("v", appVersionName)
    outputs.dir(outDir)
    doLast {
        outDir.get().file("dev/ccpocket/app/AppVersion.kt").asFile.apply {
            parentFile.mkdirs()
            writeText("package dev.ccpocket.app\n\n/** Generated from build.gradle.kts appVersionName — do not edit. */\ninternal const val APP_VERSION = \"$appVersionName\"\n")
        }
    }
}

kotlin {
    jvmToolchain(17)
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") } // SecureStore is an expect object (Beta API, stable enough)
    android {
        namespace = "dev.ccpocket.app.shared"
        compileSdk = libs.versions.androidCompileSdk.get().toInt()
        minSdk = libs.versions.androidMinSdk.get().toInt()
        androidResources.enable = true
        withHostTest {}
    }
    jvm("desktop")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        val desktopMain by getting

        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.compose.ui)
            implementation(libs.compose.resources) // localized strings (en default, values-zh)
            implementation(project(":protocol"))
            implementation(project(":observability"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.websockets)
            implementation(libs.qrkit) // in-app camera QR scanner (ios/android/desktop)
            implementation(libs.highlights) // syntax highlighting for chat code blocks (issue #51); Android consumes its jvm variant
        }
        androidMain.dependencies {
            implementation(project(":observability-sentry"))
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.biometric) // App Lock (issue #109): BiometricPrompt + FragmentActivity
            implementation(libs.androidx.window) // fold-aware device class (issue #378): an unfolded foldable stays a phone
            implementation(libs.ktor.client.cio)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.cryptography.provider.jdk) // E2E crypto provider (registers on this target)
            implementation(project.dependencies.platform(libs.firebase.bom))
            implementation(libs.firebase.analytics)
            implementation(libs.firebase.crashlytics)
            implementation(libs.firebase.messaging) // FCM push (task-complete notifications)
            implementation(libs.peekaboo) // image picker + resize (android variant)
        }
        desktopMain.dependencies {
            implementation(project(":observability-sentry"))
            implementation(compose.desktop.currentOs)
            implementation(libs.ktor.client.cio)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.cryptography.provider.jdk)
            // Pure-Java QR matrix generation for the desktop invite card (#251). Rendering is done by
            // Compose Canvas; keeping this explicit avoids qr-kit's BufferedImage -> Skiko bitmap bridge,
            // whose first static initialization failed in the packaged Windows app.
            implementation(libs.nayuki.qrcodegen)
            implementation(libs.jna) // objc bridge: bundle-identity macOS notifications (issue #99); inert off-mac
            // embedded terminal (issue #153): JediTerm Swing widget + local PTY — desktop target ONLY
            implementation(libs.jediterm.core)
            implementation(libs.jediterm.ui)
            implementation(libs.pty4j)
            // Embedded HTML preview: WebKit via JavaFX, bundled for this build host (no first-use
            // runtime download). Explicit classifiers avoid Maven's OS profile choosing x64 on ARM.
            val os = System.getProperty("os.name").lowercase()
            val arm = System.getProperty("os.arch") in setOf("aarch64", "arm64")
            val javafxPlatform = when {
                os.contains("mac") -> if (arm) "mac-aarch64" else "mac"
                os.contains("win") -> "win"
                else -> if (arm) "linux-aarch64" else "linux"
            }
            listOf("base", "graphics", "controls", "media", "web", "swing").forEach { module ->
                implementation("org.openjfx:javafx-$module:21.0.12:$javafxPlatform") { isTransitive = false }
            }
        }
        iosMain.dependencies {
            implementation(libs.compose.ui.backhandler) // iOS screen-edge back gesture → SystemBackHandler
            implementation(libs.ktor.client.darwin)
            implementation(libs.cryptography.provider.openssl3.prebuilt) // Apple provider lacks ECDH at 0.4.0
            implementation(libs.peekaboo) // image picker + resize (ios native variant)
        }
        commonTest.dependencies {
            implementation(kotlin("test")) // Native-run coverage for commonMain logic (e.g. regex constructs K/N must accept)
            implementation(libs.kotlinx.coroutines.test)
        }
        val desktopTest by getting
        desktopTest.dependencies {
            implementation(libs.ktor.client.mock)
            implementation(compose.desktop.currentOs) // skiko runtime for headless ui-test rendering
            implementation(libs.compose.ui.test)
            implementation(kotlin("test"))
            implementation(libs.zxing.core) // independent decode oracle for the desktop QR matrix test
        }
    }
}

// wire the generated version constant into commonMain (drives the in-app About row)
kotlin.sourceSets.getByName("commonMain").kotlin.srcDir(generateAppVersion)


compose.resources {
    packageOfResClass = "dev.ccpocket.app.resources"
}

// The jpackage identity: the .app directory, launcher and Windows install path. "CC Pocket" is the
// compatibility default every existing install self-updates in place (docs/PAIRLET-COMPATIBILITY.md).
// The macOS release ALSO builds a second image with -PdesktopPackageName=Pairlet for new installs
// (same bundle id and data, published under pairlet-desktop-* asset names) — see docs/PAIRLET-ROLLOUT.md.
val desktopPackageName = (findProperty("desktopPackageName") as String?)?.takeIf { it.isNotBlank() } ?: "CC Pocket"
require(desktopPackageName == "CC Pocket" || desktopPackageName == "Pairlet") { "Unknown desktopPackageName: $desktopPackageName" }

compose.desktop {
    application {
        mainClass = "dev.ccpocket.app.MainKt"
        // TRUE native macOS fullscreen (issue #94) drives com.apple.eawt via reflection, but java.desktop
        // doesn't export that package to the classpath (unnamed) module — so a reflective invoke throws
        // IllegalAccessException without this flag. Gated to macOS build/run hosts: on Windows/Linux the
        // package doesn't exist and the flag would only emit a startup warning (and MacWindow no-ops there
        // anyway). macOS DMGs are built on macOS hosts, so the packaged app launcher inherits it too.
        // single-token "--add-exports=…" form on purpose: jpackage maps each jvmArgs entry to one
        // --java-options value, so a split "--add-exports" + value would break the packaged launcher.
        if (System.getProperty("os.name").lowercase().contains("mac")) {
            jvmArgs += "--add-exports=java.desktop/com.apple.eawt=ALL-UNNAMED"
        }
        nativeDistributions {
            // jpackage picks the formats compatible with the BUILD HOST: Dmg on macOS, Msi on Windows,
            // Deb + Rpm on Linux (#379). Adding the Linux formats registers packageDeb/packageRpm only on
            // Linux hosts, so the macOS/Windows release jobs keep producing exactly the same artifacts.
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm)
            // ReleaseClient uses JDK HttpClient. Compose's automatic jdeps pass misses that dependency
            // through the KMP protocol jar, so v1.9.0 shipped a seven-module runtime without java.net.http
            // and update checks failed before touching the network (#305).
            // WebKit/JFXPanel also reach JDK modules that jdeps misses through their native/reflective
            // paths. In particular, SwingInterOpUtils lives in jdk.unsupported.desktop, not java.desktop.
            modules("java.net.http", "java.scripting", "jdk.jsobject", "jdk.unsupported", "jdk.unsupported.desktop", "jdk.xml.dom")
            // Compatibility identity: also controls the .app directory, executable and Windows install path.
            // Keep this stable; Pairlet's device name is separate metadata (see docs/PAIRLET-COMPATIBILITY.md).
            packageName = desktopPackageName
            packageVersion = "2.6.7"
            windows {
                // From the verified v1.9.8 MSI. Changing the displayed name must not create a second product.
                upgradeUuid = "230d5f5e-4c7a-3de9-98ee-6e492cccb7d0"
                menu = true
                shortcut = true
                iconFile.set(project.file("desktop-icons/cc-pocket.ico"))
            }
            linux {
                // jpackage derives the deb/rpm package name from --name when --linux-package-name is
                // absent, and "CC Pocket" is not a legal dpkg name (space + uppercase). Pin the historic
                // CLI/service spelling instead — it is what `cc-pocket-daemon`, the systemd unit and
                // ~/.cc-pocket already use, so nothing new appears in a Linux user's namespace.
                // The app image directory / launcher stay "CC Pocket" (driven by the global packageName),
                // which is what scripts/smoke-desktop-image.sh and the brand contract expect.
                packageName = "cc-pocket"
                // Debian Section / RPM Group. Pairlet is a developer tool, not a general utility.
                appCategory = "devel"
                // Debian control file requires a maintainer; jpackage writes a bare "Unknown" otherwise
                // and lintian rejects that. Deliberately a GitHub noreply address, never a personal one.
                debMaintainer = "heypandax <heypandax@users.noreply.github.com>"
                // rpmbuild refuses to build without a License tag; the repository is MIT.
                rpmLicenseType = "MIT"
                // Desktop entry: freedesktop main category, and shortcut=true is what makes jpackage emit
                // the .desktop file at all (without it the package installs but never shows in the menu).
                menuGroup = "Development"
                shortcut = true
                // jpackage wants a PNG on Linux (.icns/.ico are rejected). Reuse the 256px launcher icon
                // that scripts/generate-brand-icons.py already keeps in lockstep with the other platforms.
                iconFile.set(project.file("src/desktopMain/resources/app-icon.png"))
            }
            macOS {
                bundleID = "dev.ccpocket.app"
                dockName = "Pairlet"
                iconFile.set(project.file("desktop-icons/cc-pocket.icns"))
                // Developer ID signing — pass -PccpocketSignId="Developer ID Application: … (TEAMID)".
                // Off by default so unsigned dev builds still work. Notarization is done after packaging
                // (xcrun notarytool) so the DMG installs with no Gatekeeper warning.
                (findProperty("ccpocketSignId") as String?)?.takeIf { it.isNotBlank() }?.let { id ->
                    signing {
                        sign.set(true)
                        identity.set(id)
                    }
                }
            }
        }
    }
}

// Forward -PccpocketLive=1 to the test JVM. Gates DesktopLiveTest, which connects to a real daemon and so
// must stay opt-in (skipped by default in local + CI runs).
//
// The desktop SecureStore actual normally writes ~/.cc-pocket-app/store.properties. Repository/UI tests
// exercise that actual and used to mutate the developer's live settings: the last context-window test left
// a 200k catch-all behind, so a real 628k / 1M Opus session displayed 316%. Give each Test task a private,
// freshly-cleared store instead. A task-specific path also keeps parallel test tasks from sharing state.
tasks.withType(org.gradle.api.tasks.testing.Test::class.java).configureEach {
    systemProperty("ccpocket.live", providers.gradleProperty("ccpocketLive").getOrElse("0"))
    val testStore = temporaryDir.resolve("secure-store.properties")
    systemProperty("ccpocket.secureStore.file", testStore.absolutePath)
    // Same reasoning for DesktopCrashGuard (#251): its `note()` path is exercised by tests, and it must
    // not append to the developer's real ~/Library/Logs/cc-pocket/desktop.err.log while doing so.
    val testCrashLog = temporaryDir.resolve("desktop.err.log")
    systemProperty("ccpocket.desktopLog.file", testCrashLog.absolutePath)
    // The offscreen screenshot generators resolve Compose resources through the test JVM's default
    // locale, so a capture silently inherits whatever the developer's machine is set to (a zh_CN
    // laptop produced a half-Chinese English screenshot). marketing/site/generate-assets.sh pins it
    // per language; unset, nothing changes.
    providers.environmentVariable("CCP_CAPTURE_LOCALE").orNull?.let { tag ->
        val zh = tag.startsWith("zh")
        systemProperty("user.language", if (zh) "zh" else "en")
        systemProperty("user.country", if (zh) "CN" else "US")
    }
    doFirst { testStore.delete(); testCrashLog.delete() }
}

// MSI ProductName and shortcut labels are display metadata. jpackage's packageName must stay stable
// for file paths, so apply the display-only transaction before any signing/checksum/upload step.
if (System.getProperty("os.name").lowercase().contains("win")) {
    tasks.matching { it.name == "packageMsi" }.configureEach {
        inputs.file(rootProject.file("scripts/brand-windows-msi.ps1"))
        doLast {
            val packages = layout.buildDirectory.dir("compose/binaries/main/msi").get().asFile
                .listFiles { file -> file.extension == "msi" }.orEmpty()
            check(packages.size == 1) { "Expected exactly one candidate MSI, found ${packages.size}" }
            packagingExec.exec {
                commandLine("powershell", "-NoProfile", "-File", rootProject.file("scripts/brand-windows-msi.ps1"),
                    "-Path", packages.single().absolutePath)
            }
        }
    }
}

// #385 / JDK-8380085: the JDK 17 Linux launcher can partially read its pipe when
// the expanded classpath exceeds the pipe capacity, then SIGSEGV before JVM init.
// Keep the exact ordered classpath in a manifest JAR; deb/rpm/AppImage all consume
// this completed image. No changes to the runtime or rendering backend are needed.
if (System.getProperty("os.name").lowercase().contains("linux")) {
    tasks.matching { it.name == "createDistributable" }.configureEach {
        inputs.file(rootProject.file("scripts/compact-linux-classpath.py"))
        doLast {
            packagingExec.exec {
                commandLine("python3", rootProject.file("scripts/compact-linux-classpath.py"),
                    layout.buildDirectory.dir("compose/binaries/main/app/$desktopPackageName").get().asFile)
            }
        }
    }
    // Compose's Linux installer tasks build a separate image by default. Feed
    // them the completed image so the compact classpath survives deb/rpm packaging.
    tasks.withType(org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask::class.java)
        .matching { it.name == "packageDeb" || it.name == "packageRpm" }
        .configureEach {
            dependsOn("createDistributable")
            appImage.set(layout.buildDirectory.dir("compose/binaries/main/app/$desktopPackageName"))
        }
}

// jpackage derives CFBundleName from packageName. Finish the private image and re-seal its
// outer signature using the same identity BEFORE packageDmg consumes it; never mutate an installed app.
if (System.getProperty("os.name").lowercase().contains("mac")) {
    tasks.matching { it.name == "createDistributable" }.configureEach {
        inputs.file(rootProject.file("scripts/brand-macos-image.py"))
        doLast {
            packagingExec.exec {
                commandLine("python3", rootProject.file("scripts/brand-macos-image.py"),
                    "--app", layout.buildDirectory.dir("compose/binaries/main/app/$desktopPackageName.app").get().asFile,
                    "--identity", (findProperty("ccpocketSignId") as String?)?.takeIf { it.isNotBlank() } ?: "-")
            }
        }
    }
}
