#!/usr/bin/env bash
set -euo pipefail

# Standalone emulator test runner for .github/workflows/android-emulator.yml.
# reactivecircus/android-emulator-runner@v2 executes each line of an inline
# `script:` block in a separate `/usr/bin/sh -c` subprocess, which breaks
# multi-line Bash constructs such as arrays.

if [ "$#" -ne 1 ]; then
  echo "Usage: $0 <x86_64|arm64-v8a>" >&2
  exit 2
fi

ABI="$1"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "$SCRIPT_DIR/../app/android" && pwd)"

cd "$ANDROID_DIR"

case "$ABI" in
  x86_64)
    CLASSES=(
      io.github.kkkhs.pocketrun.Chapter6WorkspaceIntegrationTest
      io.github.kkkhs.pocketrun.Chapter10ContextIntegrationTest
      io.github.kkkhs.pocketrun.Chapter11CredentialStoreTest
      io.github.kkkhs.pocketrun.Chapter11SdkRuntimeTest
      io.github.kkkhs.pocketrun.Chapter12MemoryStoreTest
      io.github.kkkhs.pocketrun.Chapter13TaskJournalTest
      io.github.kkkhs.pocketrun.Chapter13WorkspaceIntegrationTest
      io.github.kkkhs.pocketrun.ComposeEmulatorSmokeTest
    )
    TEST_CLASSES="$(IFS=,; echo "${CLASSES[*]}")"
    TEST_EXIT=0
    ./gradlew :app:connectedDebugAndroidTest \
      -PpocketrunAbis=x86_64 \
      -Pandroid.testInstrumentationRunnerArguments.class="$TEST_CLASSES" \
      --max-workers=2 --no-daemon --console=plain || TEST_EXIT=$?
    mkdir -p app/build/outputs/emulator-screenshots
    adb pull /sdcard/Android/data/io.github.kkkhs.pocketrun/cache/emulator-screenshots/. app/build/outputs/emulator-screenshots/ || true
    ls -la app/build/outputs/emulator-screenshots/ || true
    exit "$TEST_EXIT"
    ;;
  arm64-v8a)
    CLASSES=(
      io.github.kkkhs.pocketrun.Chapter7LinuxDemoTest
      io.github.kkkhs.pocketrun.Chapter7LifecycleIntegrationTest
      io.github.kkkhs.pocketrun.Chapter7RuntimeProbeTest
      io.github.kkkhs.pocketrun.Chapter9TaskHostIntegrationTest
    )
    TEST_CLASSES="$(IFS=,; echo "${CLASSES[*]}")"
    ./gradlew :app:connectedDebugAndroidTest \
      -PpocketrunAbis=arm64-v8a \
      -Pandroid.testInstrumentationRunnerArguments.class="$TEST_CLASSES" \
      --max-workers=2 --no-daemon --console=plain
    ;;
  *)
    echo "Unsupported ABI: $ABI (expected x86_64 or arm64-v8a)" >&2
    exit 2
    ;;
esac
