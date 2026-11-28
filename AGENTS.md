# Kura Agent & Build Guide (`AGENTS.md`)

## Toolchain & Environment (macOS)
- **JDK:** Always use Android Studio's JBR 21 for Gradle/AGP builds (system `java` on PATH may be newer and unsupported by AGP):
  ```bash
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  export ANDROID_HOME="/Users/v/Library/Android/sdk"
  ```
- **Local SDK:** `local.properties` (gitignored) must contain `sdk.dir=/Users/v/Library/Android/sdk`.
- **Verification commands:**
  - Full verification (all Android modules and JVM source adapters): `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew spotlessCheck lintDebug assembleDebug test`
  - Format & lint check: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew spotlessApply spotlessCheck`
  - Git hooks (Lefthook): run `lefthook install` once per clone to enable pre-commit `spotlessCheck`.
  - Emulator visual/UI verification: AVD `android_lab` is available via `$ANDROID_HOME/emulator/emulator -avd android_lab`.

## Project Rules
- **Evidence first:** Third-party site behavior (PTT, JKF, Dcard, image hosts) must be verified with `docs/evidence/probes/probe_sources.py` and documented in `docs/evidence/source-probes.md` before writing adapter parsing logic.
- **No anti-bot bypass or credential storage:** Never implement CAPTCHA/Cloudflare solvers or automated login flows. Use `FetchFailure.VerificationRequired` and route users to the in-app WebView.
- **Language:** Code, comments, commit messages, PR text, and technical docs in American English; user-facing app copy in Traditional Chinese (Taiwan) where appropriate.
