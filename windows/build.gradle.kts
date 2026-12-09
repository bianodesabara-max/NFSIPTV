import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.1.0"
    kotlin("plugin.serialization") version "2.1.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.0"
    id("org.jetbrains.compose") version "1.7.3"
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    // Motor de vídeo: libVLC (as DLLs do VLC vão junto no instalador, em recursos/windows/vlc)
    implementation("uk.co.caprica:vlcj:4.7.3")
}

kotlin {
    jvmToolchain(17)
}

compose.desktop {
    application {
        mainClass = "nfs.iptv.MainKt"
        jvmArgs += listOf("-Xmx1g", "-Dfile.encoding=UTF-8", "-Dsun.java2d.d3d=true")
        nativeDistributions {
            targetFormats(TargetFormat.Exe)
            packageName = "NFS IPTV"
            packageVersion = "1.0.0"
            description = "NFS IPTV - reprodutor de listas IPTV"
            vendor = "NFS"
            includeAllModules = true
            appResourcesRootDir.set(project.layout.projectDirectory.dir("recursos"))
            windows {
                iconFile.set(project.file("icone.ico"))
                upgradeUuid = "8d1f3a62-4b7e-4c55-9e2a-6f0b7c3d91a4"
                menuGroup = "NFS IPTV"
                shortcut = true
                menu = true
                perUserInstall = true
                dirChooser = false
            }
        }
    }
}
