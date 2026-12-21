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
            pluginManager.apply("tessera.android.abi64")
            extensions.configure<ApplicationExtension> {
                ndkVersion = libs.version("ndk")
                defaultConfig {
                    externalNativeBuild {
                        cmake {
                            // Several shared libraries use the C++ library, so it's shared too.
                            arguments += listOf("-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release")
                        }
                    }
                }
                // Local debug builds go through ccache when `nix develop` provides it, so a new
                // worktree reuses the C++ another one compiled instead of spending 10+ minutes on it.
                // Never release builds: those stay exactly what CI and F-Droid build.
                providers.environmentVariable("TESSERA_CCACHE").orNull?.takeIf { it.isNotBlank() }?.let { ccache ->
                    buildTypes.getByName("debug").externalNativeBuild {
                        cmake {
                            arguments += listOf("-DCMAKE_C_COMPILER_LAUNCHER=$ccache", "-DCMAKE_CXX_COMPILER_LAUNCHER=$ccache")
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
