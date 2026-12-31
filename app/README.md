# PocketRun Android

PocketRun 的 Android 客户端已从第 18 章起彻底剥离 React Native，并在 v2 架构重构后演进为**纯原生 Kotlin + Jetpack Compose + C++/JNI + AIDL** 工程（零 Node / JS 依赖）。

- **双控机引擎（[`engine/control/`](android/app/src/main/java/io/github/kkkhs/pocketrun/engine/control/)）**：通过显式 `DisplayEngineKind` 与 `DeviceControlRouter` 统一收口两条控机路径——零配对的 **Android 无障碍直控 + 零权限悬浮字幕/操作指针**（第 21 章），以及 **本机无线 ADB → UID 2000 独立 `app_process` → Typed Binder → `VirtualDisplay`** 后台手机分身（第 2—5、16 章）。
- **本机 Linux 工作台（第 6—7、15 章）**：普通 App UID 下通过私有工作目录 + `ProcessBuilder` + `nativeLibraryDir` 中的 PRoot / 最小 Alpine（BusyBox/musl）执行受控命令（历史第 8 章交互式 PTY 保留在 `chapter-8` Tag，主干已切除未调用的 `libpocketrun_pty.so` 并迁移 34 行 Debug 专用 `pidfd` 测试 JNI 至 `pocketrun_fs.cpp`）。
- **手工 DI 与单向数据流（v2 架构）**：[`di/AppContainer.kt`](android/app/src/main/java/io/github/kkkhs/pocketrun/di/AppContainer.kt) + [`di/PocketRunViewModelFactory.kt`](android/app/src/main/java/io/github/kkkhs/pocketrun/di/PocketRunViewModelFactory.kt) 装配 `core/`、`engine/`、`domain/`、`taskhost/` 与 11 个 Compose Feature ViewModel，由 [`ArchitectureBoundaryTest.kt`](android/app/src/test/java/io/github/kkkhs/pocketrun/ArchitectureBoundaryTest.kt) 静态守卫架构边界。

## 环境要求

- **JDK**：完整 **JDK 17**（含 `javac`，`JAVA_HOME` 指向 JDK 根目录；不能只装 JRE）。
- **Gradle 与插件**：Gradle `9.4.1`（Wrapper 内置）、AGP `9.2.1`（启用原生内置 Kotlin `builtInKotlin` + New DSL）、Kotlin `2.2.0`、Compose BOM `2025.05.00`，依赖版本集中维护在 [`android/gradle/libs.versions.toml`](android/gradle/libs.versions.toml) 并通过 [`android/app/gradle.lockfile`](android/app/gradle.lockfile) 锁定四条生产构建 classpath。
- **Android SDK**：`compileSdk 37`、`targetSdk 36`、`minSdk 24`、Build Tools `37.0.0`、Platform Tools、`NDK 27.1.12297006`、`CMake 3.22.1`（`ANDROID_HOME` 指向 SDK 根目录）。
- **演示设备**：
  - 无障碍实时语音看屏控机（`takeScreenshot`）与无线 ADB 均要求 **Android 11（API 30）+**；
  - 内置 PRoot / Alpine（`jniLibs/arm64-v8a/`）要求 **Android 14（API 34+）且 64 位 `arm64-v8a`**；
  - 推荐使用专用 **Android 16（API 36）ARM64** 模拟器对照已验证结果。

## 模块与目录概览

| 模块 / 路径 | 职责 |
| --- | --- |
| [`android/adb/`](android/adb/)（`:adb`） | 无线 ADB 配对（SPAKE2/BoringSSL JNI `libpocketrun_adb.so`）与 TLS 协议客户端；上游来源与许可见 [`UPSTREAM.md`](android/adb/UPSTREAM.md) |
| [`android/app/`](android/app/)（`:app`） | 纯原生 Android App 主模块：根包保留 `AndroidManifest.xml` 四大组件与核心运行时，业务按 `di/`、`core/`、`engine/{control,live}/`、`domain/`、`taskhost/`、`ui/` 分层 |
| [`android/app/src/main/cpp/pocketrun_fs.cpp`](android/app/src/main/cpp/pocketrun_fs.cpp) | 最小 syscall JNI（`libpocketrun_fs.so`，约 `4.5 KiB`）；Release 构建定义 `NDEBUG` 零测试导出 |
| [`android/gradle/libs.versions.toml`](android/gradle/libs.versions.toml) | 统一插件与依赖版本目录 |

