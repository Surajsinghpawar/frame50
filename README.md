# Frame50 — Motorola Edge 50 Ultra Camera & Film Lab

Native Android camera app (Kotlin, Jetpack Compose, Camera2 API) tailored specifically to the **Motorola Edge 50 Ultra** optical system (`12mm f/2.0`, `23mm f/1.6 OV50H`, `72mm f/2.4 3× Periscope`, `21mm f/1.9 PDAF Selfie`).

## Download APK
Tap **[Download Frame50-debug.apk (52 MB)](https://github.com/Surajsinghpawar/frame50/raw/main/apk/Frame50-debug.apk)** directly in your phone browser and install it (Android 12+ / API 31+).

## Features
- **Edge 50 Ultra Camera2 Engine**: Runtime probing of logical & physical camera IDs, optical `0.5× (12mm)` / `1× (23mm)` / `3× (72mm)` + front `21mm PDAF`, manual ISO/shutter/EV/WB/focus, OIS, tap-to-focus, flash/torch, and `RAW_SENSOR` DNG+JPEG capture where exposed by HAL.
- **Hybrid AI Composition Scan (`✦ SCAN`)**:
  - Offline on-device saliency + edge energy + Rule-of-Thirds/Golden-Ratio optimizer (free, zero API key needed).
  - Optional Gemini Vision (`gemini-2.0-flash`) BYO API key in Settings with automatic offline fallback.
- **Live Tracking & Framing**: Drag-to-draw *Your Frame*, real-time luma patch tracker with directional nudges and mint alignment glow, horizon roll level, and minimalist pose guide overlays.
- **Non-Destructive Film Lab**: 8 film presets (`Natural`, `P400`, `N1600`, `RELIC`, `MONO`, `G200`, `CINE`, `VELV`), Light/Color sliders, bright-pass red/orange Halation, luminance-weighted Grain, Glow, Light Leak, Vignette, Dust, and press-and-hold Before/After.
- **Finishing Frames**: `Plain`, `White`, `Paper`, `Black`, `Negative` (35mm sprockets), and `Specs` border printing exact lens/EXIF metadata + optional retro amber date stamp.
- **Camera2 Hardware Inspector**: Built-in diagnostic screen showing every exposed camera ID, physical sub-camera, hardware level, RAW/DNG size, ISO, and shutter range — with one-tap report copy.

## Build from Source
Requires Android SDK 35, Gradle 8.8+, and JDK 17+.
```bash
gradle assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`
