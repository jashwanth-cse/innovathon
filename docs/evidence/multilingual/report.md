# Multilingual branch checkpoint

Branch: `feat/multilingual`, based on v1.0.0 `main` commit `81b4f700d2b8e8ba4a7dbff2193add602a6dce49`. Main remains unchanged.

## Changed

- Shared persisted `AppLanguage` selection, native English/Tamil/Hindi resources, immediate activity recreation on language selection.
- Locale tags `en-IN`, `ta-IN`, `hi-IN` for speech recognition and TTS in home, map, currency and vision activities. Missing speech voice is surfaced instead of speaking in another language.
- Gemini system instruction requests natural output entirely in the selected language.
- Tamil/Hindi currency result phrasing, selected SRIT turns/POIs and camera-quality warnings; localized voice command aliases.

## Evidence

| Check | Result |
| --- | --- |
| Offline Android debug build and unit tests | PASS, 64 tests, 0 failures |
| Offline Android release build | PASS |
| Vivo install and three-language voice/TTS/visual checks | NOT RUN — ADB shows no device |
| Entire app translated | FAIL — English literals remain in settings, sample campus UI, some SRIT/vision status/error strings and backend text. |
| Tamil/Hindi speech engine availability | NOT RUN on target phone |

No model, language pack, SDK or dependency was downloaded. This is an incomplete checkpoint; physical language quality and full string audit are required before a multilingual release gate can pass.
