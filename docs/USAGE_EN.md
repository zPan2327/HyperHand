# HyperHand — Usage Guide

> **[简体中文](USAGE.md)｜[English](USAGE_EN.md)**
>
> Applies to HyperHand 3.6.2. For the full parameter table see [可配置参数.md](可配置参数.md) (Chinese),
> for the project overview see [README](../README_EN.md).

HyperHand is an LSPosed module for **HyperOS 3 / 4** with three features:

| Feature | In one line |
|---|---|
| One-handed mode enhancement | A larger, more forgiving swipe-down zone at the bottom edge |
| Launcher menu slide-select | Hold an icon, drag to a menu item, release to select it |
| Volume-key mapping | Map volume key short / long / double / repeat presses to media actions, including volume up / down |

---

## 1. Install and enable

1. Make sure the system is **HyperOS 3 / 4** and the framework supports **libxposed API 102**
   (Vector 2.x or a recent LSPosed; LSPosed 1.9.x only has API 101 and ignores this module).
2. Install the APK, **enable HyperHand** in the framework and select **all three scopes**:
   - `system` (system framework / `system_server`): volume-key mapping;
   - `com.android.systemui`: one-handed mode enhancement and the pull-down panel gesture;
   - `com.miui.home`: launcher menu slide-select and gesture arbitration.
3. Restart the three processes or simply reboot the phone so the new code is injected:

   ```bash
   adb shell am crash com.android.systemui
   adb shell am crash com.miui.home
   # the system scope loads together with the system framework (soft reboot or full reboot)
   ```

4. Open HyperHand. The bottom tabs are **Overview / Settings / About**.

**About "Module active"**: the status card turns green only when ① the system is HyperOS 3 / 4,
② the framework is libxposed API 102, ③ the module is enabled in LSPosed, and ④ all three scopes are
selected and injected. Otherwise it shows "Module not enabled" or a red "Unsupported system" card, and all
settings except Personalisation and Logs are greyed out and disabled. The app re-checks every 5 seconds
while in the foreground.

Root is not needed for daily use; only "Restart scopes" (top-right menu on Overview) and reading the
LSPosed config need root. Ordinary settings are saved and applied immediately; key-mapping rules must be
saved in the editor.

---

## 2. One-handed mode enhancement

**How**: swipe down from the bottom edge of the screen.

- The trigger zone reaches from the bottom edge up to the dock (about 15% of screen height) by default;
  advanced parameters let you use a fixed height, crop the width or shift it left / right.
- Both quick flicks and slow drags work: quick flicks use peak velocity, slow drags need "long enough + a
  clean path", and each path computes its own confidence score.
- With "Require reaching the bottom edge" on, a gesture that stops short is treated as a page scroll.

**Three trigger modes** (Settings → One-handed mode enhancement → Trigger mode):

| Mode | Feel |
|---|---|
| Natural | Velocity and distance combined; the default |
| Sensitive | Lower thresholds, a light flick is enough |
| Anti-mistouch | Higher thresholds; scrolling near the bottom stays reliable |

**Common switches**:

- **Blurred wallpaper background**: replaces the off-white mask above one-handed mode with a blurred
  wallpaper (radius and dim under advanced parameters; live wallpapers are not supported).
- **Swipe down to open panel**: in one-handed mode, swipe down anywhere on the blurred area to open the
  notification centre (left half) or control centre (right half) and exit one-handed mode automatically;
  trigger distance and side are under advanced parameters.
- **Show advanced parameters**: detection thresholds, trigger zone, appearance and animation (curve,
  duration), panel gesture and arbitration, algorithm details. Collapsing only hides them; values are kept.

**Exit**: tap above the shrunken area, swipe up on the capsule, or wait for the timeout — all native behaviour.

---

## 3. Launcher menu slide-select

**Turn it on**: Settings → Slide-select → enable "Enable long-press slide-select". **Restart the Launcher**
after changing it (`adb shell am crash com.miui.home`).

**How**: long-press an icon → keep your finger down after the menu appears → slide onto the target item →
lift to run it.

- It uses the native long-press menu; the module only takes over the "finger moving → lift" part.
- Works whether the menu opens above or below the icon; the icon does not move, and the hit item shows a
  pressed state plus the system haptic.
- Tunable: slide angle (`60°`), hit slop (`10dp`), minimum travel (`14dp`).

---

## 4. Volume-key mapping

**Turn it on**: Settings → Key mapping → enable "Enable key mapping" → "Rules and keys" → New rule.

1. **Add trigger**: tap "Add trigger key" and pick the key (volume up / down) and press type (short / long /
   double / repeat).
2. **Add action**: tap "Add action" and pick the action (next, previous, play, pause, play-pause, volume up,
   volume down).