## 本地测试与构建（Scheme A）

在 `app/android/` 下运行全量本地门禁（无需连接真机或启动模拟器）：

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

cd app/android
./gradlew :adb:testDebugUnitTest :app:testDebugUnitTest \
  :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest \
  -PpocketrunAbis=arm64-v8a --warning-mode all --max-workers=2 --no-daemon --console=plain
```

说明：

- **本地单测闭环（90 suites / 443 tests）**：覆盖 `:adb` 传输测试、纯 JVM 领域/协议/ViewModel 测试、Robolectric 4.14.1 Android 框架测试（5 套件）、Headless Compose UI 测试（6 大屏幕套件）、`BuildSecurityConfigTest`（6 项）与 `ArchitectureBoundaryTest`（4 项），全过程要求 `--warning-mode all` 下 **0 warnings**。
- **首次运行 Robolectric 代理提示**：Robolectric 首次拉取 `android-all-instrumented` SDK Jar 时若需 HTTP/HTTPS 代理，可追加 `-Dhttp.proxyHost=... -Dhttp.proxyPort=... -Dhttps.proxyHost=... -Dhttps.proxyPort=...`（`app/build.gradle` 会自动透传至测试 JVM）；下载缓存后可离线复跑。
- **模拟器真屏仪器测试**：日常 PR / `main` 在 GitHub Actions Ubuntu KVM（API 36 `x86_64`）上通过 `-PpocketrunAbis=x86_64` 运行 ABI 无关套件与 `ComposeEmulatorSmokeTest` 并归档真屏截图；ARM64 PRoot/Alpine 仪器套件（`Chapter7*`、`Chapter9TaskHostIntegrationTest`）由 `workflow_dispatch` 或 `chapter-*` / `v*` Tag 在 `macos-15` Apple Silicon HVF 上运行，详见 [`.github/workflows/android-emulator.yml`](../.github/workflows/android-emulator.yml)。

## Release 签名与凭据安全

- **默认不回退 `debug.keystore`**：未配置正式签名凭据时，`:app:assembleRelease` 产出未签名的 `android/app/build/outputs/apk/release/app-release-unsigned.apk`，绝不使用公开的调试 keystore 签名。
- **配置正式签名**：可通过环境变量（优先级高）或 gitignored 的 `app/android/local.properties` 提供全部 4 项：
  - 环境变量：`POCKETRUN_RELEASE_STORE_FILE`、`POCKETRUN_RELEASE_STORE_PASSWORD`、`POCKETRUN_RELEASE_KEY_ALIAS`、`POCKETRUN_RELEASE_KEY_PASSWORD`
  - `local.properties`：`pocketrun.releaseStoreFile`、`pocketrun.releaseStorePassword`、`pocketrun.releaseKeyAlias`、`pocketrun.releaseKeyPassword`
  - 正式发版流水线可加 `-PpocketrunRequireReleaseSigning=true`，缺失或 keystore 不可读时在配置期直接 fail-fast。
- **Release 零内置默认密钥**：`pocketrun.defaultModel*` / `-PpocketrunDefaultModel*` 仅允许注入 `debug` 构建用于内部联调；`release` 构建的 4 个 `POCKETRUN_DEFAULT_MODEL_*` `BuildConfig` 字段硬编码为空字符串 `""` 且强制 HTTPS-only（由 [`BuildSecurityConfigTest.kt`](android/app/src/test/java/io/github/kkkhs/pocketrun/BuildSecurityConfigTest.kt) 静态守卫）。

## 运行

构建完成后，在显式核对专用模拟器/设备的序列号、AVD 名称与 ABI 后安装并启动 Debug APK：

```bash
SERIAL=emulator-5556
adb -s "$SERIAL" emu avd name
adb -s "$SERIAL" shell getprop ro.product.cpu.abilist
adb -s "$SERIAL" install -r app/android/app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" shell am start -n io.github.kkkhs.pocketrun/.MainActivity
```

请勿直接套用他人设备序列号，也不要在未授权的个人主力机上运行自动化测试。首次打开后可在引导页填入兼容的 HTTPS 模型端点并一键「测试连接」；需要免配对实时看屏控机时在系统「无障碍」开启 PocketRun 服务，需要不打扰主屏的后台手机分身时通过应用内无线调试向导完成一次性配对。
