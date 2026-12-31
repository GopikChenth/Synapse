<!-- Hero Banner -->
<p align="center">
  <img src="assets/readme/hero.svg?v=3" alt="Synapse Hero Banner" width="100%">
</p>

<p align="center">
  <strong>Cross-platform, peer-to-peer file sync built with Compose Multiplatform and a Rust engine.</strong>
</p>

<p align="center">
  <a href="#running-the-apps">Get Started</a> •
  <a href="#architecture--workflow">Architecture</a> •
  <a href="#project-structure">Project Structure</a> •
  <a href="#web-deployment-constraints">Web Deployment Constraints</a>
</p>

---

# Synapse

**Synapse** is the app for pairing devices, sharing folders, and reviewing sync activity. It controls [Synaptic Core](https://github.com/GopikChenth/Synaptic_Core), the standalone Rust engine that scans folders, transfers data, and resolves file revisions. Windows and Android packages bundle the engine. The web client connects to a running daemon.

## Install and use Synapse

Download the Windows installer or Android APK from [Synapse Releases](https://github.com/GopikChenth/Synapse/releases). For USB testing, enable USB debugging on the phone, approve your computer, and use Android SDK Platform-Tools to install the APK.

```powershell
adb devices
adb install -r "C:\path\to\Synapse.apk"
```

1. Open Synapse on both devices. On Android, start the engine from **Engine**.
2. Add the other device by its device ID and approve the pairing request on the receiver. On Windows, open **Settings > Received pairing requests** if you miss the prompt.
3. Share a folder with the paired device. Accept the folder invitation on the receiver and select its destination.

Open **Dashboard > Quarantine** or the warning icon beside **This Device** on Windows. The badge counts pending files once, even when several versions need review.

- Expand **Deletions** or **Writes** with **Show files**. Choose one action per group, or leave either group on **Decide later**. **Select all · preserve every copy** keeps edited files and saves competing writes in Quarantine.
- Choose **Review** and confirm once for the folder. The choices cover the pending files shown when you opened or refreshed Quarantine, including older unresolved files. Later arrivals, changed files and competing versions need another review. Only write choices can become a folder default.
- **Accept all deletions** can remove edited files from paired devices. To undo a recoverable deletion, expand **Recently deleted** and select **Undo**. Use updated builds on both devices for deletion replay.

### When a pairing invitation does not arrive

Keep both apps open for three minutes. Try scanning the receiving device’s QR code on the same Wi-Fi. A queued request still needs to reach the receiver.

On Windows, use **Settings > Local network access > Check again**. On first launch, Synapse also checks the installed engine. **Allow Local Network Access** requests administrator approval for an inbound rule limited to this engine, private networks, local subnets and UDP ports 21027 and 9190. Synapse leaves other firewall rules and profile policies alone. To revoke the rule, remove **Synapse Core - LAN pairing and sync** from Windows Firewall inbound rules.

For an opt-in installation, extract the matching Setup Tools ZIP alongside the MSI and run the following from PowerShell, substituting the downloaded MSI name. Omitting the switch installs only the application.

```powershell
.\Install-Synapse.ps1 -Msi .\Synapse-Setup-VERSION.msi -AllowLocalNetworkAccess
```

If network policy prevents direct invitations, enter the same trusted [Synaptic Core pairing relay](https://github.com/GopikChenth/Synaptic_Core#readme) HTTPS base URL in **Settings > Pairing relay** on both devices, save and restart both engines. On Windows exit from the tray and reopen. On Android stop and start the engine. The operator can see device IDs and names. This relay delivers invitations and approvals. File sync still needs a working data connection.

## Architecture & Workflow

<p align="center">
  <img src="assets/readme/workflow.svg?v=3" alt="Synapse Architecture & Workflow" width="100%">
</p>

* **Synapse GUI:** Communicates with the daemon REST API and opens WebSockets to receive real-time sync state updates.
* **Synapse Core engine:** Runs in the background, indexing folders and exchanging files with paired devices over mutually authenticated QUIC connections.

---

### ✨ Features

* **Material 3 Theme:** Styling for dark and light modes with status indicators (green for connected, amber for paused, red for disconnected).
* **Tray Integration (Desktop):** Minimize to system tray on Windows/macOS with background operation and desktop notifications.
* **Auto-Start on Boot:** Support for automatic startup registration on Windows target.
* **Wasm & JS Web Targets:** Kotlin/Wasm web client with JS fallback.

---

### 🎬 Showcase Video

A 31-second feature video, built with Remotion, lives in **[`/video`](./video)**. It covers peer-to-peer sync, encryption, block-level transfers, conflict merging and the supported platforms. See the [video README](./video/README.md) for the scene list and editing notes.

Render it from the `video/` folder (the output in `video/out/` is not committed):

```bash
cd video
npm i
npx remotion render SynapseShowcase out/synapse-showcase.mp4
```

---

## Project Structure

* **[`/app/shared`](./app/shared/src)**: The core UI and business logic shared across all platforms using Compose Multiplatform.
  * **[`commonMain`](./app/shared/src/commonMain/kotlin)**: Shared layouts, controllers, and resources.
  * **`androidMain`**, **`jvmMain`**: Target-specific hooks for native APIs.
* **[`/app/androidApp`](./app/androidApp)**: Native entry point and services for the Android application.
* **[`/app/desktopApp`](./app/desktopApp)**: Entry point for the JVM Desktop target, system tray configurations, and native Windows bindings.
* **[`/app/webApp`](./app/webApp)**: Builds the WASM and JS browser packages.
* **[`/core`](./core/src)**: Shared networking, configuration databases, and utility logic.
* **[`/server`](./server/src/main/kotlin)**: Built-in Ktor API server.
* **[`/video`](./video)**: Remotion project for the showcase video.

---

## Running the Apps

Use JDK 17 or newer and the included Gradle wrapper. Native engine builds need Rust 1.89 or newer and a C toolchain. Android requires SDK Platform 36, Platform-Tools for ADB, and an Android NDK. CI uses NDK r28c.

Clone both repositories into the same parent directory.

```bash
git clone https://github.com/GopikChenth/Synapse.git
git clone https://github.com/GopikChenth/Synaptic_Core.git "Synaptic Core"
```

If the engine checkout is elsewhere, set `SYNAPTIC_CORE_DIR` or pass `-Psynapse.coreDir=<absolute path>`. CI and releases use the revision pinned in the [engine checkout action](.github/actions/checkout-engine/action.yml).

### Windows desktop and installer

Run these commands from the Synapse checkout in PowerShell. Close the development app before running the installer command.

```powershell
.\gradlew.bat buildSynapseCore :app:desktopApp:run
.\gradlew.bat :app:desktopApp:packageDistributionForCurrentOS
```

The engine build stages `bin/synapse-core.exe`. Windows packaging requires WiX. The EXE is under `app/desktopApp/build/compose/binaries/main/exe/` and the MSI is under `app/desktopApp/build/compose/binaries/main/msi/`. To package a specific engine binary, pass `-Psynapse.windowsEngine=<absolute path>`.

For desktop development on Linux or macOS, use `./gradlew buildSynapseCore :app:desktopApp:run`.

### Android APK

Set `ANDROID_NDK_HOME` to the installed NDK and run `bash scripts/build-android.sh` in the Synaptic Core checkout. Use Git Bash on Windows. The script writes the engine binaries to `dist/android/jniLibs`. Pass its absolute path to Gradle from the Synapse checkout.

```powershell
.\gradlew.bat :app:androidApp:assembleDebug '-Psynapse.androidEngineDir=S:/Web Projects/Synaptic Core/dist/android/jniLibs'
adb install -r app/androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

Replace the example engine path with your checkout path. On Linux or macOS, use `./gradlew` with the same task and property. See [Android release signing](docs/RELEASE_SIGNING.md) for distributing APK updates with a consistent signing key.

#### 🐧 Linux Packaging (Arch Linux & CachyOS)
* **Arch Linux Build (`PKGBUILD`):**
  ```bash
  cd packaging/arch
  makepkg -si
  ```
* **CachyOS Build (`PKGBUILD`):**
  ```bash
  cd packaging/cachyos
  ./build-cachyos.sh
  ```

#### 🌐 Web Target
* **Web (WasmJs):**
  ```bash
  ./gradlew :app:webApp:wasmJsBrowserDevelopmentRun
  ```
* **Web (JS):**
  ```bash
  ./gradlew :app:webApp:jsBrowserDevelopmentRun
  ```

#### 🔌 Backend Server
* **Ktor Server:**
  ```bash
  ./gradlew :server:run
  ```

---

### 🧪 Running Tests

Run tests inside your IDE gutter or run them from the command line:

* **Android:** `./gradlew :app:shared:testAndroidHostTest`
* **Desktop:** `./gradlew :app:shared:jvmTest`
* **Web (Wasm):** `./gradlew :app:shared:wasmJsTest`
* **Web (JS):** `./gradlew :app:shared:jsTest`
* **Server:** `./gradlew :server:test`

---

## Web Deployment Constraints

The engine allows localhost origins for web development. For a hosted web client, serve the web assets and proxy the engine API and WebSocket on the same origin. HTTPS pages can block requests to an insecure API endpoint. Keep the daemon bound to loopback behind the proxy and protect access to the API with authentication.

## License

The app repository includes the [GNU General Public License v3](LICENSE). [Synaptic Core](https://github.com/GopikChenth/Synaptic_Core) is licensed separately under MIT.
