# VM Sound Booster (Native Android, Kotlin)

दूसरे ऐप (YouTube, WhatsApp, Gallery, म्यूज़िक, गेम) की धीमी आवाज़ को संतुलित तरीके से बढ़ाने वाला native Android ऐप.
No internet permission, no account, no ads. Data stays on the phone only.

- Package id: `com.kaushal.vmsoundbooster`
- Version: 1.0.13 (versionCode 13)
- minSdk 26 (Android 8.0), targetSdk 34
- UI: Kotlin + Android Views (Material 3). Storage: DataStore (settings) + Room (presets, profiles, player list)
- Player: Media3 ExoPlayer

---

## हिन्दी: APK कैसे बनाएँ

### तरीका A: सिर्फ़ फ़ोन से (GitHub Actions, सबसे आसान)
1. github.com पर नया **private** repository बनाएँ (जैसे `vm-sound-booster`).
2. यह ZIP फ़ोन पर unzip करें और सारी फ़ाइलें (`.github` फ़ोल्डर समेत) repository में upload करें
   (GitHub ऐप / ब्राउज़र में "Add file → Upload files").
3. Upload होते ही **Actions** टैब में "Build APK" अपने आप चलेगा (या "Run workflow" दबाएँ).
4. हरा ✔ आने पर run खोलें → नीचे **Artifacts** → `vm-sound-booster-debug-apk` डाउनलोड करें.
5. ZIP खोलें, `app-debug.apk` टैप करें → "Unknown apps install" की अनुमति दें → Install.

### तरीका B: कंप्यूटर पर Android Studio
1. Android Studio में **Open** → यह फ़ोल्डर चुनें → Gradle sync होने दें.
2. **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. APK: `app/build/outputs/apk/debug/app-debug.apk`.

### आपको क्या चुनना है
| चीज़ | कहाँ | अभी |
|---|---|---|
| ऐप का नाम | `app/src/main/res/values/strings.xml` → `app_name` | VM Sound Booster |
| Package id | `app/build.gradle.kts` → `applicationId` | com.kaushal.vmsoundbooster |
| Version | `versionName` / `versionCode` | 1.0.13 / 13 |
| Icon | `res/drawable/ic_launcher_foreground.xml`, `launcher_bg` रंग | स्पीकर, नारंगी |
| Splash/मुख्य रंग | `res/values/colors.xml` (`accent`, `primary`) | Amber/Orange |

हर नए वर्ज़न में `versionCode` 1 बढ़ाएँ.

### Signing (साइनिंग)
- **Debug APK** अपने फ़ोन पर install के लिए ठीक है. Project में एक तय debug key (`app/debug.keystore`) है, ताकि आगे के debug APK पुराने के ऊपर update हो सकें. यह key सिर्फ़ debug के लिए है.
- **Play Store** के लिए अपनी release key बनाएँ (Android Studio → Build → Generate Signed Bundle/APK).
  key फ़ाइल और पासवर्ड **सुरक्षित रखें, कभी न खोएँ** (update के लिए वही key चाहिए), ऐप के अंदर या public repository में **कभी न डालें**.
- GitHub पर release APK: repository secrets में `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` डालें. Workflow तब signed release APK भी बनाएगा.

### Play Store नोट
Google Play के लिए developer account चाहिए. Overlay (दूसरे ऐप के ऊपर), foreground service और audio capture वाले ऐप की Play policy review होती है; ऐप में हर अनुमति की सरल व्याख्या पहले से है.

---

## English: how to build the APK

**A. Phone only (GitHub Actions):** create a private GitHub repo, upload every file of this ZIP (including `.github/`), open **Actions → Build APK**, wait for the green tick, download the artifact `vm-sound-booster-debug-apk`, open `app-debug.apk` on the phone and allow installing unknown apps.

**B. Android Studio:** Open the folder, let Gradle sync, **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

**Release signing:** add the four `RELEASE_*` repository secrets (keystore as base64); the workflow then also runs `assembleRelease`. Never commit the keystore or passwords; never lose them.

The build fails on purpose if the final merged manifest ever contains `INTERNET` (task `verifyMergedManifest`).

---

## Project map
```
app/src/main/java/com/kaushal/vmsoundbooster/
  audio/      BoostMath (pure rules), EffectChain (DynamicsProcessing/LoudnessEnhancer + Equalizer + BassBoost),
              AudioEngine (method manager), CaptureBooster (compatibility mode), Diagnostics, OutputDevices
  core/       BoostController (single source of truth for every surface)
  data/       Room (presets, device profiles, player list), SettingsStore (DataStore), BackupCodec (JSON), Repository
  service/    BoostService (foreground), Notifier, OverlayBubble, widget, Quick Settings tile, receivers
  ui/         Activities/pages (Home, Presets, Equalizer, More, Player, Timer, Profiles, Floating, Diagnostics, Settings, Setup)
app/src/main/res/values/strings.xml      English dictionary
app/src/main/res/values-hi/strings.xml   Hindi dictionary (first launch = Hindi)
tools/gen_strings.py                     one table that generates both dictionaries
```

## Audio methods (tried in this order, reported honestly)
1. Global output mix (session 0): DynamicsProcessing (gain + compressor + limiter, API 28+) or LoudnessEnhancer fallback.
2. Per-app sessions: `ACTION_OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION` receivers attach/release the same chain.
3. Compatibility mode (Android 10+, off by default): MediaProjection + AudioPlaybackCapture → own AudioTrack with the chain.
4. System volume helper: sets media volume to the phone's normal maximum (not a boost beyond it).
The in-app player always carries the chain on its own audio session.

## Tests
`./gradlew :app:testDebugUnitTest` — boost rules, safety limits, ramp, voice-boost bands, timer validation,
output priority, Room + DataStore flow (create/edit/duplicate/delete, profile cleanup, erase-all, backup/restore),
backup validation, Hindi dictionary completeness, no INTERNET permission.
