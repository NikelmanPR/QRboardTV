# Voice input third-party notices

## Vosk Android

- Artifact: `com.alphacephei:vosk-android:0.3.75`
- License: Apache License 2.0
- Project: https://github.com/alphacep/vosk-api

## Vosk language models

- Russian: `vosk-model-small-ru-0.22`
- English (US): `vosk-model-small-en-us-0.15`
- License: Apache License 2.0 for both models
- Official model catalogue and downloads: https://alphacephei.com/vosk/models

Both model archives are included unchanged in the APK and extracted into app-private storage on first use.

## JNA 5.18.1
Android AAR, Apache License 2.0 option. https://github.com/java-native-access/jna
Vosk and JNA AARs are placed in libs by PrepareVoice.java. See LICENSE.
