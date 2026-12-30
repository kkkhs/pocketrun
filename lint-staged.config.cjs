module.exports = {
  '{app/android/**/*,.github/workflows/app.yml,.github/workflows/android-emulator.yml,lint-staged.config.cjs}': () => [
    'bash -lc \'cd app/android && ./gradlew :adb:testDebugUnitTest :app:compileDebugKotlin --no-daemon --console=plain\'',
  ],
  '{website/**/*,README.md,.github/workflows/pages.yml,.nvmrc,lint-staged.config.cjs,scripts/**/*}': () => [
    'npm --prefix website run test:toolchain',
    'npm --prefix website run typecheck',
    'npm --prefix website run build',
  ],
};
