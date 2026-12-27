plugins {
    id("aiostreams.android.library")
}

android {
    namespace = "io.github.viren070.aiostreams.exoplayer"

    defaultConfig {
        ndk.abiFilters += project.shippedAbis
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.android.cmake.get()
        }
    }
}

dependencies {
    compileOnly("androidx.annotation:annotation-jvm:1.9.1")
    testImplementation("junit:junit:4.13.2")
    implementation(project(":playback"))
    api(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    // libass for the subtitles, and FFmpeg for the sound the device can't decode.
    implementation(project(":libs"))
}
