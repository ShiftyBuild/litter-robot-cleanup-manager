# Changelog

Full version history for `litter-robot-cleanup-manager.groovy`. The file itself
only keeps its header's CHANGELOG section for the current version — this is
the complete record.

## 2.15.1
Quick, safe clearing of the sitter's address. User, 2026-12-20: "as our mail
server settings are going to have a hard coded recipient address, we need a
way to clear these quickly and easily". Button `btnClearSitter` "Clear the
sitter now (address and dates)" -> `clearSitter()`: `removeSetting
("smtpToEmails")` on the sitter device (fallback: set it empty; if both fail,
the owner is notified to clear it by hand), `app.removeSetting` for
`tempEmailTo`, `tempNotifyStart`, `tempNotifyEnd`. Mail server settings on the
device stay. `tempAutoClear` (default on): `sitterAutoClearCheck` daily at
00:05 plus a check on Done remove the address (not the dates) once today is
after the Until date. The page shows "No sitter address on the device --
cleared <time> (<why>)". The sitter device now counts as a temporary-contact
device only while an address is set on it (`state.sitterEmailApplied`), so an
alert never goes to an email device with no recipient. Devices picked by hand
are never changed.

## 2.15.0
App-managed sitter email device, option A (user, 2026-12-20: "Yes, lets do A").
`sendEmail(message, subject)` has no recipient and apps can't change another
device's preferences, but a parent app can call any method on its own child
devices. Notifications -> Temporary contact: `tempUseSitterEmail` turns it on;
button `btnCreateSitterEmail` -> `createSitterEmailDev()` adds child
`lrcm-<appId>-sitter-email` "Litter Robot Sitter Email" on
`("hubitat", "Email Notification driver")`. The user fills in its mail server
settings once on the device (the app can't copy them from another device);
`tempEmailTo` (comma-separated, format-checked) is written by
`applySitterEmail()` with `updateSetting("smtpToEmails", ...)` + `updated()`,
on Done and before a test message, only when the address changed (updated()
resets lastStatus to "Configured"). Setup steps and state shown by
`sitterEmailSetupText()`. `tempDevices()` = hand-picked `tempNotifiers` plus the
sitter device; used for sending, checks, status and the lastStatus
subscription. `removeChildren()` and the Devices child list now cover only the
switch outputs (`outputChildren()`), so "Remove app-created devices" never
deletes the sitter device and its mail settings. UNTESTED on the hub: whether
the built-in Email Notification driver can be an app child and whether
updateSetting() from the parent reaches its preferences -- failures show on the
page (`state.sitterEmailError`).

## 2.14.1
Temporary contact email wording on the Notifications page (new section
"Temporary contact — email wording", shown when a picked device has
`sendEmail`). User, 2026-12-20, after asking where the address is set: "Or
configure the message thats sent". Settings: `tempSubjectPrefix` (replaces
"Litter Robot" at the start of every subject), `tempFaultAdvice` (the "What
to do" text for the fault and robot-not-responding emails; default
`DEFAULT_TEMP_FAULT_ADVICE`), `tempEmailNote` (optional, added before the
footer of every email). Live preview of a fault email. The temporary contact
section also explains that the recipient is set on the email device
(smtpToEmails) with a link to it -- `sendEmail(message, subject)` has no
recipient argument and apps can't change device preferences.

## 2.14.0
Notifications moved to their own page. User, 2026-12-20: "All the notification
settings should be on their own separate main config menu." New
`notificationsPage` (main page -> Configuration -> Notifications, summary from
`notificationsSummary()`): sections "Notification devices" (`notifiers`,
`notifySuccess`, `notifyForcedRelease`), "Temporary contact (e.g. a pet
sitter)" and "Battery alerts" (`batteryMonitorEnabled`, `batteryThreshold`),
all moved out of Devices. Setting names unchanged, so saved values carry over.
The Devices summary no longer lists notifiers or the battery alert.

## 2.13.3
Temporary contact check. User, 2026-12-20: "have a logic check when selecting
the notification agent to check if its configured and ok". The app can't read
another device's settings, so `tempDeviceCheck()` uses what it can see: a
disabled device -> ✗; a device without `sendEmail` -> ✓ (short text, nothing
more to check); an email device's `lastStatus` attribute -> "Sent" ✓ with time,
"Configured" ⚠ (saved, not tested), "Error sending email ..." ✗ with the error,
empty ⚠ (never set up). Date warnings: Until before From, Until passed, no
Until. Shown under the selector (`tempContactCheckText()`), refreshed on pick
(submitOnChange) and on reopening the page after the test button. New
subscription `tempNotifiers.lastStatus` -> `tempStatusHandler`: a failed email
to the temporary contact (test or real alert) logs, adds History, and notifies
the owner's normal notifiers.

## 2.13.2
Temporary contact inputs (`tempNotifiers`, `tempNotifyStart`, `tempNotifyEnd`)
now `submitOnChange`: the test button (shown only once a device is picked) and
the "Now: ... (active / starts / ended)" line appear right away instead of
after reopening the Devices page.

## 2.13.1
Temporary contact gets real emails. User, 2026-12-20: "The send email option
should only be for the cat sitter and be in addition to the current
notifications." `sendTemp()`: a temporary-contact device with `sendEmail`
(Hubitat's built-in Email Notification driver: `sendEmail(message, subject)`)
gets an email with its own subject and a body built by
`buildTempEmailBody()` -- what happened, "What to do", time, box state, and
the Until date. It replaces the short text for that device, so no duplicate
email. Devices without `sendEmail` still get the short text. The normal
notifiers are unchanged. `sendAlert(msg, subject, advice)`. Subjects: "FAULT
-- needs attention", "fault cleared", "cleaning sequence reset", "cat sensor
stuck on", "robot not responding", "test message" (all "Litter Robot: ...").

## 2.13.0
Temporary contact for errors and faults, e.g. a pet sitter while away. User,
2026-12-20: "add an option for a temporary email notified person if there is
an error ... set to a date so that between dates it would also notify that
person". Devices -> "Optional — temporary contact": `tempNotifiers`
(capability.notification), `tempNotifyStart` / `tempNotifyEnd` (date inputs,
both days inclusive, hub time zone; no From = starts now, no Until = never
active). `sendAlert()` sends to the normal notifiers plus the temporary contact
while active; used for the fault, the watchdog stall reset, the cat sensor
stuck on, and the pulse ignored twice. The temporary contact alone also gets
"fault cleared" on a manual reset or fault auto-recovery. Test button
(`btnTempTest`) and the contact's status (active / starts / ended) on the
Devices summary. Hubitat has no email of its own -- the contact needs a
notification device (Hubitat mobile app, or an email notifier driver). Fault
notifications now start "FAULT --".

## 2.12.3
Cat sensor check records a "no response" result each time the drum doesn't
move within `countdownSec()` of a release (`rotateTimeout` ->
`recordNoResponse()`): red mark on the Status page, own count
(`pulseStats.none`), History line. 2026-12-20: drawer full, the robot ignored
the 06:44 pulse and two retries, but the page still showed the 04:16 ✓ and "0
missed" -- `checkPulseResponse()` only runs when the drum starts. Not counted
toward the 2-misses notification (the fault already notifies, and the cause is
usually the robot, not the cat sensor wiring). The no-rotation fault message
now adds "check the robot's light (drawer full, cat sensor fault, pinch) and
run a cycle on it".

## 2.12.2
The fault light no longer blinks: on a fault the status light shows the fault
color (red by default) steadily until the fault clears. User, 2026-12-20: "lets
just get rid of the blink if thats causing issue." Removed `startFaultBlink`,
`stopFaultBlink`, `FAULT_BLINK_INTERVAL_SEC` and the 2.12.1 re-send
(`statusLightResync`, `LIGHT_RESYNC_SEC`). `faultBlinkTick()` stays as a stub
that calls `updateStatusLight()`, for a blink job left scheduled by the old
code. Done removes the old `faultBlinking`/`faultBlinkOn` state.

## 2.12.1 (never installed, replaced by 2.12.2)
Status light could stay on the fault color after the fault cleared. 2026-12-20:
the robot reported drawer full overnight and ignored the 06:44 pulse plus two
retries -> fault 07:37, light blinking red. The user emptied the drawer and
cycled the robot at 08:35; the app cleared the fault at 08:38:04 and the hub
logged the light as blue 20%, but the bulb (Zigbee, "Advanced Zigbee RGBW
Bulb") stayed red. The blink toggled every 1s (~1,750 on/off cycles in that
hour) and the steady color went out in the same second as the last blink
command, so the bulb ended on the blink color. Now `stopFaultBlink()` schedules
`statusLightResync`, which sends the steady color again 5s and 30s after the
blink stops (skipped if a fault is back), and `FAULT_BLINK_INTERVAL_SEC` is 2.

## 2.12.0
Cooldown visit check adds up all motion bursts seen during the cooldown and the
default threshold drops from 180s to 60s. On the Zooz ZSE18 (installed
2026-12-15) a visit shows up as short bursts: on 2026-12-16 a cat used the box
at 21:59, six minutes after a cycle, and the sensor reported 36s + 52s. Each
burst was under 180s, so it was ignored and the box stayed dirty until 04:00.
Video-confirmed Zooz visits so far: 79s, 84s, 88s (two bursts). A single Zooz
trigger reads about 30-35s because of its 30s clear delay.

## 2.11.2
"Reset to CLEAN now" (Status page) now clears everything, including the
post-cycle cooldown -- it used to start a fresh cooldownSec (600s on the hub),
so motion right after a reset was ignored. User, 2026-12-15: "The button in the
app should clear everything." The physical reset button (`resetButtonDevice`)
keeps starting the cooldown: it is pressed at the robot, usually right after a
manual cycle. `performManualReset(source, startCooldown = true)`.

## 2.11.1
The 2.11.0 cooldown visit carry-over is skipped after a cycle the app didn't
start (`state.cooldownManual`): a rotation seen while CLEAN, a rotation taken
over during WAIT/PULSE/REASSERT (`confirmUnexpectedRotation`), fault
auto-recovery, and the manual reset. Someone is at the robot then (user,
2026-12-14: "there are times I need to manually cycle it"), and staying 3+
min -- emptying the drawer, topping up litter -- would otherwise count as a
cat visit and run an extra cycle. Cost: a cat using the box within the
cooldown after a manual cycle is missed, as before 2.11.0. Recommended with
this release: cooldownSec 300 (was 600 on the hub).

## 2.11.0
A cat visit during the post-cycle cooldown is no longer lost.

- **Why:** 2026-12-14 the 07:33 cycle was confirmed at 07:36:18 (cooldown 600s
  to 07:46:18). A cat used the box at 07:39:44 (motion 4m17s, confirmed by the
  user); the app ignored it for the cooldown and nothing else triggered, so
  the box stayed dirty until a manual cycle at 15:35. No fault, notification or
  red light -- the app never knew.
- **How:** motion during the cooldown is still not acted on immediately, but
  it is remembered (`cooldownMotionStart`). Once the cooldown is over,
  `cooldownMotionCheck()` starts a normal sequence if that motion lasted at
  least the new **Cooldown visit length** (`cooldownVisitSec`, default 180s,
  0 = off). Motion still going at the end of the cooldown counts once it
  reaches that length.
- **Dropped:** shorter motion -- the drum trips the sensor for ~59-60s mid-
  rotation, and the user at the robot after a manual cycle (15:38:52 the same
  day) gave 110s. Also dropped if the drum rotates while CLEAN (the robot
  cleaned it), a sequence starts, a fault, a manual reset, or the app is
  disabled / in a disallowed mode at that moment.
- **Shown** on the Status page while pending, and in How it runs.

## 2.10.0
Cat sensor response check -- confirms the robot actually registered the
app's pulses, not just that the cat-sensor switch reported on/off.

- **How:** the robot restarts its Clean Cycle Wait Time each time the cat
  sensor clears, so the drum should start one robot wait after the *last*
  release. Every release time in a sequence is recorded (`releaseTimes`).
  When rotation is confirmed, `checkPulseResponse()` classifies it:
  - **registered** -- within -60s / +120s of robot wait after the last release;
  - **missed** -- doesn't fit the last release but fits an earlier one, so the
    robot ignored the later pulse(s);
  - **unclear** -- fits none: sooner than the wait (wait setting doesn't match
    the robot) or later (a cat in the box held the robot off, or setting).
  Recorded data 2026-11-13..18: all 39 app-driven rotations started 901-910s
  after the last release on a 15 min wait.
- **Pulse timing from the device:** subscribes to the cat sensor switch and
  times each pulse from its own "on" report to the release
  (`lastPulseHeldSec`). Warns if the switch never reported on during a pulse,
  or was on for under `MIN_EFFECTIVE_PULSE_SEC` (3s).
- **Outside control:** warns (log + history) when the cat sensor switch turns
  on without the app asking -- e.g. 2026-11-18 08:13:30, during a fault.
- **Shown** on the Status page (last result with a check/cross, time, and
  running registered / missed / unclear totals) and in the How it runs
  footer. Two misses in a row send a notification.
- Retry pulses now set `pulseStarted` so they're timed too.
- The new subscription only starts after **Done** is pressed on the main page.

## 2.9.1
Status and **How it runs** are side by side at the top of the main page:
Status on the left, How it runs on the right, both inside the Status
section. Done as one HTML block with two flex columns (`statusAndFlowText()`)
because Hubitat stacks page sections vertically; the columns wrap to one
above the other on a narrow screen. The separate How it runs section is gone;
the Status buttons stay underneath.

## 2.9.0
New **How it runs** section on the main page (between Status and
Configuration, shown once the required devices are selected). It lays out the
whole process as numbered steps -- CLEAN, WAIT, PULSE, LR-TIMER, CYCLING, back
to CLEAN -- using the configured device names, times, calculated timers and
status light colors, and marks the step the app is in now ("<- now";
REASSERT marks LR-TIMER).

- Follows the timing mode: in robot-timing mode WAIT is shown as skipped
  (with its quiet-hours / mode fallback), and pulse extension is described.
- Reflects re-pulse settings (motion check delay, re-pulse length, maximum
  re-pulses, or "ignored" when re-pulsing is off), retries / fault, cycle
  confirmation off, quiet hours, allowed modes, success notification.
- Footer: mode, a typical one-visit run time, the watchdog, and how a fault
  shows and clears.

## 2.8.1
Fixes from a full logic review (2026-11-18).

- **Fault auto-recovery now starts the cooldown.** `faultRecoveryComplete()`
  sets `cooldownUntil`. The 2.6.4 entry said it did, but that commit added it
  to `performManualReset()` (the reset button) instead, so motion after a
  manual cycle still started a new sequence (seen 2026-11-12 08:54 -> 09:03
  and 2026-11-18 08:16 -> 08:21). The button keeps its cooldown too.
- **Watchdog re-armed on returning to WAIT.** `rotateTimeout()` -> `enterWait()`
  (missed rotation with motion active, normal mode) now re-arms the watchdog
  with the full wait budget. Since 2.8.0 it was left at the ~32 min
  post-release budget and could reset a legitimate 45 min wait. Regression
  from 2.8.0.
- **Rotation while CLEAN holds the cooldown.** Any drum contact opening while
  the app is idle (no fault) sets `cooldownUntil` to `cooldownSec` from that
  moment, so the cooldown runs until `cooldownSec` after the drum stops. The
  drum trips the motion sensor ~38s into a rotation (9 of 42 recorded), which
  would otherwise start a sequence and a second cycle after a manual Clean at
  the robot or a cycle the robot starts itself.
- **New "Maximum re-pulses per sequence"** (`maxReasserts`, Behavior options,
  default 3, 1-50). Counted per sequence (`state.reassertCount`); after the
  limit, motion during LR-TIMER is logged and left to the robot's own cat
  detection. Applies in both timing modes. Without it, motion within every
  15 min kept restarting the robot's timer (2026-11-18: no clean 08:21-11:39),
  and since 2.8.0 the watchdog no longer stopped it.
- **Fault recovery no longer bypasses the minimum rotation time.** `fault()`
  only seeds already-open contacts (and the rotation start time) when the
  fault happened in CYCLING; the start is the real `rotationStartedAt`.
  Before, a contact simply left open from an earlier cycle (Drum Position 2
  often ends open) counted as a rotation under way since the fault, so a
  later manual cycle got only the debounce.
- **Watchdog covers mode-restriction deferrals.** The pre-release budget uses
  `deferCapMinutes` whenever a pulse can be deferred (allowed modes or quiet
  hours, unless quiet hours are set to skip), not only for quiet-hours defer.
- **Stale motion check.** A `countdownMotionCheck` deadline only counts as
  pending while it is in the future, so one left behind by a hub restart
  can't block re-pulses. The pending check is listed under "Next expected
  action" during LR-TIMER.
- **Contact logic help text** now explains the chatter / debounce and that
  home must be "any" when a contact can end a cycle open.

## 2.8.0
Timers that depend on each other are calculated by the app instead of being
typed in, so they can't drift out of step with the robot or with each other.

- **Robot's Clean Cycle Wait Time** (`robotTimingMinutes`, 3 / 7 / 15 min)
  moved from Behavior options to Timing > The cycle and now applies in both
  timing modes, not just robot-timing mode.
- **Release -> rotation** = robot wait + `ROBOT_TIMING_MARGIN_SEC` (2 min).
  The `rotateTimeoutSec` input is gone. Found on the hub 2026-11-18: it was
  540s (9 min) while the robot is on 15 min; with robot-timing mode switched
  off, every cycle would have sent a retry pulse at 9 min (restarting the
  robot's timer) and faulted after 3 attempts.
- **Watchdog** is calculated: max wait (or the quiet-hours deferral cap, if
  that's longer) + a full pulse + the post-release budget at the start of a
  sequence, then re-armed to the post-release budget (robot countdown +
  rotation-to-home limit + `WATCHDOG_MARGIN_SEC` 10 min) every time the cat
  sensor is released. Reassert and retry pulses restart the robot's own
  timer, so the watchdog restarts with them instead of running out mid-wait
  as it did on 2026-11-18. The `watchdogMinutes` input and its "must exceed
  max wait" warning are gone. Robot-timing mode's fallback to the WAIT flow
  (quiet hours / disallowed modes) gets the WAIT budget.
- **Rotation -> home** is never shorter than minimum rotation + home
  debounce + `CYCLE_TIMEOUT_MARGIN_SEC` (60s).
- New **Calculated timers** section on the Timing page shows the values in
  use and why.
- Values already saved on the hub for the removed settings are ignored.

## 2.7.4
Motion during LR-TIMER (COUNTDOWN) is held for "Motion check delay during
LR-TIMER" (`countdownMotionDelaySec`, Timing page, The cycle, default 20s,
0 = old immediate behaviour) before the reassert pulse fires.

- If the drum starts rotating within the delay, the motion is treated as the
  drum (it can move before its contacts report open) and dropped -- logged
  as "Motion just before rotation was the drum, not a cat".
- Otherwise the pulse fires as before, just that many seconds later. Further
  motion while a check is pending doesn't stack another one.
- Evidence the drum trips the sensor: in 9 of 42 rotations recorded
  2026-11-13..18 the sensor went active 37-40s after the first contact
  opened (already CYCLING, so ignored). No motion was seen in the seconds
  before a rotation started; this closes that window anyway.

## 2.7.3
New "Minimum rotation time (seconds)" setting (`minRotationSec`, Timing page,
The cycle, default 100, 0 = off). The drum is never confirmed home until it
has been rotating at least this long, on top of the home debounce.

Why: in 4 of 42 rotations recorded 2026-11-12 to 11-18, Drum Position 2
closed ~15-18s into the rotation and stayed closed ~70s while the drum paused
mid-cycle. With `homeDetect = any` (the hub's setting -- needed because
Drum Position 2 ends 8 of those 42 rotations still reading open), the 30s
home debounce completed inside that pause and the app went to CLEAN about
80s before the drum was actually home. Drum Position 1 read closed at the
end of every rotation. Full rotations take 120-129s and the pause ends by
~88s, so 100s covers it with margin while staying below a real cycle.

- Rotation start is recorded when rotation is confirmed (first contact open),
  when an unexpected rotation is adopted, and for fault auto-recovery (first
  open while faulted, or the fault time if the drum was already moving).
- `confirmHome()` / `confirmFaultRecoveryHome()` re-check the minimum and
  reschedule themselves rather than confirm early.
- Included in "Reset all timing settings to recommended defaults".

## 2.7.2
Fixed the watchdog resetting the app to CLEAN while the drum was still
rotating. `watchdogMinutes` (90) counts from the start of the sequence, so an
LR-TIMER stretched out by many reassert pulses (each one restarts the robot's
own 15-minute timer) used up the whole budget and the watchdog fired 42s into
the real rotation (2026-11-18: sequence 10:10:31, rotation 11:39:49, watchdog
11:40:31, drum home 11:41:57). The app skipped the home confirmation and the
post-cycle cooldown.

- The watchdog is cancelled when rotation is confirmed (both the normal path
  and an adopted unexpected rotation).
- `watchdog()` ignores CYCLING outright, in case a job was already queued.
- CYCLING stays protected by `cycleTimeoutSec` ("Rotation -> home"), which
  faults on a real jam.

## 2.7.1
The Status section shows the live state of the sensors the app depends on:

- **Motion:** the motion sensor's current value (active in bold) and how long
  it has been in that state, with the time it changed.
- **Drum contacts:** a summary (all closed / all open / N of M closed) and
  each contact's value, duration and change time (open in bold).

Values are read from the devices each time the page is opened; nothing is
stored. A device that has never reported, or can't be read, says so instead
of breaking the page.

## 2.7.0
Status light colors are now configurable per step. New "Status light colors"
page (main page, Configuration) with one color choice each for CLEAN, WAIT,
PULSE, REASSERT, LR-TIMER, CYCLING and the flashing fault indicator
(`lightColorIdle`, `lightColorWait`, `lightColorPulse`, `lightColorReassert`,
`lightColorCountdown`, `lightColorCycling`, `lightColorFault`).

- Choices are a standard list: red, orange, yellow, green, cyan, blue, purple,
  pink, white. Every step except the fault can also be set to "light off".
- Defaults match the previous fixed colors (green / orange / red / red /
  yellow / yellow / flashing red), so nothing changes until a color is picked.
  PULSE and REASSERT, and LR-TIMER and CYCLING, used to share a color and can
  now be told apart.
- Brightness, the reset boost and the idle auto-off timer follow the CLEAN
  step rather than the color green, so they keep working whatever color CLEAN
  uses.

## 2.6.4
Fault auto-recovery now sets the post-cycle cooldown (`cooldownSec`), the
same as a normal completed cycle. `faultRecoveryComplete()` was the one
cycle-completion path that skipped it, so after a manual clean cycle on the
robot the app started a new sequence on the next motion (observed 2026-11-12:
manual cycle cleared the fault at 08:54:45, motion at 09:03:07 started a
sequence even with the cooldown at 600s).

## 2.6.3
Every motion sensor event (active and inactive) is now logged at info level
as `Motion sensor <value> (phase X[, cooldown Ns left][, fault active])`.
Previously only debug logging and the events that acted were visible, which
made false-motion patterns around cycle ends hard to review.

## 2.6.2
Robot-timing wait is now a 3 / 7 / 15 minute choice (the robot's own Clean
Cycle Wait Time options, default 15) instead of free entry. The app waits
that long plus ROBOT_TIMING_MARGIN_SEC (2 min) before calling a missed cycle,
so it can't race a drum that starts right at the robot's own timer (observed
starting ~4s after a 7-minute wait). A previously saved free-entry value
still works until the setting is re-saved on the page.

## 2.6.1
Robot-timing countdown default corrected from 20 to 15 minutes (the
`robotTimingMinutes` input default and its fallbacks). If 2.6.0 was already
saved with the switch on, the stored 20 stays until changed on the page.

## 2.6.0
New "Let the Litter-Robot handle the timing" switch on Behavior options
(`robotTimingMode`, default off -- nothing changes unless turned on).

- On motion, the cat sensor is pulsed right away for the initial pulse
  length (60s) instead of waiting out the WAIT window.
- The app then waits `robotTimingMinutes` (default 15) for the drum to
  rotate; the robot's own timer does the waiting.
- Motion during that wait always fires another pulse (the "reassert on
  countdown" toggle is ignored in this mode). Motion during a pulse extends
  it, capped at PULSE_CAP_SEC (90s) from its start so the sensor is never
  held. Pulses in this mode are all the initial pulse length.
- Drum-contact handling (rotation, home, cycle timeout, faults, the v2.5.0
  unexpected-rotation adoption) is unchanged.
- Quiet hours / disallowed modes still fall back to the normal WAIT flow so
  skip/defer keep working. The estimated cycle time accounts for the mode.

## 2.5.0
Two guards against a flaky cat-sensor switch (device commands were
failing "after 5 retries" on a degraded Zigbee mesh).

1. Every cat-sensor on()/off() is now verified. The switch is read back
   CAT_VERIFY_DELAY_SEC (8s) later and the command resent up to
   CAT_VERIFY_MAX_RETRIES (2) times. If an on() never takes, the robot was
   never triggered, so the app faults right away with a specific reason
   instead of waiting out several rotate-timeout retries. If an off() never
   takes (sensor stuck ON, which interferes with the robot), it notifies once
   and keeps retrying every CAT_OFF_RETRY_SEC (60s). The 5s no-rotation retry
   pulse is too short to verify, so it is not.
2. A full drum rotation seen in WAIT, PULSE or REASSERT -- the robot cycled
   without the app's pulse landing, or was cycled by hand -- is now adopted
   as the cycle (goes to CYCLING and finishes through the normal home-confirm
   path) instead of being ignored, which used to strand the app in WAIT.
   Requires every drum contact to open within 5 minutes, regardless of
   rotationDetect, so one chattering sensor can't trigger it.

## 2.4.1
Fixed the v2.3.0 fault auto-recovery clearing the fault too early.
It trusted the first "closed" event on a drum contact, but the
position sensors chatter open/closed repeatedly as multiple lobes
pass during a single rotation -- confirmed live on 2026-10-09: the
fault cleared ~2 minutes before the drum actually finished
rotating, and real motion right after started a normal WAIT cycle
instead of settling at CLEAN (what looked like "it reset into
WAIT instead of CLEAN"). Now debounces exactly like the normal
cycle-completion path (confirmHome()) does: a "closed" event
schedules a confirmFaultRecoveryHome() check after
homeDebounceSec, cancelled and re-armed by any further contact
re-open, and the fault only actually clears once the drum has
read home continuously for the full debounce window.

## 2.4.0
Status light now boosts to at least 20% brightness (RESET_NOTIFY_LEVEL,
only a floor -- a higher configured statusLightLevel still wins)
right after a reset clears back to CLEAN, whether from the manual
reset button or the v2.3.0 fault auto-recovery. At a low normal
brightness (e.g. 5%), the color change back to green was hard to
notice. The boost holds at green until either the phase changes
away from idle (next real color change) or the existing
statusLightAutoOffMinutes timer turns the light off -- whichever
happens first -- then reverts to the normal configured brightness.

## 2.3.1
Fixed the status light sometimes not resetting (staying red/blinking)
after a manual reset or the new v2.3.0 auto-recovery. faultActive()
was reading back faultDev()'s switch attribute right after this app
itself sent it an off() command in the same handler -- not
guaranteed to be reflected yet, especially when autoCreateOutputs is
off and that's a real physical switch. resetToIdle() then calls
unscheduleAll(), killing the self-correcting blink job before it got
a chance to re-check. faultActive() now reads state.lastFault
instead, which this app sets/clears synchronously itself.

## 2.3.0
Auto-recover from a fault: while a fault is active, motion is now
ignored entirely (no WAIT/PULSE runs) instead of starting a normal
sequence. Watching the drum contacts directly, if a full rotation
(contacts open) followed by home (contacts close) is seen while
faulted, that's treated as the user having fixed the robot by hand
and run a clean cycle on it directly -- the fault clears and the
app returns to CLEAN automatically, the same as a manual reset but
without pressing anything in Hubitat. A fault that started with the
drum already mid-rotation (e.g. "never returned home") is handled
too, by seeding from whichever contacts are already open at the
moment the fault fires.

## 2.2.2
Fixed a 2.2.0 bug: the button number/action inputs on the reset
button section only appear once resetButtonDevice is set, but the
input was missing submitOnChange: true, so Hubitat never redrew
the page after picking a device -- the follow-up fields were
invisible until some other unrelated save happened to trigger a
refresh. Added submitOnChange: true to the device picker.

## 2.2.1
Changed WAIT's color from purple to orange (2.2.0 shipped purple).

## 2.2.0
Two changes:
1. Reworked the status light color scheme -- red is now reserved
   for "cat sensor is actively pulsed" only (PULSE/REASSERT). WAIT
   gets its own new purple color instead of sharing red. An
   unresolved fault now flashes red (alternating red/off every
   second) instead of a steady red, so it can never be confused with
   a normal pulse. COUNTDOWN/CYCLING stay yellow, IDLE stays green.
2. Added an optional reset button device (Devices page) --
   pick any button controller, a button number, and an action
   (push/hold/double-tap) to trigger the same reset as the Status
   page's "Reset to CLEAN now" button. Both now share one
   performManualReset() function.

## 2.1.9
Status light: added a brightness setting (statusLightLevel, 1-100%,
previously hardcoded to 100) and an auto-off timer that turns the
light off after N idle/clean minutes (statusLightAutoOffMinutes,
0 = never, default). Auto-off only ever applies to the green idle
state -- any phase change, fault, or new motion turns the light
back on immediately via the existing unconditional statusLight.on()
in updateStatusLight().

## 2.1.8
Reverted 2.1.7. Turned out to target the wrong phase -- "pulse the
cat sensor immediately on motion" for what the user calls the
"LR wait" actually meant COUNTDOWN (displayed as "LR-TIMER"), not
the earlier WAIT phase 2.1.7 touched. COUNTDOWN already does this:
motion there fires an immediate reassert pulse via enterReassert(),
gated by the existing "Fire a reassert pulse if motion returns
during the countdown" toggle (reassertOnCountdown, default on).
Nothing new needed -- removed the unused 2.1.7 setting instead of
leaving it in place.

## 2.1.7 (reverted in 2.1.8)
Added an optional "immediate pulse on wait motion" setting for the
WAIT phase, default off.

## 2.1.6
Fixed the 2.1.4 race guard: the atomicState-backed latch was a
check-then-set, and log evidence from 2026-09-20 (23:57:41.617)
showed both drum-contact "open" events landing in the same
millisecond -- both executions' reads of the latch happened
before either's write committed, so the guard didn't fire and
the app logged the COUNTDOWN -> CYCLING transition twice anyway.
Replaced the inline latch with a deferred confirmRotationDetected()
job scheduled via runIn(1, ..., [overwrite: true]): Hubitat's own
job-name dedup collapses any number of same-tick schedule calls
into one queued job, so the actual phase transition now only ever
runs once regardless of how many contactHandler() executions
raced to schedule it. Harmless in practice either way (duplicate
history line only, cycle still completed), but now closed properly.

## 2.1.5
Added a "Reset all timing settings to recommended defaults" button
on the Timing page. Writes every timing setting back to this
app's built-in defaults via app.updateSetting() -- clears out
stale values left over from earlier versions or manual hub-side
tweaks (e.g. a renamed setting that silently fell back to null,
or a value like the 131s cycleTimeoutSec found this session).

## 2.1.4
Fixed a race: the two drum contacts can open within milliseconds
of each other at rotation start, and Hubitat can run their event
handlers as overlapping executions that each read state.phase as
COUNTDOWN before either's setPhase() write lands -- logging the
COUNTDOWN -> CYCLING transition twice. Added an atomicState-backed
one-shot latch (atomicState writes are immediately visible across
executions, unlike buffered state) so only the first event wins;
unscheduleAll() clears it whenever a sequence ends. Found while
investigating a false "never returned home" fault -- the real
cause of that fault was a stale hub-side cycleTimeoutSec (131s,
fixed on the Timing page, not a code change).

## 2.1.3
Added a "Turn auto-clean on" button on the Status page -- appears
only while the app enabled switch is off, and turns it back on
directly rather than requiring the user to find and toggle the
switch device itself. Pairs with the 2.1.2 disabled indicator.

## 2.1.2
The app enabled switch being off wasn't reflected anywhere in the
Status page or app label -- Phase still showed CLEAN/normal with
no indication motion was being ignored. Added an "Enabled: No"
status line and a gray "disabled" suffix on the app label,
refreshed immediately on either direction of the switch (not just
on the next phase change). Also renamed the "Reset to idle now"
button to "Reset to CLEAN now" to match the phase display rename.

## 2.1.1
Corrected the "Release -> rotation" default from 300s (3-minute
Clean Cycle Wait assumption) to 540s -- log analysis confirmed
this robot's actual wait setting is 7 minutes, so the old default
was firing a spurious retry pulse roughly 2 minutes before the
drum actually started rotating on every cycle.

## 2.1.0
Added battery monitoring for the drum position contact sensors.
Notifies (via the existing notification devices) the first time a
sensor's reported battery drops below a configurable threshold
(default 50%), and again if it recovers and drops below a second
time. Checked on every battery report the sensor sends, plus once
on every save/boot to catch a sensor already low at startup.

## 2.0.4
User-facing phase names cleaned up: IDLE displays as "CLEAN" and
COUNTDOWN displays as "LR-TIMER" on the Status page, in History,
and in notifications. Internal phase values (used by the state
machine's own logic) are unchanged; WAIT/PULSE/REASSERT/CYCLING
still display under their existing names.

## 2.0.3
Removed the author's real name from the doc header and definition()
metadata (author/namespace now "ShiftyBuild") -- this repo is public.

## 2.0.2
Status section's "next" line now shows a single next expected action
with both its clock time and a countdown (e.g. "pulses cat sensor at
9:32:49 PM (in 12m)"), instead of listing every pending timer.

## 2.0.1
Fixed a crash introduced by the 2.0.0 settings rename/additions: Hubitat
does not backfill a new or renamed input's defaultValue into a running
app's settings until that input's page is opened and saved -- a code-only
paste leaves it null. waitMinutes, initialPulseSec, reassertPulseSec,
retryPulseSec (and every other numeric setting) now fall back to their
documented default wherever cast to int, so the app can never crash on
a not-yet-saved setting again. If you hit "GroovyCastException ... to
class 'int'" on 2.0.0, open the Timing page and press Done once to clear
it immediately; 2.0.1 makes that step unnecessary going forward.

## 2.0.0
Pulse-based cat sensor control, replacing continuous assertion -- holding
the robot's cat sensor on for extended periods was found to interfere with
its internal system. WAIT (renamed from HOLD) now leaves the sensor OFF for
the whole wait (quietMinutes renamed waitMinutes, default 5 -> 15 min).
Once the wait elapses, a new PULSE phase asserts the sensor for a short
fixed pulse (initialPulseSec, default 60s, capped at 90s) before handing
off to COUNTDOWN as before. Motion during COUNTDOWN no longer forces a full
new wait -- it now fires an immediate REASSERT pulse (reassertPulseSec,
default 90s, capped at 90s) and resumes COUNTDOWN once it ends. maxHold
default raised 20 -> 45 min and watchdog default raised 60 -> 90 min to
match the longer wait window. Status light and "next event" status line
updated for the new phases.

## 1.4.0
Optional status light (capability.colorControl): green while idle,
red while holding (motion/cat sensor asserted) or on an unresolved
fault, yellow while the robot's own countdown/cycle is running.
Status section now shows an estimated cycle time (rolling average
of confirmed cycles, plus a configured best-case estimate) and the
next scheduled event (release/timeout/watchdog ETA) while a
sequence is active.

## 1.3.2
Lowered default timing to match real single/multi-cat visits: quiet
window 20 -> 5 min, maximum hold 120 -> 20 min, watchdog 180 -> 60 min.
Added worked examples to the quiet window, maximum hold, and watchdog
descriptions on the Timing page.

## 1.3.1
Clearer device labels: "Cat sensor remote" -> "Litter-Robot cat presence
switch", "Enable switch" -> "App enabled switch". App enabled switch
moved to the top of the Devices page as the master control.

## 1.3.0
Optional child-device creation for the four status outputs, so the app
can be self-sufficient instead of requiring hand-made virtual switches.
Existing devices can still be selected instead. Child cleanup on
uninstall, plus a manual remove button.

## 1.2.0
Multi-page configuration UI. Mode and quiet-hours restrictions with
optional deferral. Configurable rotation/home detection logic (any vs
all contacts). Optional cycle confirmation, retry and countdown
re-assert. Range validation on all numeric inputs.

## 1.1.0
Debug logging auto-off after 30 min; separate descriptive logging toggle;
version tracking with upgrade detection; in-app event history; manual
reset and clear-history buttons; renamed notify() to avoid colliding
with java.lang.Object.notify().

## 1.0.0
Initial release. Four-phase state machine replacing the Rule Machine
implementation (App 725 + rules 902/904).
