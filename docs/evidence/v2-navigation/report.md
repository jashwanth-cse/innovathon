# V2 navigation and haptics checkpoint

Branch: `feat/v2-product`. Main and v1.0.0 release unchanged.

## Changes

- Left: two 120 ms pulses. Right: one 420 ms pulse. Stop/off-route: three 100 ms pulses. Arrival: two 360 ms pulses. Haptics obey the saved vibration preference.
- Turn, stop and arrival cues occur with corresponding spoken guidance. Stop cues have a 10-second cooldown; turn index and paused arrival state suppress repeats.
- Rotation-vector heading changes animate the map bearing even when GPS position is stationary. Position itself still changes only from accepted fresh GPS fixes and mapped-route projection.
- Added a geometry test for left/right turn orientation and a haptic pattern test. Existing KML pack connectivity tests remain in the suite.

## Results

| Check | Status |
| --- | --- |
| Offline Android unit tests | PASS, 66 tests, 0 failures |
| Release build | PASS |
| Signed candidate installed on Vivo | NOT RUN, ADB disconnected after build |
| Outdoor movement, heading, turns, reroute, arrival | NOT RUN, requires supervised physical walk and usable GPS |
| Haptic pattern felt on device | NOT RUN |
| Complete English/Tamil/Hindi localization | FAIL, English literals remain |
| Fresh install, permissions, core end-to-end acceptance | NOT RUN |

The map does not advance the marker on a timer. A few metres of walking may remain below GPS uncertainty, and no turn or arrival is asserted from such movement. Publication of v2.0.0 remains blocked.
