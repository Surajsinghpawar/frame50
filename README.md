# Frame50 — Motorola Edge 50 Ultra Camera & Film Lab

Native Android camera app (Kotlin, Jetpack Compose, Camera2 API) engineered specifically for the **Motorola Edge 50 Ultra (`ctwo`)** optical system (`12mm f/2.0 UW`, `23mm f/1.6 OV50H`, `72mm f/2.4 3× Periscope OV64B`, `21mm f/1.9 PDAF Selfie`).

## Download APK
Tap **[Download Frame50-debug.apk (~60 MB)](https://github.com/Surajsinghpawar/frame50/raw/main/apk/Frame50-debug.apk)** directly in your phone browser and install it (Android 12+ / API 31+).

## Highlights (`v2.22.0-pro-live-looks`)
- **Zoom-Locked Smart Frame Suggestion (`FrameSuggestionStabilizer`)**:
  - Zooming in or out refines the **current** suggestion instead of dropping it and cycling endlessly through new frames (6.5s zoom cooldown, 2.6s dwell lock, 3-tick consensus switch, instant override on explicit tap).
- **Live GPU Film Look Preview (`FilmShaderRenderer` — AGSL)**:
  - Tap the **`LOOK`** pill on the viewfinder telemetry bar to preview any of the **13 built-in looks** or your **custom `My Looks`** at zero-copy 60 fps directly on the Camera2 `TextureView` (API 33+ `RuntimeShader`, API 31–32 `ColorMatrix` fallback).
  - Originals stay completely clean; your selected look persists as a non-destructive `EditRecipe` on every capture (single, burst, portrait, night, HDR, MF-SR, and video snapshot).
  - Film Lab also uses GPU `RenderEffect` for instant 60 fps Light / Color / Grading / Vignette / Grain slider scrubs.
- **Custom `"My Looks"` Persistence (`CustomLookStore`)**:
  - Save any tuned Film Lab recipe via the **`+ SAVE`** card right inside the Looks strip, reuse it in both Film Lab and the live viewfinder `LOOK` pill, or delete it anytime.
- **Real-Time ML Kit Pose Match Coach (`PoseMatcher`)**:
  - Active mannequin poses show a live **`%` match badge** and turn the shutter ring mint when aligned (`≥ 75%`), plus a 1-tap recommended focal-length jump pill (e.g., `72mm`) beside `FLIP`.
  - Upgraded `PoseMannequinRenderer` with subtle joint highlight spheres and `Her`/`Him` crown/hair contour arcs.
- **Upgraded Contact Sheet & Social Exports**:
  - Added **`Story` (9:16)**, **`2-Up` (Diptych)**, and **`3-Up` (Triptych)** layouts alongside `2×2`, `3×2`, `3×3`, and `4×3`.
  - **Direct tap-to-circle**: tap any photo tile in the export preview to toggle its red grease-pencil circle.
- **Quick UX & Reliability Fixes**:
  - Auto-hides `ScanCoachOverlay` while dragging locked frame corners.
  - `thumbVersion = 2` marker in `metadata.json` auto-repairs previously sideways `UHDR` Library thumbnails once.
  - Enabled R8 minification & resource shrinking (`isMinifyEnabled` / `isShrinkResources`) for release builds + GitHub Actions release workflow (`.github/workflows/android-release.yml`) + Compose UI smoke test (`UiOverlaySmokeTest`).
- **212-Pose Guided Library (`PoseLibrary` + `PosePickerSheet`)**:
  - 4 categories (**`Her`**, **`Him`**, **`Couples`**, **`Friends`**) with 5 sub-filters (**`All`**, **`Standing`**, **`Sitting`**, **`Walking`**, **`Close-ups`**) rendered with stylized anatomical mannequins (`PoseMannequinRenderer`).
  - **`Copy a pose`** slot lets you overlay any reference photo from Gallery with live **Opacity**, **Mirror Flip** (selfie-ready), **EXIF auto-orientation**, and **Outline** edge-contour mode.
- **Framed-Style Interactive Framing & Manual Dial**:
  - **Drag to Move & Corner-Resize** any `AI Scan` or drawn custom frame directly on the live viewfinder; tracker automatically re-locks onto the adjusted frame.
  - **Live Polaroid `PREVIEW` Inset** showing what the locked frame sees (tap to toggle).
  - **Tactile Tick-Mark Exposure Dial (`ManualControlDial`)** for `AUTO` / `SS` / `ISO` / `EV` with haptic stops.
- **Full Pro Color & Analog Film Lab**:
  - **13 Film Looks** with live photo preview thumbnails and **`0–100%` preset intensity slider**: added **`HONEY`**, **`SIENNA`**, **`ARCHIVE`**, **`CLEAR`**, and **`NEON`** alongside all 8 existing stocks + `.cube` 3D LUT import.
  - **8-Band HSL Mixer** (`R / O / Y / G / A / B / P / M` — Hue / Sat / Lum), **3-Way Color Grading Wheels** (`Shadows`, `Midtones`, `Highlights` + `Balance`), **5-Point Monotonic Tone Curves** (`RGB`, `R`, `G`, `B`), and **Camera Calibration** (`Shadows Tint` + `R/G/B` Primary Hue & Sat).
  - **New Analog Effects**: **Scratches**, directional **Motion Blur** (`0–180°` angle), and **Shuffle Pattern** seed control; **Quartz 7-Segment LED** & multi-format Date Stamps; active-tab edit indicator dots.
- **Printable Contact Sheet Collage Export (`ContactSheetRenderer`)**:
  - Export or share darkroom/paper **2×2, 3×2, 3×3, or 4×3** 35mm film-strip proof sheets (`2400px` wide) directly from the Contact Sheet header or multi-select **`SHEET`** button.
  - Includes customizable roll title (`FRAME50 400`, etc.), start frame `#` (`▸ 12`–`▸ 20`), focal length rebates, sprocket holes, and **hand-drawn red grease-pencil circles** around favorite frames.
- **Offline AI Pro Grade (`AiProGradeEngine`)**:
  - 100% on-device (zero upload), non-destructive color grading inside **Film Lab → Scene** with **live mini preview thumbnails**:
    - **`PRO` (`CLEAN_PRO`)**: Highlight recovery, shadow fill, crisp S-curve, natural skin tones.
    - **`CINE` (`CINEMATIC`)**: Cool teal shadows + warm amber highlights split-toning, lifted fade, subtle halation/glow, and vignette.
    - **`FILM` (`FILM_EDITORIAL`)**: Dynamically matches `P400`, `N1600`, `G200`, `RELIC`, or `MONO` to the scene.
  - **Skin-tone-protected Auto White Balance** + **AI Subject Pop** (reuses cached Selfie Segmenter mask to gently lift the subject and calm the background).
  - **Strength slider** (`0–100%`) + optional **Auto AI Pro Grade on Capture** toggle in Settings (keeps `original.jpg` untouched; preserves Ultra HDR gainmaps).
- **Batch AI Pro Grade & Copy/Paste Edit Recipe**:
  - Multi-select photos in **Contact Sheet** to run **`AI GRADE [PRO] [CINE] [FILM]`** offline with live progress.
  - Tap **`COPY`** in Film Lab and **`PASTE <LOOK>`** across multiple Contact Sheet shots (preserving each photo's aspect crop & grain seed).
- **Smart Distant-Building Zoom & ISO-Aware Noise Estimator**:
  - Detects distant buildings/landmarks and recommends **`3× (72mm)`** (or **`6× (144mm)`** when still small at 3×).
  - Flat-patch (35% lowest-gradient) + EXIF ISO noise estimator prevents sharp daylight trees/edges from falsely reporting high noise.
- **Stitch Analog Camera Design System**: Machined OLED dark UI (`#0D0D0F`, Amber `#E89D3C`, Mint `#3AD29F`, Cream `#F5F1E8`) across all 9 screens — Photo, Portrait, Video, Pro Manual Drawer, Film Lab, Contact Sheet, Burst Picker, Settings, and Hardware Inspector.
- **Fast Zero-Stall Camera2 Engine**:
  - Single-shot `FAST` ZSL (`TEMPLATE_ZERO_SHUTTER_LAG` fallback-safe), pipelined 10-frame bursts (~33 fps on `ctwo`), `RAW_SENSOR` DNG+JPEG, and **Ultra HDR (`JPEG_R`) 10-bit Gainmap** preservation on uncropped exports.
  - Sub-lens ISO/shutter clamping (e.g. `OV64B` 3× periscope `1594` ISO cap) and zero-copy `YUV_420_888` live analysis stream.
- **Telephoto Portrait Mode (`24–100mm`)**:
  - Defaults to optical **`72mm` (3× OV64B Periscope)** with 9-stop aperture bokeh (`f/1.4–f/16`), **5 lighting styles**, and haptic stop ticks.
  - **ML Kit + OpenCV edge refinement**: upright `0°/90°/270°` face detection + face-protection oval + connected-component island cleanup + Joint Guided Filter + halo-free normalized-convolution blur.
- **Pro Video (`HLG10` / `SDR`)**:
  - `4K / 1080p`, `30 / 60` *(HAL note: rear logical `ID 0` caps regular video at `30fps`; front `ID 1` supports `60fps` natively)*, `HLG10` 10-bit HEVC, **Pause/Resume**, and **live Snapshot** while recording.
- **Film Lab (`DevelopScreen`)**:
  - 13 built-in film looks + custom **`My Looks`** + **custom Adobe/DaVinci `.cube` 3D LUT import** (`0–100%` blend + non-destructive `SAVE` copy).
  - **Live RGB Histogram (`HIST`)**, **Focus Peaking (`PEAK`)**, **pinch-zoom (`1×–5×`) & double-tap zoom (`1× ↔ 2.5×`)**, Before/After split slider, finishing frames, and retro date stamp.
- **Multi-Select Contact Sheet & Burst Picker**:
  - Long-press or checklist icon for **`ALL/NONE`**, batch **`SAVE`**, **`SHARE`** (`ACTION_SEND_MULTIPLE`), and **`DELETE`** (with confirmation).
  - Burst Picker adds **`SAVE ALL TOP N`**, **`SAVE SELECTED`**, **`DROP`**, and **`MERGE HDR`**.
- **Offline AI Frame & Focus Coach**:
  - On-device ML Kit Face + Image Labeling with directional alignment arrows (`← / → / ↑ / ↓ / ↻`), close-up & mm-aware Portrait suggestions, and double-tap / 2-finger pinch zoom.

## Changelog Summary
- `v2.22.0-pro-live-looks`: Zoom-locked `FrameSuggestionStabilizer`, live AGSL GPU `LOOK` viewfinder & Film Lab previews, `My Looks` persistence, real-time ML Kit `PoseMatcher`, `Story`/`2-Up`/`3-Up` exports + tap-to-circle, auto-hide coach on corner drag, `thumbVersion=2` UHDR thumbnail repair, R8 release minification, CI release workflow & UI smoke tests.
- `v2.21.0-framed-parity`: Full Framed parity (212 poses, `"Copy a pose"`, manual tick dial, resizable frame + Polaroid inset, 13 looks, HSL/Grading/Curves/Calibration, Quartz 7-seg LED stamp, 35mm Contact Sheet export), Android 17 overlay fix, EXIF-aware `UHDR` decode, sculpted mannequin silhouettes.
- `v2.17.0-smart-noise-zoom`: Flat-patch ISO-aware noise estimator (fixes `Noise 89%` on sharp daylight foliage), distant-building/landmark `3×`/`6×` zoom suggestions, `3× → 6×` action pill, reduced cold-start ML Kit contention, README synced.
- `v2.16.1-live-fixes`: Clamped AI brackets inside `4:5`/`1:1` crop matte, noisy dark-desk `ISO ≥ 12800` suppression, `NAT`/`G200` Contact Sheet badges & singular text.
- `v2.16.0-batch-grade-copy`: Batch offline `AI GRADE [PRO] [CINE] [FILM]` in Contact Sheet multi-select + Film Lab `COPY` / Contact Sheet `PASTE` edit recipe.
- `v2.15.0-pro-grade-previews`: Live mini preview thumbnails + strength slider for AI Pro Grade (`PRO`/`CINE`/`FILM`), hoisted loop invariants & `ushr` in `FilmLabEngine`, README synced.
- `v2.14.0-ai-pro-grade`: 100% offline 3-style `AiProGradeEngine`, skin-tone-protected Auto WB, subject-masked AI Pop, optional non-destructive Auto-Grade on capture, shared ML Kit singletons in `SceneEnhanceEngine`.
- `v2.13.0-frame-ai-opt`: Full Frame Suggestion review — fixed front-camera horizontal mirror math in `AnalysisFrame` & `triggerTapToFocus`, reused singleton `FaceDetector` in `CompositionScanner`, added dark-frame Y-plane short-circuit, concurrent ML Kit inference, zero-Bitmap 8 Hz `SubjectTracker`, 6s manual-tap AF cooldown, crop-clamped guidance arrow, 8 new unit tests.
- `v2.12.0-ux-polish`: Stitch critique polish pass across Film Lab (delete confirm, uncrowded EXIF pill, larger touch targets), `38dp` right rail, highlight-proof check rings, Gemini API key visibility toggle.
- `v2.11.0-haptics-lut-speed`: `.cube` 3D LUT import, Film Lab `HIST` & `PEAK`, haptic ticks, faster `NightStackEngine` (`calcHist` + half-res CLAHE) & downscaled Portrait face probe, updated README.
- `v2.10.0-stitch-complete`: Completed Stitch redesign across `ProDrawer`, `BurstPickerScreen`, `SettingsScreen`, and `InspectorScreen`.
- `v2.9.0-stitch-redesign`: Implemented Stitch redesign across `CameraScreen`, `DevelopScreen`, and `LibraryScreen`.
- `v2.8.0-portrait-tele-lab`: `72mm` / `100mm` Portrait modes, rotated face protection, directional framing arrows, Film Lab pinch/double-tap zoom.
- `v2.7.0-multiselect-portrait-pro`: Multi-select Contact Sheet & Burst Picker, OpenCV `Mat.ones` color fix across Portrait/Night/HDR merge, viewfinder zoom gestures & UI fixes.
- `v2.6.0-pro-suite`: Half-res Night chroma denoise (`merge 527ms → 243ms`), Video selector bar + Pause/Resume + Snapshot, ZSL opt-in, Ultra HDR Gainmap preservation, Burst batch export.
- `v2.5.0-video-hlg10-fast`: Native `4K30 HLG10` video recording, fast 1× continuous shooting, singleton `Segmenter`.
- `v2.4.0-yuv-burst-pro`: Split `DevelopScreen` (0 ART warnings), vendor key probes, Y-plane burst scorer, unit tests.
- `v2.3.1`–`v2.3.2`: Singleton ML Kit clients (`PSS 960 MB → 329 MB`), parallel burst save, `YUV_420_888` live analysis (`jank 4.74% → 2.03%`).

## Build from Source
Requires Android SDK 35, Gradle 8.9+, and JDK 17/21.
```bash
gradle testDebugUnitTest assembleDebug --no-daemon
```
Output: `app/build/outputs/apk/debug/app-debug.apk`
