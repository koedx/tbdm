---
supersedes: []
---
# A pill style for the bottom bars, chosen in Settings
What: 0.7.45. Settings → Display → Bar style: Standard (default) or Pill, with "Names on all views" for the pill (`14-ui-conventions.md`, Bar style). One setting for the navigation bar and the reach bars together.
Why: User (2026-12-30): asked for this look as an alternative, with the default left as it is. Mockup shown and the search that grows from a round button chosen the same day.
- ☰ and + are the round buttons at the pill's ends: the two that every view can use. They leave the top bar in this style, so that no action is there twice.
- The field keeps its text in sight beside the other buttons, so Sort and the funnel stay in reach while a filter is on.
- Library and Saved had two copies of the filter field; both styles now come from one component.
Rejected: a search field always open in the pill style (little room to type on a phone). A rail at the side in landscape (the standard bar has none either).
Self-check: no self-check: only the look of the bars, nothing that can fail on a device. Tests: `BarStyleTest`; settings: `barStyle` in `SettingsRegistry`, Settings and `22-settings.md`. `SessionParity`: `BarStyle` is the viewing device's own.
