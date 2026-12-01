# nmea2ip design context

## North star

Compact marine-instrument panel: coordinate source and recipients remain legible at a glance in dark blue; the optional light palette preserves the same hierarchy for daylight use.

## Runtime ownership

- `app/src/main/res/values/colors.xml` owns the light palette.
- `app/src/main/res/values-night/colors.xml` owns the dark-blue palette.
- `Theme.Nmea2ip` is the DayNight adapter; `SettingsActivity` persists and applies the user choice.
- `bg_seg` and `bg_seg_active` are the shared source-mode states: outline for available, solid accent for selected.

## Interaction

- Header controls use at least 48 dp tap targets.
- Settings is a full-screen native surface, entered from the header and dismissed with Back or its back control.
- Language and palette choices persist. The murpiano signature is a single touch target: it wakes on entry, then plays its brief tap interaction before opening the canonical profile.

## Accessibility

Target: WCAG 2.2 AA. Selected state uses both colour and bold/filled treatment; icon-only controls have content descriptions; decorative motion follows Android animator-reduction settings.
