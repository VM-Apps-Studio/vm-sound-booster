# VM Sound Booster v1.0.0 — रिपोर्ट / Report (12/12/2026)

## हिन्दी

**क्या बना:** एक असली native Android ऐप (Kotlin, कोई web app/PWA/WebView नहीं). यह दूसरे ऐप की आवाज़ को gain + compressor + limiter से संतुलित तरीके से बढ़ाता है. पहली बार ऐप हिन्दी में खुलता है; सेटिंग में हिन्दी/English बटन है.

**सभी फ़ीचर:** बड़ा चालू/बंद बटन, 0–सीमा% स्लाइडर (1% के −/+ बटन), संतुलन (स्वाभाविक/संतुलित/तेज़), आवाज़ बूस्ट, 5 डिफ़ॉल्ट प्रीसेट (सामान्य, संगीत, वीडियो, कॉल, रात) + नया/बदलें/नाम बदलें/कॉपी/हटाएँ, असली बैंड वाला Equalizer + फ़ोन के अपने प्रीसेट + रीसेट, Bass Boost ("इस फ़ोन पर उपलब्ध नहीं" संदेश सहित), फ्लोटिंग बटन (खींचें, जगह याद, टैप पर पैनल, देर तक दबाने/✕ से छिपे, ऐप खुला हो तो छिपे), नोटिफ़िकेशन में −, +, चालू/बंद, रीसेट और टाइमर उलटी गिनती, हेडफ़ोन/Bluetooth/USB/स्पीकर के लिए ऑटो प्रोफ़ाइल, होम विजेट, क्विक सेटिंग टाइल, ऑटो-बंद टाइमर (15/30/60/120/अपना, बढ़ाएँ/रद्द), बूस्ट वाला प्लेयर (Media3, फ़ाइल पिकर, रफ़्तार, अगला/पिछला, दोहराएँ), रीस्टार्ट के बाद बूस्ट (डिफ़ॉल्ट बंद), सुरक्षा सीमा 100% (150/200% सिर्फ़ पुष्टि के बाद), 70% से ऊपर चेतावनी, "सामान्य पर लौटें", 5 कदम का सेटअप गाइड, जाँच (Diagnostics) स्क्रीन, JSON बैकअप/वापसी, "सारा डेटा मिटाएँ" (शब्द लिखकर पुष्टि), लाइट/डार्क थीम (डिफ़ॉल्ट डार्क).

**डेटा कहाँ:** सिर्फ़ इसी फ़ोन पर (DataStore + Room). इंटरनेट अनुमति नहीं (build इसे जाँचता है), कोई अकाउंट/विज्ञापन/एनालिटिक्स नहीं, ऑडियो कभी सेव नहीं होता.

**ऑडियो तरीके (इसी क्रम में):** 1) पूरा फ़ोन (session 0), 2) जो ऐप अपनी आवाज़ बताते हैं, 3) संगतता मोड (Android 10+, डिफ़ॉल्ट बंद), 4) सिस्टम वॉल्यूम मदद (सामान्य अधिकतम तक, इससे ज़्यादा नहीं). होम पर हमेशा सच्चा तरीका और "अभी सच में लागू बूस्ट" दिखता है.

**टेस्ट:** 16 unit tests पास (बूस्ट नियम, सुरक्षा सीमा, ramp, आवाज़ बूस्ट बैंड, टाइमर इनपुट, आउटपुट प्राथमिकता, Room+DataStore: बनाना/बदलना/कॉपी/हटाना, मिटाना, बैकअप/वापसी, बैकअप जाँच, हिन्दी शब्दकोश पूरा, INTERNET नहीं). APK इसी sandbox में बना.

**सीमाएँ (ईमानदारी से):**
- असली फ़ोन या emulator पर अभी नहीं चलाया गया; आवाज़ सच में बढ़ती है या नहीं, यह आपके फ़ोन पर जाँचना होगा (acceptance test 1–3, 7–13 डिवाइस पर ही हो सकते हैं).
- कई फ़ोन session 0 (पूरा फ़ोन) effect को नहीं मानते; कई वीडियो ऐप (जैसे YouTube) अपनी आवाज़ नहीं बताते. तब संगतता मोड ही रास्ता है.
- संगतता मोड: थोड़ी देरी, आवाज़ दोहरी सुनाई देने का खतरा, ज़्यादा बैटरी; सुरक्षित (DRM) और कुछ कॉल/स्ट्रीमिंग ऐप पर काम नहीं; फ़ोन रीस्टार्ट के बाद Android फिर से अनुमति माँगेगा.
- बिना DynamicsProcessing वाले फ़ोन (Android 8.x) पर सिर्फ़ LoudnessEnhancer चलेगा, संतुलन मोड का असर कम होगा.
- कॉल रोकने का नियम Android 12+ पर अपने आप; पुराने Android पर नहीं.
- प्लेयर स्क्रीन छोड़ने पर प्लेयर रुक जाता है (बैकग्राउंड प्लेबैक नहीं).
- Bluetooth डिवाइस के नाम नहीं दिखाए जाते (अनुमति से बचने के लिए).
- कुछ Android वर्ज़न टाइल से बैकग्राउंड में बूस्ट चालू करने नहीं देते; तब टाइल ऐप खोल देती है.

**मान्यताएँ:** 100% = +12 dB; उच्च चिह्न 70%; नोटिफ़िकेशन/विजेट/फ्लोटिंग का −/+ = 5%; Compose की जगह Material 3 Views (प्रॉम्प्ट में अनुमति); Devanagari के लिए फ़ोन का Noto font; package id com.kaushal.vmsoundbooster.

## English

**Built:** a real native Android app (Kotlin, Material 3 Views — the prompt allows XML views; Compose was not used). Gain + compressor + limiter boost of other apps' audio, Hindi first launch, Hindi/English switch.

**Features:** every item of section 8.3 is implemented: main switch + slider with ±1%, Natural/Balanced/Strong, Voice Boost, 5 default presets with add/rename/edit/duplicate/delete (active-delete falls back to Normal), real-band Equalizer with device presets and reset, Bass Boost with "Not supported" state, floating bubble + panel, foreground-service notification with −/+/ON-OFF/Reset and timer countdown, auto profiles per output type, widget, Quick Settings tile, auto-off timer, Media3 player with boost chain, restore-after-reboot (default OFF), safety limit + high-marker warning, Reset to Normal, 5-step setup guide, Diagnostics with test tone, JSON backup/restore, Erase all with typed confirmation, light + real dark theme.

**Data:** on the phone only (DataStore + Room). No INTERNET permission (the build fails if it ever appears in the merged manifest).

**Methods:** global session 0 → per-app session broadcasts → compatibility capture (Android 10+, opt-in) → system volume helper. Home always shows the true active method and the boost really applied.

**Tested:** 16 unit/Robolectric tests pass; debug APK built in the sandbox. **Not tested on a real device or emulator** — loudness, overlay, notification buttons, profiles, widget/tile, reboot and capture must be checked on the phone.

**Limitations / Assumptions:** as in the Hindi section above.