3. **Conditions** (optional): foreground app, app playing / running / paused, screen on / off, locked /
   unlocked, charging, audio playback state, etc.; tap the section title ("And all of the following" /
   "And any of the following") to switch between "Any condition" / "All conditions" in the dropdown.
4. **Rule settings**: enter the rule name; priority has three levels (High / Medium / Low); "Active hours"
   offers All day / Day only / Night only / Custom range (pick start and end times in the time picker).
   Day / night follow local sunrise and sunset for the device time zone, worldwide. Tap **Save**.

- Rules match from High to Low priority; each of the four press types looks for its own rule, so short and
  long presses can be configured separately.
- Tap an action row to change the action; tap a trigger row to change the key / press type or delete it.
- The new / edit rule page has no enable switch; enable or disable a rule from the switch on its list row.

---

## 5. UI and settings

**Overview**

- Status card: Module active / Module not enabled / Unsupported system.
- Two feature cards (One-handed mode enhancement, Slide-select): tap to jump to that section in Settings.
- System info: device model, Android version, system version, screen, module version, scopes, build time.
- Top-right restart menu (requires root): system framework (soft reboot), System UI, launcher, restart all.

**Settings** (in order)

| Section | Contents |
|---|---|
| Key mapping | Master switch, Rules and keys |
| One-handed mode enhancement | Master switch, trigger mode, blurred wallpaper, swipe-down panel, show advanced parameters |
| Slide-select | Master switch and the three slide parameters |
| Personalisation | Language (follow system / 简体中文 / 繁體中文 / English), Theme |
| Logs | Runtime and crash logs: export zip / clear; rolling logs kept for 7 days |
| Bottom | Restore defaults (back to the Natural presets) |

**Theme** (Personalisation → Theme)

- Colour mode: Light / Dark / Follow system / Aurora (colourful gradient glass).
- Pure black mode: pure `#000000` background in dark mode (unavailable while Aurora is on).
- Navigation style: Default (OS4 Glass bar) / IOS (liquid-glass bar).
- Back gestures: predictive back, edge-swipe back.

**About**

- Developer, source, credits, usage guide, licence.
- Debug: runtime status, recent gesture (distance / velocity / confidence and rejection reason), preview
  one-handed mode, exit one-handed mode, restart scopes.

---

## 6. FAQ

**Q: Installed but nothing happens, or Overview says not active?**
Check in order: ① is the system HyperOS 3 / 4; ② does the framework support libxposed API 102;
③ is the module enabled; ④ are all three scopes `system`, `com.android.systemui`, `com.miui.home`
selected; ⑤ were the processes restarted (`am crash com.android.systemui` / `am crash com.miui.home`,
or a full reboot)?

**Q: I wanted one-handed mode but got the notification centre.**
Most likely the Launcher was not restarted, so gesture arbitration is not active. Run
`adb shell am crash com.miui.home`. To keep pulling notifications from the bottom area, turn off
"Bottom area prefers one-handed mode" in advanced parameters.

**Q: Slow drags trigger it too / I want it harder to trigger.**
Switch to "Anti-mistouch", or raise the confidence threshold and minimum distance in advanced parameters;
turn off "Slow-drag detection" to disable the slow path only.

**Q: Slide-select does not work.**
Make sure "Enable long-press slide-select" is on and the Launcher was restarted
(`am crash com.miui.home`); keep your finger down until the menu appears.

**Q: Volume-key mapping does not work.**
Make sure "Enable key mapping" is on and the `system` scope is active; then check the rule's conditions
(e.g. "selected app is playing" fails if that app is not playing).

**Q: Features did not change after upgrading the module.**
Tap "Restart all" in the Overview top-right menu (requires root), or reboot the phone, so the new code is
loaded.

**Q: Does it affect swipe-up-for-home, recents or back gestures?**
No. The module only observes touch events, never consumes them, and never changes any window's touchable
region.

---

## 7. Reverting / uninstalling

- **Temporarily disable**: turn off the relevant master switch (key mapping / one-handed mode / slide-select).
  System behaviour returns immediately; turning off slide-select needs a Launcher restart.
- **Restore defaults**: "Restore defaults" at the bottom of Settings.
- **Uninstall**: disable the module in the framework and reboot, then uninstall the APK. Leftover
  `oh_tuner_*` settings keys are harmless.

No system partition file is modified; OTA is unaffected.

---

## 8. Links

- [README](../README_EN.md) — features and requirements
- [可配置参数.md](可配置参数.md) — full parameter table and tuning tips (Chinese)
- [CHANGELOG](../CHANGELOG.md) — release notes
- [Issues](https://github.com/zPan2327/HyperHand/issues)
