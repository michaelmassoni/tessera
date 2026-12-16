package tessera.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * An app with native code in `src/main/cpp/CMakeLists.txt` (today only Recorder's whisper.cpp;
 * docs/decisions.md, 2026-12-16). NDK and CMake are pinned in the version catalog for
 * reproducible builds. Apply after `tessera.android.application`.
 */
class AndroidNativeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) =
        with(target) {
            extensions.configure<ApplicationExtension> {
                ndkVersion = libs.version("ndk")
                defaultConfig {
                    // 64-bit ARM phones, and x86_64 for the emulator. Elsewhere the app runs without its native code.
                    ndk { abiFilters += setOf("arm64-v8a", "x86_64") }
                    externalNativeBuild {
                        cmake {
                            // Several shared libraries use the C++ library, so it's shared too.
                            arguments += listOf("-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release")
                        }
                    }
                }
                // whisper.cpp also builds Parakeet, a speech model Recorder doesn't use.
                packaging { jniLibs { excludes += "**/libparakeet.so" } }
                externalNativeBuild {
                    cmake {
                        path = file("src/main/cpp/CMakeLists.txt")
                        version = libs.version("cmake")
                    }
                }
            }
        }
}
