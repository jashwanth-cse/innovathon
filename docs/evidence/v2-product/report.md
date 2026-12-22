# v2 product checkpoint

Branch `feat/v2-product`, based on `feat/multilingual`; main and v1.0.0 release unchanged.

## Changes

- Three onboarding screens: language/welcome, features/voice, privacy/cloud consent; settings replay and spoken Next/Back.
- Back controls in home subviews, vision, currency, SRIT and sample campus. Android Back in MainActivity follows onboarding steps.
- Removed homepage generic clear-path text and repetitive camera-motion speech, while keeping route uncertainty and meaningful lighting warnings.
- Candidate version `2.0.0-rc1`, code 3.

## Actual evidence

| Check | Status |
| --- | --- |
| Offline Android debug tests | PASS, 64 tests, 0 failures |
| Release candidate build | PASS |
| Existing-key signed candidate upgrade on Vivo Android 16 | PASS, installation succeeded without uninstalling data |
| Latest spoken-onboarding update on phone | NOT RUN, built after candidate install |
| Fresh install, permission denial/revocation, all three languages, navigation and all core flows | NOT RUN |
| Full English/Tamil/Hindi localization | FAIL, hardcoded English remains across secondary screens and error/status paths |
| v2 publication | BLOCKED, critical acceptance incomplete |

No new dependency, model or language pack was downloaded. The current candidate must not be presented as customer-ready or published as v2.0.0.
