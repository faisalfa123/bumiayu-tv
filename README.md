# Bumiayu TV Launcher v3.0.0 (Next-Gen Native Edition)

**Bahasa Indonesia** | [English](#english-overview)

Peluncur Smart TV Android murni berbahasa Kotlin Native (0% WebView) dengan mesin pemroses jaringan & playlist berbahasa Rust (`libbumiayu_core.so`), pemutar siaran Media3 ExoPlayer (`HLS` + `MPEG-DASH` + `ClearKey DRM` + `DoH`), serta Toolkit PC berbahasa Go (`BUMIAYU-TOOLKIT.bat`) yang dirancang khusus agar sangat ringan dan cepat (< 0.3 detik boot) pada perangkat **Xiaomi Smart TV 4A 32" (RAM 1GB, Mali-450 GPU)**.

> **Arsip Versi Lama (`v2.1.2` WebView):** Tersedia utuh di branch [`legacy-v2`](https://github.com/faisalfa123/bumiayu-tv/tree/legacy-v2).

---

## Arsitektur Sistem

```mermaid
graph TD
    subgraph GitHub_PC["GitHub Actions & Toolkit PC (Go)"]
        Bot["channel-health-bot.yml\n(Kurasi Harian Sadar Geo-Block)"] --> Repo["catalog.bin (ChaCha20-Poly1305)"]
        CI["build-apk.yml\n(Rust NDK + 5-ABI APK + Toolkit Zip)"]
        GoTool["BUMIAYU-TOOLKIT.bat + bumiayu-setup.exe\n(Auto-Scan :5555, Debloat 2 Level, Restore 6A/6B)"]
    end

    subgraph Xiaomi_TV["Xiaomi Smart TV 4A (1GB RAM, Android 9)"]
        UI["MainActivity Native Views\n(Obsidian Gold & Daylight Theme, Fokus 3-Lapis 60fps)"]
        Player["PlayerActivity + Media3 ExoPlayer\n(Auto 720p HD, Multi-Server Failover, Audio Normalizer)"]
        KeySvc["BumiayuKeyService (Accessibility + Overlay)\n(Global MI Slide Kanan, Redup Malam, Sleep Timer)"]
        Voice["YouTubeVoiceBridgeActivity\n(Driver Mic BLE Terlindungi -> 100% ke TizenTube)"]
        Rust["libbumiayu_core.so (Rust JNI)\n(Prober Hijau/Kuning/Merah, M3U Parser, Isolasi 18+, Relay)"]
    end

    Repo --> Rust
    GoTool -->|ADB Auto-Install & Permissions| Xiaomi_TV
    UI <--> Rust
    UI --> Player
    Player <--> Rust
    KeySvc --> UI
    Voice --> Tizen["YouTube (TizenTube Cobalt)"]
```

## Peta Tombol Remote Xiaomi (XMRM-006)

| Tombol Fisik Remote | Fungsi di Bumiayu TV v3.0.0 |
| :--- | :--- |
| **Mic (Suara)** | Langsung menangkap suara (+ cadangan ketik) dan membuka hasil pencarian ke **YouTube (TizenTube)**. Driver suara mikrofon tetap dilindungi di kedua mode Debloat. |
| **Lingkaran (`O`)** | Dari aplikasi luar maupun saat nonton Live TV penuh, 1x tekan langsung menghentikan video dan kembali ke kartu pertama paling atas Dashboard. |
| **`MI` (Kiri Tengah)** | Membuka **Slide Samping Kanan (32%)** secara global di atas aplikasi apa pun tanpa menghentikan tayangan (Volume D-Pad, Redup Malam, Gelapkan Layar, Sleep Timer, Wi-Fi, Bluetooth/HDMI-CEC, Input HDMI 1/2/3/AV, Miracast, Bersihkan RAM & Cache, Cek Update OTA). |
| **Panah (`<`) Tengah** | Kembali ke layar sebelumnya (dikunci di Beranda agar tidak keluar ke layar kosong). |
| **D-Pad & `OK`** | Di menu: `Tahan OK (0.7s)` membuka opsi cepat (Favorit / Urutan / Sematkan / Hapus). Di pemutar Live TV: `Atas/Bawah` ganti channel, `Kiri/Kanan` ganti server cadangan, `OK` buka Daftar Channel Cepat. |

## Unduhan APK Multi-Arsitektur & Toolkit PC

Unduh rilis terbaru dari halaman [GitHub Releases v3.0.0](https://github.com/faisalfa123/bumiayu-tv/releases/latest):

| File Rilis | Target Perangkat |
| :--- | :--- |
| `bumiayu-tv-armeabi-v7a-32bit.apk` | **Xiaomi Smart TV 4A 32"** & Android TV ARM 32-bit (Paling Ramping) |
| `bumiayu-tv-arm64-v8a-64bit.apk` | Android TV / TV Box 64-bit modern |
| `bumiayu-tv-x86-32bit.apk` | Emulator Android TV 32-bit |
| `bumiayu-tv-x86_64-64bit.apk` | Emulator PC x86_64 / Android-x86 |
| `bumiayu-tv-universal.apk` | Paket semua arsitektur dalam satu file |
| `Bumiayu-Toolkit-Windows.zip` | `BUMIAYU-TOOLKIT.bat` + `bumiayu-setup.exe` (Auto-Scan IP TV, Debloat Aman/Ekstrem, Restore 6A/6B) |
| `Bumiayu-Offline-Bundle.zip` | Paket lengkap siap pasang offline (Bumiayu TV + TizenTube + Aptoide Store TV) |

## Panduan Debloat & Pemulihan (Restore)

Jalankan `BUMIAYU-TOOLKIT.bat` di Windows:
1. **Menu [1]:** Install Aplikasi Saja (Tanpa menonaktifkan aplikasi bawaan TV).
2. **Menu [2]:** Debloat Standar Aman + Install Paket Lengkap (Mematikan PatchWall, analitik Xiaomi, YouTube bawaan & Play Store diganti Store TV, namun melindungi Play Services, Miracast, dan driver Mic remote).
3. **Menu [3]:** Debloat Ekstrem Tanpa Google + Install Paket Lengkap (RAM ekstra lega, tetap melindungi Miracast & driver Mic remote).
4. **Menu [6A] / [6B]:** Pulihkan semua aplikasi bawaan pabrik tanpa menghapus Bumiayu TV (`6A`), atau kembalikan 100% murni seperti baru keluar dari dus (`6B`).

---

## English Overview

**Bumiayu TV v3.0.0** is a pure-native Kotlin + Media3 ExoPlayer Smart TV Launcher paired with a zero-GC Rust JNI core (`libbumiayu_core.so`) and a Go cross-platform setup/debloat CLI (`BUMIAYU-TOOLKIT.bat`), engineered for sub-second cold boot and low memory footprint on 1GB RAM Android TV devices (Xiaomi Mi TV 4A). Legacy WebView `v2.1.2` is preserved on the `legacy-v2` branch.
