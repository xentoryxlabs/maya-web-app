import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutinesSwing)
}

val desktopJdk = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(21))
    vendor.set(JvmVendorSpec.ADOPTIUM)
}
java { toolchain { languageVersion.set(JavaLanguageVersion.of(21)); vendor.set(JvmVendorSpec.ADOPTIUM) } }
tasks.withType<JavaExec>().configureEach {
    javaLauncher.set(desktopJdk)
    if (System.getProperty("os.name").startsWith("Windows")) jvmArgs("-Djdk.net.unixdomain.tmpdir=.")
}

compose.desktop {
    application {
        mainClass = "com.xentoryxlabs.mayacompanion.MainKt"
        javaHome = desktopJdk.get().metadata.installationPath.asFile.absolutePath
        if (System.getProperty("os.name").startsWith("Windows")) jvmArgs("-Djdk.net.unixdomain.tmpdir=.")
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "Maya"
            packageVersion = "1.0.1"
            description = "Maya for desktop: your Maya, update and control"
            vendor = "Xentoryx Labs"
            modules("java.desktop", "java.prefs", "java.logging", "java.naming", "java.net.http", "jdk.unsupported", "jdk.crypto.ec", "java.management", "java.instrument", "java.scripting", "jdk.jsobject", "jdk.xml.dom", "jdk.unsupported.desktop")
            windows { iconFile.set(project.file("icons/maya.ico")); menuGroup = "MAYA"; shortcut = true; dirChooser = true; perUserInstall = true; upgradeUuid = "b3a1e0a4-6c53-4f7e-9d0a-6e2b8c1f4a11" }
        }
    }
}
