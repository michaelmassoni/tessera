{
  description = "Tessera: optional Nix dev shell (JDK + Android SDK). Not required for building; CI uses standard GitHub runners.";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = { android_sdk.accept_license = true; allowUnfree = true; };
      };
      buildToolsVersion = "37.0.0";
      # imageApi: null = no emulator; otherwise the API level of the AOSP (no Google APIs) image.
      mkSdk = imageApi: pkgs.androidenv.composeAndroidPackages ({
        # 37.1: compileSdk (Compose 1.13 needs it); 37.0: the emulator image and targetSdk.
        platformVersions = [ "37.0" "37.1" ] ++ pkgs.lib.optional (imageApi != null && imageApi != "37.0") imageApi;
        buildToolsVersions = [ buildToolsVersion ];
        # Recorder builds whisper.cpp (docs/recorder.md). Keep in step with ndk and cmake in libs.versions.toml.
        includeNDK = true;
        ndkVersions = [ "30.0.16248370" ];
        cmakeVersions = [ "4.1.2" ];
      } // pkgs.lib.optionalAttrs (imageApi != null) {
        includeEmulator = true;
        includeSystemImages = true;
        systemImageTypes = [ "default" ];
        abiVersions = [ "x86_64" ];
      });
      mkShell = imageApi:
        let
          android = mkSdk imageApi;
          sdk = "${android.androidsdk}/libexec/android-sdk";
        in pkgs.mkShell {
          packages = [ pkgs.jdk21 pkgs.android-tools pkgs.ccache android.androidsdk ];
          # Recorder's debug C++ (whisper.cpp) compiles through ccache (AndroidNativeConventionPlugin).
          TESSERA_CCACHE = "${pkgs.ccache}/bin/ccache";
          ANDROID_HOME = sdk;
          ANDROID_SDK_ROOT = sdk;
          JAVA_HOME = "${pkgs.jdk21}";
          # AGP downloads a dynamically linked aapt2 from Maven that cannot run on NixOS; use the SDK's.
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildToolsVersion}/aapt2";
          shellHook = ''
            # The main checkout, also when the shell starts in one of its worktrees.
            main="$(dirname "$(git rev-parse --path-format=absolute --git-common-dir 2>/dev/null || echo "$PWD/.git")")"
            # One .android for every worktree: the same debug key (so a worktree's build installs
            # over the emulator's apps) and the same AVDs.
            export ANDROID_USER_HOME="$main/.android"
            export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
            # Paths under the main checkout (worktrees included) are hashed relative to it, so
            # every worktree shares one cache.
            export CCACHE_BASEDIR="$main"
            export CCACHE_NOHASHDIR=true
          '';
        };
    in {
      devShells.${system} = {
        default = mkShell null;
        # nix develop .#emulator        -> emulator + API 37 AOSP x86_64 image (target SDK)
        emulator = mkShell "37.0";
        # nix develop .#emulator-minsdk -> emulator + API 31 AOSP x86_64 image (min SDK, Android 12)
        emulator-minsdk = mkShell "31";
      };
    };
}
