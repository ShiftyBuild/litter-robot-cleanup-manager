/**
 *  Litter Robot Cleanup Manager
 *
 *  Waits out motion, then PULSES the Litter-Robot's cat sensor -- never holds it --
 *  and confirms the drum actually completed a cycle.
 *
 *  Holding the cat sensor asserted for extended periods interferes with the robot's
 *  own internal system, so the sensor is only ever asserted in short, fixed pulses
 *  (tens of seconds), never continuously.
 *
 *  State machine:
 *
 *    IDLE ──motion──> WAIT ──wait window elapsed──> PULSE ──pulse ends──> COUNTDOWN ──rotation──> CYCLING
 *                                                                            │    ^                    │
 *                                                                            │    └─ REASSERT pulse ───┘
 *                                                                            └──────── motion returns ──┘
 *
 *    IDLE <──────────────────────── drum returned home + debounce ─────────────────────────────────────┘
 *
 *  WAIT       cat sensor OFF. Needs this many minutes of continuous no-motion before
 *             pulsing. Rolling: any motion restarts the wait window from zero.
 *  PULSE      cat sensor ON for a short, fixed pulse -- the trigger the robot actually
 *             needs. Never held continuously.
 *  COUNTDOWN  cat sensor off; robot's own internal timer running toward rotation.
 *             Motion here interrupts with a REASSERT pulse rather than a full new wait.
 *  REASSERT   cat sensor pulsed ON again (longer than the initial pulse) because a cat
 *             came back during COUNTDOWN. Returns to COUNTDOWN with a fresh rotation
 *             timeout once it ends.
 *  CYCLING    drum is physically rotating. Motion is deliberately ignored -- rotation
 *             cannot be stopped, and pulsing here would orphan the sequence.
 *
 *  ---------------------------------------------------------------------------
 *  CHANGELOG (current version only -- full history in CHANGELOG.md)
 *  ---------------------------------------------------------------------------
 *  2.15.1 Clearing the sitter: a "Clear the sitter now" button removes the
 *         address from the sitter email device and clears the address and
 *         dates in the app; and (on by default) the address is removed
 *         automatically the day after the Until date (daily 00:05 check, and
 *         on Done). Mail server settings on the device are kept.
 *  2.15.0 App-managed sitter email device (Notifications -> Temporary contact):
 *         the app creates "Litter Robot Sitter Email" on Hubitat's built-in
 *         Email Notification driver; the user fills in its mail server once;
 *         the sitter's address is typed in the app and written to the device
 *         (smtpToEmails) on Done or the test button. "Remove app-created
 *         devices" now removes only the switch outputs, never this device.
 *  2.14.1 Temporary contact email wording is configurable (Notifications):
 *         subject start, what-to-do text for faults, an extra note on every
 *         email, with a live preview. The page also says where the email
 *         address is set (on the email device) with a link to it.
 *  2.14.0 Notifications get their own page on the main menu (Configuration ->
 *         Notifications): notification devices, the temporary contact and
 *         battery alerts, moved out of Devices. Settings are kept as they are.
 *  2.13.3 Temporary contact check: each picked device shows OK / not tested /
 *         FAILED (from an email device's lastStatus) or disabled, plus date
 *         warnings (Until before From, passed, missing). A failed email to the
 *         temporary contact notifies the owner's normal notifiers.
 *  2.13.2 Temporary contact section refreshes when a device or date is
 *         picked, so the test button and the active/ended status show at once.
 *  2.13.1 Temporary contact: a device with sendEmail (Hubitat's Email
 *         Notification driver) gets an email with its own subject ("Litter
 *         Robot: FAULT -- needs attention", "... fault cleared", etc.) and a
 *         fuller body (what happened, what to do, time, box state) instead of
 *         the short text. Other devices and the normal notifiers: unchanged.
 *  2.13.0 Temporary contact (Devices -> notifications): extra notification
 *         devices that also get errors and faults between a From and Until
 *         date (both days included) -- for a pet sitter while away. They get:
 *         fault, stalled sequence, stuck cat sensor, pulse ignored twice, and
 *         a "fault cleared" note. Test button sends them a message. Fault
 *         notifications now start "FAULT --".
 *  2.12.3 Cat sensor check records "no response" when the drum never moves
 *         after a release (each retry counts), with a red mark and its own
 *         count on the Status page -- before, only a drum start was checked,
 *         so 3 ignored pulses (2026-12-20, drawer full) left the old ✓ up.
 *         The no-rotation fault notification now says to check the robot's
 *         light (drawer full, cat sensor fault, pinch).
 *  2.12.2 The fault light no longer blinks: it shows the fault color steadily
 *         until the fault clears. The blink toggled the Zigbee bulb every
 *         second (~1,750 on/off cycles in an hour) and on 2026-12-20 08:38
 *         the bulb stayed red after the fault cleared -- the steady color went
 *         out in the same second as the last blink command. (2.12.1 tried
 *         re-sending the color after the blink instead; never installed.)
 *  2.12.0 Cooldown visit: motion bursts during the cooldown are added up and the
 *         default threshold drops 180s -> 60s. The Zooz sensor reports a visit
 *         as short bursts (2026-12-16 21:59 cat = 36s + 52s, missed).
 *  2.11.2 "Reset to CLEAN now" on the Status page clears everything, including
 *         the post-cycle cooldown: the app is ready for motion straight away.
 *         The physical reset button still starts a cooldown, since it is
 *         pressed at the robot, usually right after cycling it by hand.
 *  2.11.1 The cooldown visit carry-over (2.11.0) is skipped after a cycle the
 *         app didn't start -- Clean pressed on the robot, a rotation taken
 *         over mid-sequence, a manual fix clearing a fault, or the reset
 *         button. Someone is at the robot then, and staying 3+ min (emptying
 *         the drawer) would otherwise run an extra cycle.
 *  2.11.0 A cat visit during the post-cycle cooldown is no longer lost. Motion
 *         in the cooldown is still not acted on straight away, but the app
 *         remembers it; once the cooldown ends, a visit that lasted at least
 *         "Cooldown visit length" (default 180s) starts a normal sequence.
 *         Shorter motion is still dropped: the drum (~60s) or a person at the
 *         robot after a manual cycle (15:38 the same day, 110s). A visit
 *         followed by a drum rotation is dropped too (the robot cleaned it).
 *         2026-12-14: a cat used the box at 07:40, 4 min after a cycle; the
 *         4m17s visit was ignored and the box stayed dirty until 15:35.
 *  2.10.0 Cat sensor response check. Every cat-sensor pulse is timed from the
 *         switch's own reports (how long it was really on), and when the drum
 *         starts the app checks it started one robot wait after the LAST
 *         release -- proof the robot registered that pulse (recorded cycles:
 *         901-910s after the last release on a 15 min wait). If it instead
 *         lines up with an earlier release, the last pulse was missed; if it
 *         lines up with none, the robot's wait setting is probably wrong.
 *         Results show on the Status page with running totals; two misses in
 *         a row send a notification. The app also warns when the cat sensor
 *         switch turns on when the app didn't ask it to, or never reported on
 *         during a pulse.
 *  2.9.1  Status and "How it runs" now sit side by side at the top of the main
 *         page (Status left, How it runs right), stacking on a narrow screen.
 *  2.9.0  New "How it runs" section on the main page: the whole process step by
 *         step (CLEAN -> WAIT -> PULSE -> LR-TIMER -> CYCLING -> CLEAN, or the
 *         robot-timing version), filled in with the configured devices,
 *         times, calculated timers and light colors, with the current step
 *         marked. Reflects the settings as saved, so it changes with them.
 *  2.8.1  Fixes from a full logic review:
 *         - Fault auto-recovery (a manual clean cycle clearing a fault) now
 *           really starts the post-cycle cooldown. 2.6.4 meant to do this but
 *           put it on the manual reset button instead.
 *         - Going back to WAIT after a missed rotation re-arms the watchdog,
 *           so it can't reset a legitimate wait (regression from 2.8.0).
 *         - A drum rotation seen while CLEAN (Clean pressed on the robot, or
 *           the robot cycling on its own) now holds the cooldown until
 *           cooldownSec after the drum stops, so the drum tripping the
 *           motion sensor can't start a new sequence.
 *         - New "Maximum re-pulses per sequence" (Behavior options, default
 *           3). After that, motion during LR-TIMER is left to the robot's
 *           own cat detection, so steady motion can't keep restarting the
 *           robot's timer forever (2026-11-18: no clean from 08:21 to 11:39).
 *         - Fault recovery only treats the drum as already rotating when the
 *           fault happened mid-rotation; a contact left open from an earlier
 *           cycle no longer bypasses the minimum rotation time.
 *         - The watchdog allows for a deferral caused by mode restrictions,
 *           not just quiet hours.
 *         - A motion check left over from a hub restart no longer blocks
 *           re-pulses; the pending check shows under "Next expected action".
 *         - Contact logic help text matches this robot (any / any).
 *  2.8.0  Timers that depend on each other are now calculated by the app
 *         instead of typed in. "Robot's Clean Cycle Wait Time" (3/7/15 min)
 *         moved to Timing > The cycle and is used in both timing modes:
 *         - Release -> rotation = robot wait + ROBOT_TIMING_MARGIN_SEC
 *           (replaces the "Release -> rotation (seconds)" setting, which had
 *           to be worked out by hand and was left at 540s / 9 min while the
 *           robot is on 15 min -- every cycle would retry and fault).
 *         - Watchdog = whatever the current stage can legitimately take,
 *           re-armed every time control passes back to the robot (replaces
 *           "Watchdog (minutes)", which had to exceed max wait + pulse +
 *           robot wait + cycle and ran from the sequence start, so a run of
 *           reassert pulses used it up).
 *         - Rotation -> home is never shorter than minimum rotation + home
 *           debounce + 60s.
 *         The Timing page shows the calculated values.
 *  2.7.4  Motion during LR-TIMER no longer re-pulses straight away. It is held
 *         for "Motion check delay" (Timing page, The cycle, default 20s); if
 *         the drum starts rotating in that time the motion is treated as the
 *         drum and dropped, otherwise the reassert pulse fires as before.
 *         Closes the window where the drum is already moving but its contacts
 *         haven't reported open yet. The drum is known to trip the motion
 *         sensor itself (9 of 42 recorded rotations, always 37-40s in, while
 *         already in CYCLING).
 *  2.7.3  New "Minimum rotation time" timer (Timing page, The cycle, default
 *         100s). The drum can't be confirmed home until it has been rotating
 *         at least this long, on top of the home debounce. Drum Position 2
 *         sometimes closes ~15-18s into a rotation and stays closed ~70s while
 *         the drum pauses mid-cycle (4 of 42 recorded rotations); with "count
 *         the drum as home when ANY contact is closed" the 30s debounce
 *         finished inside that pause and the app went to CLEAN ~80s before
 *         the drum got home. Real rotations take 120-129s and the pause ends
 *         by ~88s, so 100s clears it. Applies to fault auto-recovery too.
 *  2.7.2  Fixed the watchdog resetting to CLEAN while the drum was still
 *         rotating. The watchdog counts from the start of the sequence, so a
 *         long LR-TIMER (many reassert pulses, each restarting the robot's own
 *         timer) could use up the whole 90 minutes and have it fire seconds
 *         into the real rotation -- seen 2026-11-18: rotation 11:39:49,
 *         watchdog 11:40:31, drum home 11:41:57. The watchdog is now cancelled
 *         once rotation is confirmed; CYCLING is covered by the "Rotation ->
 *         home" timeout, which faults on a real jam.
 *  2.7.1  The Status section now shows the live state of the motion sensor and
 *         every drum contact sensor, each with how long it has been in that
 *         state (e.g. "inactive for 12m (since Nov 18, 9:02:11 AM)"), plus
 *         whether all drum contacts currently read home. Read straight from
 *         the devices each time the page is opened.
 *  2.7.0  Status light colors are now configurable per step. New "Status light
 *         colors" page (main page, Configuration) with one color choice each
 *         for CLEAN, WAIT, PULSE, REASSERT, LR-TIMER, CYCLING and the
 *         fault indicator, from a standard list (red, orange, yellow, green,
 *         cyan, blue, purple, pink, white). Every step except the fault can
 *         also be set to "light off". Defaults match the previous fixed
 *         colors, so nothing changes until a color is picked. Brightness,
 *         the reset boost and auto-off still follow the CLEAN step, whatever
 *         color it uses.
 *  2.6.4  Fault auto-recovery (a manual clean cycle on the robot clearing a fault)
 *         now starts the post-cycle cooldown like a normal completed cycle does.
 *         Before, motion a few minutes after a manual cycle started a new
 *         sequence straight away.
 *  2.6.3  Every motion sensor event (active and inactive) is now logged at info
 *         level with the current phase, cooldown remaining and fault state, so
 *         false-motion patterns around cycles can be reviewed in the app log.
 *  2.6.2  Robot-timing wait is now a 3 / 7 / 15 minute choice (the robot's own
 *         Clean Cycle Wait Time options, default 15) rather than free entry, and
 *         the app waits that long plus ROBOT_TIMING_MARGIN_SEC (2 min) before
 *         calling a missed cycle, so it can't race a drum that starts right at
 *         the robot's own timer.
 *  2.6.1  Robot-timing countdown default corrected from 20 to 15 minutes.
 *  2.6.0  New "Let the Litter-Robot handle the timing" switch (Behavior options,
 *         default off -- nothing changes unless it is turned on). On motion the
 *         cat sensor is pulsed right away for the initial pulse length (60s)
 *         instead of waiting out the WAIT window, then the app waits
 *         robotTimingMinutes (default 15) for the drum to rotate. Motion
 *         during that countdown always fires another pulse (the "reassert on
 *         countdown" toggle is ignored in this mode), and motion during a
 *         pulse extends it, capped at PULSE_CAP_SEC (90s) total so the sensor
 *         is never held. Drum-contact handling (rotation, home, faults) is
 *         untouched. Quiet hours / disallowed modes still fall back to the
 *         normal WAIT flow so skip/defer keep working.
 *  2.5.0  Two guards against a flaky cat-sensor switch (device commands were
 *         failing "after 5 retries" on a degraded Zigbee mesh).
 *         (1) Every cat-sensor on()/off() is now verified: the switch is read
 *         back CAT_VERIFY_DELAY_SEC later and the command resent up to
 *         CAT_VERIFY_MAX_RETRIES times. If an on() never takes, the robot was
 *         never triggered, so the app faults right away with a specific reason
 *         instead of waiting out several rotate-timeout retries. If an off()
 *         never takes (sensor stuck ON, which interferes with the robot), it
 *         notifies once and keeps retrying every CAT_OFF_RETRY_SEC.
 *         (2) A full drum rotation seen in WAIT, PULSE or REASSERT -- the
 *         robot cycled without the app's pulse landing, or was cycled by hand
 *         -- is now adopted as the cycle (goes to CYCLING and finishes through
 *         the normal home-confirm path) instead of being ignored, which used
 *         to strand the app in WAIT. Requires every drum contact to open, so
 *         one chattering sensor can't trigger it.
 *  2.4.1  Fixed the v2.3.0 fault auto-recovery clearing the fault too early.
 *         It trusted the first "closed" event on a drum contact, but the
 *         position sensors chatter open/closed repeatedly as multiple lobes
 *         pass during a single rotation -- confirmed live on 2026-10-09: the
 *         fault cleared ~2 minutes before the drum actually finished
 *         rotating, and real motion right after started a normal WAIT cycle
 *         instead of settling at CLEAN (what looked like "it reset into
 *         WAIT instead of CLEAN"). Now debounces exactly like the normal
 *         cycle-completion path (confirmHome()) does: a "closed" event
 *         schedules a confirmFaultRecoveryHome() check after
 *         homeDebounceSec, cancelled and re-armed by any further contact
 *         re-open, and the fault only actually clears once the drum has
 *         read home continuously for the full debounce window.
 *  2.4.0  Status light now boosts to at least 20% brightness (RESET_NOTIFY_LEVEL,
 *         only a floor -- a higher configured statusLightLevel still wins)
 *         right after a reset clears back to CLEAN, whether from the manual
 *         reset button or the v2.3.0 fault auto-recovery. At a low normal
 *         brightness (e.g. 5%), the color change back to green was hard to
 *         notice. The boost holds at green until either the phase changes
 *         away from idle (next real color change) or the existing
 *         statusLightAutoOffMinutes timer turns the light off -- whichever
 *         happens first -- then reverts to the normal configured brightness.
 *  2.3.1  Fixed the status light sometimes not resetting (staying red/blinking)
 *         after a manual reset or the new v2.3.0 auto-recovery. faultActive()
 *         was reading back faultDev()'s switch attribute right after this app
 *         itself sent it an off() command in the same handler -- not
 *         guaranteed to be reflected yet, especially when autoCreateOutputs is
 *         off and that's a real physical switch. resetToIdle() then calls
 *         unscheduleAll(), killing the self-correcting blink job before it got
 *         a chance to re-check. faultActive() now reads state.lastFault
 *         instead, which this app sets/clears synchronously itself.
 *  ---------------------------------------------------------------------------
 */

import groovy.transform.Field

@Field static final String APP_VERSION = "2.15.1"
@Field static final Integer HISTORY_MAX = 25
@Field static final Integer CYCLE_HISTORY_MAX = 10

// Status outputs the app can create for itself. Deliberately excludes the cat
// sensor remote and the enable switch: those interface with real hardware and
// with the user, so an app-created copy would be wired to nothing.
@Field static final List CHILD_SPECS = [
    [key: "armed",    label: "LR Armed"],
    [key: "sequence", label: "LR Sequence Active"],
    [key: "dirty",    label: "LR Dirty"],
    [key: "fault",    label: "LR Cycle Fault"],
]

// Hue/saturation for the optional status light. Keyed by name rather than
// relying on a driver-specific named-color lookup, so any capability.colorControl
// device works the same way.
// Level is deliberately left out here -- it comes from the configurable
// statusLightLevel setting instead, applied in updateStatusLight().
@Field static final Map STATUS_COLORS = [
    red:    [hue: 0,  saturation: 100],
    orange: [hue: 8,  saturation: 100],
    yellow: [hue: 16, saturation: 100],
    green:  [hue: 33, saturation: 100],
    cyan:   [hue: 50, saturation: 100],
    blue:   [hue: 66, saturation: 100],
    purple: [hue: 75, saturation: 100],
    pink:   [hue: 91, saturation: 100],
    white:  [hue: 0,  saturation: 0],
]

// Choices offered on the Status light colors page. "off" is not a color in
// STATUS_COLORS -- it means the light is turned off for that step.
@Field static final Map STATUS_COLOR_OPTIONS = [
    red: "Red", orange: "Orange", yellow: "Yellow", green: "Green", cyan: "Cyan",
    blue: "Blue", purple: "Purple", pink: "Pink", white: "White",
]

// One configurable color per step of the process. key is the state.phase value
// (FAULT is not a phase -- it is the indicator that overrides them all);
// dflt is the color that step had before the colors became configurable.
@Field static final List LIGHT_STEPS = [
    [key: "IDLE",      setting: "lightColorIdle",      dflt: "green",
     label: "CLEAN — idle, nothing in progress"],
    [key: "WAIT",      setting: "lightColorWait",      dflt: "orange",
     label: "WAIT — motion seen, waiting for the box to stay quiet"],
    [key: "PULSE",     setting: "lightColorPulse",     dflt: "red",
     label: "PULSE — cat sensor is being pulsed"],
    [key: "REASSERT",  setting: "lightColorReassert",  dflt: "red",
     label: "REASSERT — cat sensor pulsed again after motion during LR-TIMER"],
    [key: "COUNTDOWN", setting: "lightColorCountdown", dflt: "yellow",
     label: "LR-TIMER — robot's own timer is running"],
    [key: "CYCLING",   setting: "lightColorCycling",   dflt: "yellow",
     label: "CYCLING — drum is rotating"],
    [key: "FAULT",     setting: "lightColorFault",     dflt: "red",
     label: "Fault — shows this color until the fault is cleared"],
]

// Minimum brightness the status light is boosted to right after a reset
// (manual button or the fault-recovery auto-reset), so a dim normal brightness
// (e.g. 5%) doesn't make "it's back to CLEAN" hard to notice. Only a floor --
// if statusLightLevel is already configured higher than this, that higher
// value wins instead of dimming things down.
@Field static final Integer RESET_NOTIFY_LEVEL = 20

// Default wording for the temporary contact's emails (editable on the
// Notifications page, 2.14.1).
@Field static final String DEFAULT_TEMP_SUBJECT_PREFIX = "Litter Robot"
@Field static final String DEFAULT_TEMP_FAULT_ADVICE =
    "The box will not be cleaned automatically until this is fixed. Check the light on the " +
    "robot: if the waste drawer is full, empty it. Then press the Cycle button on the robot. " +
    "Once the drum finishes a full turn the fault clears by itself and you will get a " +
    "\"fault cleared\" email."

// Label of the app-managed sitter email device (2.15.0).
@Field static final String SITTER_EMAIL_LABEL = "Litter Robot Sitter Email"

// Marks for the temporary contact check (devices page).
@Field static final String CHECK_OK = "<b style='color:#080'>&#10003;</b>"
@Field static final String CHECK_WARN = "<b style='color:#c80'>&#9888;</b>"
@Field static final String CHECK_BAD = "<b style='color:#c00'>&#10007;</b>"

// Cat-sensor command verification: how long after an on()/off() to read the
// switch back, and how many resends to try before treating it as failed.
@Field static final Integer CAT_VERIFY_DELAY_SEC = 8
@Field static final Integer CAT_VERIFY_MAX_RETRIES = 2
@Field static final Integer CAT_OFF_RETRY_SEC = 60

// Hard ceiling on how long one run of the cat sensor may stay asserted, even
// when motion keeps extending a pulse in robot-timing mode.
@Field static final Integer PULSE_CAP_SEC = 90

// Cat sensor response check: the drum should start this close to one robot
// wait after the release that the robot registered. Recorded cycles land
// 1-10s after the wait; the window allows for hub/mesh delays either side.
@Field static final Integer RESPONSE_EARLY_SEC = 60
@Field static final Integer RESPONSE_LATE_SEC = 120
// A pulse shorter than this (switch confirmed on too late) is flagged.
@Field static final Integer MIN_EFFECTIVE_PULSE_SEC = 3

// Robot-timing mode waits the robot's own Clean Cycle Wait Time plus this
// margin before calling a missed cycle -- the drum was observed starting ~4s
// after a 7-minute wait, so waiting exactly that long would race it.
@Field static final Integer ROBOT_TIMING_MARGIN_SEC = 120

// Slack added on top of the calculated watchdog budget, so it only ever
// catches a sequence that is genuinely stuck.
@Field static final Integer WATCHDOG_MARGIN_SEC = 600

// Rotation -> home is never set shorter than minimum rotation + home debounce
// plus this, or a normal cycle could time out before it is allowed to confirm.
@Field static final Integer CYCLE_TIMEOUT_MARGIN_SEC = 60

definition(
    name: "Litter Robot Cleanup Manager",
    namespace: "ShiftyBuild",
    author: "ShiftyBuild",
    description: "Waits out motion, then pulses the Litter-Robot cat sensor and confirms the drum cycled.",
    category: "Convenience",
    iconUrl: "",
    iconX2Url: "",
    // Set this to your own raw GitHub URL and Hubitat's "Import" button will pull
    // updates in place, which is the closest thing the platform has to real VCS.
    importUrl: "https://raw.githubusercontent.com/ShiftyBuild/litter-robot-cleanup-manager/main/litter-robot-cleanup-manager.groovy"
)

preferences {
    page(name: "mainPage")
    page(name: "devicePage")
    page(name: "timingPage")
    page(name: "optionsPage")
    page(name: "notificationsPage")
    page(name: "lightPage")
    page(name: "restrictionPage")
    page(name: "historyPage")
}

// ============================================================================
//  Page: main
// ============================================================================

def mainPage() {
    dynamicPage(name: "mainPage", title: "Litter Robot Cleanup Manager", install: true, uninstall: true) {

        section("Status") {
            paragraph statusAndFlowText()
            input "btnReset", "button", title: "Reset to CLEAN now"
            if (enableSwitch && !isEnabled()) {
                input "btnEnable", "button", title: "Turn auto-clean on"
            }
        }

        section("Configuration") {
            href name: "hrefDevices", page: "devicePage",
                title: "Devices",
                description: deviceSummary(),
                state: devicesReady() ? "complete" : null
            href name: "hrefTiming", page: "timingPage",
                title: "Timing",
                description: timingSummary(),
                state: "complete"
            href name: "hrefOptions", page: "optionsPage",
                title: "Behavior options",
                description: optionsSummary(),
                state: "complete"
            href name: "hrefNotifications", page: "notificationsPage",
                title: "Notifications",
                description: notificationsSummary(),
                state: (notifiers || tempDevices()) ? "complete" : null
            href name: "hrefLight", page: "lightPage",
                title: "Status light colors",
                description: lightSummary(),
                state: statusLight ? "complete" : null
            href name: "hrefRestrictions", page: "restrictionPage",
                title: "Restrictions",
                description: restrictionSummary(),
                state: (allowedModes || quietHoursEnabled) ? "complete" : null
        }

        section("Diagnostics") {
            href name: "hrefHistory", page: "historyPage",
                title: "Event history",
                description: state.history ? "${state.history.size()} recent events" : "No events recorded"
            input "logEnable", "bool",
                title: "Debug logging — every event and timer, auto-disables after 30 minutes",
                defaultValue: true
            input "txtEnable", "bool",
                title: "Descriptive logging — phase changes and decisions, stays on",
                defaultValue: true
        }

        section {
            paragraph "<small>Version ${APP_VERSION}" +
                      (state.installedVersion && state.installedVersion != APP_VERSION
                          ? " — upgrading from ${state.installedVersion} on save" : "") +
                      "</small>"
        }
    }
}

// ============================================================================
//  Page: devices
// ============================================================================

def devicePage() {
    dynamicPage(name: "devicePage", title: "Devices") {

        section("Required — app control") {
            input "enableSwitch", "capability.switch",
                title: "App enabled switch",
                required: true
            paragraph "<small>The app does nothing while this is OFF. Turning it off mid-sequence " +
                      "aborts cleanly and releases the cat sensor. Not auto-created — this one " +
                      "is yours to control.</small>"
        }

        section("Required — sensors") {
            input "motionSensor", "capability.motionSensor",
                title: "Box motion sensor (cat presence)",
                required: true
            input "drumContacts", "capability.contactSensor",
                title: "Drum position contact sensors",
                multiple: true, required: true
            paragraph "<small>These must read <b>closed</b> when the drum is at rest. If yours " +
                      "read open at rest, invert them in the driver or use a virtual contact. " +
                      "How many must trip to count as rotation is set under Behavior options.</small>"
        }

        section("Required — Litter-Robot control") {
            input "catSensorRemote", "capability.switch",
                title: "Litter-Robot cat presence switch",
                required: true
            paragraph "<small>The app only ever pulses this ON briefly (tens of seconds, never held) " +
                      "to nudge the robot -- holding it on continuously interferes with the robot's " +
                      "own internal system. " +
                      "<b>The app will not create this for you</b> — it has to be the switch that " +
                      "actually reaches your robot.</small>"
        }

        section("Optional — status outputs") {
            paragraph "Purely for visibility: dashboards, Maker API, other automations. The app " +
                      "works with none of these selected."
            input "autoCreateOutputs", "bool",
                title: "Let the app create and manage these devices itself",
                defaultValue: false, submitOnChange: true

            if (autoCreateOutputs) {
                paragraph childStatusText()
                input "btnRemoveChildren", "button", title: "Remove app-created devices"
            } else {
                input "armedSwitch", "capability.switch",
                    title: "Armed indicator — ON when idle, OFF during a sequence", required: false
                input "sequenceSwitch", "capability.switch",
                    title: "Sequence-active indicator — ON for the whole wait + pulse + cycle", required: false
                input "dirtySwitch", "capability.switch",
                    title: "Dirty indicator — ON from trigger until a confirmed cycle", required: false
                input "faultSwitch", "capability.switch",
                    title: "Fault indicator — ON when a cycle could not be confirmed", required: false
                paragraph "<small>Select your existing virtual switches here if they already have " +
                          "dashboard tiles or other automations pointing at them.</small>"
            }
        }

        section("Optional — status light") {
            input "statusLight", "capability.colorControl",
                title: "Notification light — shows which step the process is in, and the fault " +
                        "color on an unresolved fault",
                required: false
            paragraph "<small>Any color bulb works. The app turns it on and sets its color on " +
                      "every phase change. The color for each step is set on the Status light " +
                      "colors page (main page, Configuration). Leave blank to skip.</small>"
            input "statusLightLevel", "number",
                title: "Brightness (%)",
                defaultValue: 100, required: true, range: "1..100"
            input "statusLightAutoOffMinutes", "number",
                title: "Turn the light off after this many minutes once idle/clean (0 = never turn off)",
                defaultValue: 0, required: true, range: "0..1440"
            paragraph "<small>Only applies to the green idle state -- any new motion, fault, or " +
                      "in-progress cycle turns the light back on immediately regardless of this " +
                      "timer.</small>"
        }

        section("Optional — reset button") {
            input "resetButtonDevice", "capability.pushableButton",
                title: "Button device — triggers the same reset as \"Reset to CLEAN now\" on the " +
                        "Status page",
                required: false, submitOnChange: true
            if (resetButtonDevice) {
                input "resetButtonNumber", "number",
                    title: "Button number", defaultValue: 1, required: true, range: "1..50"
                input "resetButtonAction", "enum",
                    title: "Action",
                    options: [pushed: "Push", held: "Hold", doubleTapped: "Double-tap"],
                    defaultValue: "pushed", required: true
                paragraph "<small>The device must support whichever action you pick here -- Hold " +
                          "needs capability.HoldableButton, Double-tap needs " +
                          "capability.DoubleTapableButton. Most physical button controllers support " +
                          "at least Push.</small>"
            }
        }
    }
}

private childStatusText() {
    def existing = outputChildren()
    if (!existing) {
        return "<i>Devices will be created when you press Done.</i>"
    }
    def rows = existing.collect { "<li>${it.displayName} — currently <b>${it.currentValue('switch')}</b></li>" }
    return "<ul>${rows.join('')}</ul>" +
           "<small>These are children of this app. Removing the app removes them too.</small>"
}

// ============================================================================
//  Page: notifications
// ============================================================================

def notificationsPage() {
    dynamicPage(name: "notificationsPage", title: "Notifications") {

        section("Notification devices") {
            input "notifiers", "capability.notification",
                title: "Notification devices", multiple: true, required: false
            input "notifySuccess", "bool",
                title: "Notify on a successfully confirmed cycle", defaultValue: false
            input "notifyForcedRelease", "bool",
                title: "Notify when a hold is force-released (max hold or restriction cap)",
                defaultValue: true
        }

        section("Temporary contact (e.g. a pet sitter)") {
            input "tempNotifiers", "capability.notification",
                title: "Also send errors and faults to (devices you set up yourself)", multiple: true, required: false,
                submitOnChange: true
            input "tempNotifyStart", "date", title: "From (first day)", required: false,
                submitOnChange: true
            input "tempNotifyEnd", "date", title: "Until (last day)", required: false,
                submitOnChange: true
            paragraph "<small>Between these dates (both days included, hub time zone) faults, " +
                      "a stalled sequence, a stuck cat sensor and a robot ignoring the pulse also go " +
                      "to these devices, plus a note when a fault clears. Nothing else is sent to them. " +
                      "No From date = starts now; no Until date = never active. Hubitat has no email of " +
                      "its own: use the Hubitat app on their phone or an email notifier device." +
                      (tempDevices() ? "<br>Now: <b>${tempContactStatus()}</b>" : "") + "</small>"
            input "tempUseSitterEmail", "bool",
                title: "Use an app-managed sitter email device (set the address here)",
                defaultValue: false, submitOnChange: true
            if (tempUseSitterEmail) {
                paragraph sitterEmailSetupText()
                if (!sitterEmailDev()) {
                    input "btnCreateSitterEmail", "button", title: "Create the sitter email device"
                }
                input "tempEmailTo", "text",
                    title: "Sitter's email address (several: separate with commas)",
                    required: false, submitOnChange: true
                String addrProblem = sitterAddressProblem()
                if (addrProblem) paragraph "<small>${CHECK_BAD} ${addrProblem}</small>"
                input "tempAutoClear", "bool",
                    title: "Clear the sitter's address automatically after the Until date",
                    defaultValue: true
            }
            if (tempUseSitterEmail || tempNotifyStart || tempNotifyEnd) {
                input "btnClearSitter", "button",
                    title: "Clear the sitter now (address and dates)"
                paragraph "<small>Removes the address from the sitter email device and clears the " +
                          "address and dates here. The device keeps its mail server settings. Devices " +
                          "picked by hand above are not changed.</small>"
            }
            if (tempDevices() || tempNotifyStart || tempNotifyEnd) {
                paragraph tempContactCheckText()
            }
            if (tempDevices()) {
                input "btnTempTest", "button", title: "Send a test message to the temporary contact"
                paragraph "<small>An email takes a few seconds to send: reopen this page to see " +
                          "the result above.</small>"
            }
            List emailDevs = (tempNotifiers ?: []).findAll { it.hasCommand("sendEmail") }  // picked by hand
            if (emailDevs) {
                paragraph "<small><b>Where the email goes</b> is set on the email device itself, not " +
                          "here: open " + emailDevs.collect {
                              "<a href='/device/edit/${it.id}' target='_blank'>${it.displayName}</a>"
                          }.join(", ") + " &rarr; Preferences &rarr; the To address(es) " +
                          "(smtpToEmails), then Save Preferences.</small>"
            }
        }

        if (tempDevices().any { it.hasCommand("sendEmail") }) {
            section("Temporary contact — email wording") {
                input "tempSubjectPrefix", "text",
                    title: "Subject starts with", defaultValue: DEFAULT_TEMP_SUBJECT_PREFIX,
                    required: false, submitOnChange: true
                input "tempFaultAdvice", "textarea",
                    title: "What to do on a fault (fault and robot-not-responding emails)",
                    defaultValue: DEFAULT_TEMP_FAULT_ADVICE, required: false, submitOnChange: true
                input "tempEmailNote", "textarea",
                    title: "Extra note at the end of every email (optional, e.g. how to reach you)",
                    required: false, submitOnChange: true
                paragraph "<small>Preview of a fault email:</small><pre style='white-space:pre-wrap;" +
                          "font-size:12px;background:#f4f4f4;padding:8px'>" +
                          htmlEscape(tempEmailPreview()) + "</pre>"
            }
        }

        section("Battery alerts") {
            input "batteryMonitorEnabled", "bool",
                title: "Notify when a drum contact sensor's battery drops low",
                defaultValue: true
            input "batteryThreshold", "number",
                title: "Low battery threshold (%)",
                defaultValue: 50, required: true, range: "1..99"
            paragraph "<small>Checked whenever a drum contact sensor reports its battery level " +
                      "(most report this periodically on their own, not on every open/close) and " +
                      "once whenever this app's settings are saved. Notifies once when a sensor " +
                      "first drops below the threshold, then again if it recovers and later drops " +
                      "below it a second time. Uses the notification devices above.</small>"
        }
    }
}

// ============================================================================
//  Page: timing
// ============================================================================

def timingPage() {
    dynamicPage(name: "timingPage", title: "Timing") {

        section("Reset") {
            input "btnResetTiming", "button", title: "Reset all timing settings to recommended defaults"
            paragraph "<small>Resets every setting on this page back to this app's built-in defaults -- " +
                      "useful for clearing out stale values left over from an earlier version or a " +
                      "manual tweak (e.g. a renamed setting that silently fell back to null, or a value " +
                      "tuned for behavior a previous version no longer has). Does not touch device " +
                      "selections, notifications, or restrictions on the other pages.</small>"
        }

        section("The wait") {
            input "waitMinutes", "number",
                title: "Wait window (minutes)",
                defaultValue: 15, required: true, range: "1..720"
            paragraph "<small>Continuous no-motion required before pulsing the cat sensor. The " +
                      "sensor stays OFF for this entire wait -- rolling: any motion restarts it " +
                      "from zero, however many times." +
                      "<br><b>Example:</b> a cat visits for a minute, leaves, and the box stays quiet " +
                      "for the next 15 minutes straight — the app pulses the sensor at that point. " +
                      "If a second cat wanders in partway through those 15 minutes, the window " +
                      "restarts from zero the moment it leaves, however many times that happens.</small>"
            input "maxHoldMinutes", "number",
                title: "Maximum wait (minutes)",
                defaultValue: 45, required: true, range: "1..1440"
            paragraph "<small>Force a pulse after this long even if motion never settles. Set this " +
                      "to at least 3&times; the wait window (e.g. 45 min for a 15 min wait window) " +
                      "or it will fire routinely on ordinary multi-cat traffic." +
                      "<br><b>Example:</b> several cats trickle through back-to-back and motion never " +
                      "settles for a full wait window — once this many total minutes have passed " +
                      "since the sequence started, the app stops waiting and pulses anyway. If this " +
                      "fires often, that usually means a stuck sensor or a cat that won't leave, not " +
                      "just a busy box.</small>"
        }

        section("The pulse") {
            paragraph "<small>The Litter-Robot's own cat sensor input shouldn't be held for long " +
                      "periods -- doing so interferes with its internal system. The app only ever " +
                      "asserts it in short, fixed pulses, capped at 90 seconds.</small>"
            input "initialPulseSec", "number",
                title: "Initial pulse (seconds) — fires once the wait window elapses",
                defaultValue: 60, required: true, range: "5..90"
            input "reassertPulseSec", "number",
                title: "Reassert pulse (seconds) — fires immediately if a cat returns during the countdown",
                defaultValue: 90, required: true, range: "5..90"
        }

        section("The cycle") {
            input "robotTimingMinutes", "enum",
                title: "Robot's Clean Cycle Wait Time",
                options: ["3": "3 minutes", "7": "7 minutes", "15": "15 minutes"],
                defaultValue: "15", required: true, submitOnChange: true
            paragraph "<small>Set this to match the Clean Cycle Wait Time configured on the robot " +
                      "itself. Everything that depends on it is calculated from it -- see " +
                      "<b>Calculated timers</b> below.</small>"
            input "cycleTimeoutSec", "number",
                title: "Rotation → home (seconds)",
                defaultValue: 300, required: true, range: "30..1800", submitOnChange: true
            input "homeDebounceSec", "number",
                title: "Home debounce (seconds)",
                defaultValue: 30, required: true, range: "1..600", submitOnChange: true
            paragraph "<small>How long the drum must stay at home position to count as returned. " +
                      "This is what makes it a real confirmation rather than a single contact blip.</small>"
            input "countdownMotionDelaySec", "number",
                title: "Motion check delay during LR-TIMER (seconds)",
                defaultValue: 20, required: true, range: "0..120"
            paragraph "<small>Motion while the robot's timer is running is held this long before " +
                      "the reassert pulse fires. If the drum starts rotating in the meantime, the " +
                      "motion is taken to be the drum itself (it can move before its contacts " +
                      "report open) and is ignored. A real cat still gets its pulse, just this many " +
                      "seconds later. 0 = pulse immediately, as before.</small>"
            input "minRotationSec", "number",
                title: "Minimum rotation time (seconds)",
                defaultValue: 100, required: true, range: "0..600", submitOnChange: true
            paragraph "<small>The drum is never confirmed home until it has been rotating at least " +
                      "this long, however the contacts read. A full cycle on this robot takes about " +
                      "2 minutes, and a drum contact can read closed for over a minute while the " +
                      "drum pauses partway through, which would otherwise pass the home debounce " +
                      "early. Keep it below the shortest real cycle. 0 turns it off.</small>"
        }

        section("Retries and recovery") {
            input "maxAttempts", "number",
                title: "Release attempts before declaring a fault",
                defaultValue: 3, required: true, range: "1..10"
            input "retryPulseSec", "number",
                title: "Retry pulse (seconds)",
                defaultValue: 5, required: true, range: "1..90"
            paragraph "<small>If the robot never starts rotating after the initial pulse, how long " +
                      "to pulse the cat sensor again on a retry (assuming no cat is present).</small>"
            input "cooldownSec", "number",
                title: "Post-cycle cooldown (seconds)",
                defaultValue: 90, required: true, range: "0..900"
            paragraph "<small>Don't start a sequence on motion this long after a cycle, so the drum's " +
                      "own movement cannot trigger a new one. Set to 0 to disable.</small>"
            input "cooldownVisitSec", "number",
                title: "Cooldown visit length (seconds)",
                defaultValue: 60, required: true, range: "0..600"
            paragraph "<small>Motion during the cooldown is remembered. If it adds up to at least " +
                      "this long (all bursts in the cooldown together -- a real visit, not a blip), " +
                      "a sequence starts as soon as the cooldown ends, so a cat that uses the box " +
                      "right after a cycle isn't missed. On the Zooz sensor a single trigger " +
                      "reads ~30-35s (30s clear delay); cat visits 80-145s, often as two bursts. " +
                      "Not used after a cycle the app " +
                      "didn't start (Clean pressed on the robot etc.) -- someone is at the robot " +
                      "then. 0 turns this " +
                      "off (motion in the cooldown is then simply ignored).</small>"
        }

        section("Calculated timers") {
            paragraph calculatedTimersText()
            paragraph "<small>Worked out by the app from the settings above, so they always stay " +
                      "consistent with each other and with the robot. Nothing to set here.</small>"
        }
    }
}

// Keep in sync with the defaultValue: on each input in timingPage() above --
// this is what "Reset all timing settings to recommended defaults" writes.
private void resetTimingDefaults() {
    [
        waitMinutes:      [value: "15",  type: "number"],
        maxHoldMinutes:   [value: "45",  type: "number"],
        initialPulseSec:  [value: "60",  type: "number"],
        reassertPulseSec: [value: "90",  type: "number"],
        robotTimingMinutes: [value: "15", type: "enum"],
        cycleTimeoutSec:  [value: "300", type: "number"],
        homeDebounceSec:  [value: "30",  type: "number"],
        minRotationSec:   [value: "100", type: "number"],
        countdownMotionDelaySec: [value: "20", type: "number"],
        maxAttempts:      [value: "3",   type: "number"],
        retryPulseSec:    [value: "5",   type: "number"],
        cooldownSec:      [value: "90",  type: "number"],
        cooldownVisitSec: [value: "60", type: "number"],
    ].each { key, cfg -> app.updateSetting(key, cfg) }
    logWarn "All timing settings reset to recommended defaults"
    addHistory("Timing settings reset to recommended defaults")
}

// ============================================================================
//  Page: behavior options
// ============================================================================

def optionsPage() {
    dynamicPage(name: "optionsPage", title: "Behavior options") {

        section("Who handles the timing") {
            input "robotTimingMode", "bool",
                title: "Let the Litter-Robot handle the timing",
                defaultValue: false
            paragraph "<small>On: motion pulses the cat sensor immediately (pulse length is under Timing, " +
                      "default 60s), then the app waits for the drum to rotate -- the robot's own " +
                      "timer does the waiting. Motion during the pulse extends it (never past " +
                      "${PULSE_CAP_SEC}s total); motion during the wait pulses again. The WAIT window " +
                      "is not used. Quiet hours / disallowed modes still use the normal wait flow. " +
                      "Off: the app's own wait-then-pulse timing. Either way the robot's Clean Cycle " +
                      "Wait Time (Timing page) sets how long the app waits for the drum.</small>"
        }

        section("Contact sensor logic") {
            input "rotationDetect", "enum",
                title: "Count rotation as started when...",
                options: ["any": "ANY drum contact opens (redundant sensors, or one home sensor)",
                          "all": "ALL drum contacts have opened (sensors at different positions)"],
                defaultValue: "any", required: true
            input "homeDetect", "enum",
                title: "Count the drum as home when...",
                options: ["all": "ALL drum contacts are closed",
                          "any": "ANY drum contact is closed"],
                defaultValue: "all", required: true
            paragraph "<small>The drum contacts open and close many times during a cycle; the home " +
                      "debounce and minimum rotation time (Timing page) filter that out. Use " +
                      "<b>any</b> for home if a contact can finish a cycle still reading open -- " +
                      "on this robot Drum Position 2 sometimes does, and <b>all</b> would then " +
                      "fault the cycle. <b>all</b> for home only suits contacts that always " +
                      "close at rest.</small>"
        }

        section("What to confirm") {
            input "confirmCycle", "bool",
                title: "Confirm the drum completed a cycle",
                defaultValue: true
            paragraph "<small>Off: the app releases the cat sensor and returns to idle immediately, " +
                      "trusting the robot. You lose jam detection and retries.</small>"
            input "retryEnabled", "bool",
                title: "Retry the release if the drum never starts moving",
                defaultValue: true
            paragraph "<small>Off: a missed cycle goes straight to a fault with no retry.</small>"
        }

        section("Motion during the robot's countdown") {
            input "reassertOnCountdown", "bool",
                title: "Fire a reassert pulse if motion returns during the countdown",
                defaultValue: true
            paragraph "<small>A cat returning during the countdown fires a reassert pulse " +
                      "(see the pulse length and motion check delay under Timing), then resumes the " +
                      "countdown once it ends -- no full new wait. Off: the countdown runs to " +
                      "completion regardless. Robot-timing mode always re-pulses, up to the limit " +
                      "below.</small>"
            input "maxReasserts", "number",
                title: "Maximum re-pulses per sequence",
                defaultValue: 3, required: true, range: "1..50"
            paragraph "<small>Each re-pulse restarts the robot's own Clean Cycle Wait Time, so motion " +
                      "that keeps coming back can stop the robot ever cleaning. After this many in one " +
                      "sequence, further motion is left to the robot's own cat detection (which still " +
                      "holds off the cycle while a cat is actually in the box).</small>"
        }

    }
}

// ============================================================================
//  Page: status light colors
// ============================================================================

def lightPage() {
    dynamicPage(name: "lightPage", title: "Status light colors") {

        if (!statusLight) {
            section {
                paragraph "No status light is selected yet. Pick one under Devices " +
                          "(Optional — status light); these colors apply once it is set."
            }
        }

        section("Color for each step") {
            LIGHT_STEPS.each { step ->
                // "Off" would make an unresolved fault invisible.
                def opts = step.key == "FAULT" ? STATUS_COLOR_OPTIONS
                                               : STATUS_COLOR_OPTIONS + [off: "Light off"]
                input step.setting, "enum",
                    title: step.label,
                    options: opts, defaultValue: step.dflt, required: true
            }
            paragraph "<small>Changes apply when you press Done on the main page. Brightness " +
                      "and the idle auto-off timer are under Devices (Optional — status " +
                      "light); auto-off applies to the CLEAN step whatever color it uses.</small>"
        }
    }
}

// ============================================================================
//  Page: restrictions
// ============================================================================

def restrictionPage() {
    dynamicPage(name: "restrictionPage", title: "Restrictions") {

        section("Modes") {
            input "allowedModes", "mode",
                title: "Only run in these modes (leave empty for all modes)",
                multiple: true, required: false
        }

        section("Quiet hours") {
            input "quietHoursEnabled", "bool",
                title: "Suppress cycles during a time window",
                defaultValue: false, submitOnChange: true
            if (quietHoursEnabled) {
                input "quietStart", "time", title: "Quiet hours start", required: true
                input "quietEnd", "time", title: "Quiet hours end", required: true
                input "quietHoursAction", "enum",
                    title: "During quiet hours...",
                    options: ["defer": "Keep holding, cycle once quiet hours end",
                              "skip":  "Give up on this sequence and reset to idle"],
                    defaultValue: "defer", required: true
                input "deferCapMinutes", "number",
                    title: "Maximum deferral (minutes) — force the cycle after this long",
                    defaultValue: 600, required: true, range: "10..1440"
            }
        }

        section {
            paragraph "<small>Restrictions block <i>starting</i> a sequence and block the release. " +
                      "A sequence already in progress is never abandoned mid-rotation.</small>"
        }
    }
}

// ============================================================================
//  Page: history
// ============================================================================

def historyPage() {
    dynamicPage(name: "historyPage", title: "Event history") {
        section {
            paragraph historyText()
            input "btnClearHistory", "button", title: "Clear history"
        }
    }
}

// ============================================================================
//  Page summaries
// ============================================================================

private boolean devicesReady() {
    return motionSensor && drumContacts && catSensorRemote && enableSwitch
}

private deviceSummary() {
    if (!devicesReady()) return "Not yet configured"
    def bits = ["${motionSensor.displayName}", "${drumContacts.size()} drum contact(s)"]
    if (autoCreateOutputs) bits << "${outputChildren().size()} app-managed output(s)"
    if (statusLight) {
        def lightBit = "status light: ${statusLight.displayName} @ ${statusLightLevel ?: 100}%"
        if (((statusLightAutoOffMinutes ?: 0) as int) > 0) lightBit += ", off ${statusLightAutoOffMinutes}m after clean"
        bits << lightBit
    }
    if (resetButtonDevice) {
        bits << "reset button: ${resetButtonDevice.displayName} #${resetButtonNumber ?: 1} (${resetButtonAction ?: 'pushed'})"
    }
    return bits.join(" · ")
}

private String notificationsSummary() {
    def bits = []
    bits << (notifiers ? notifiers*.displayName.join(", ") : "no notification devices")
    if (tempDevices()) bits << "temporary contact: ${tempContactStatus()}"
    if (batteryMonitorEnabled != false) bits << "battery alert <${batteryThreshold ?: 50}%"
    return bits.join(" · ")
}

private timingSummary() {
    return "robot wait ${robotWaitMinutes()} min · ${waitMinutes ?: 15} min wait · " +
           "${initialPulseSec ?: 60}s/${reassertPulseSec ?: 90}s pulses · " +
           "max wait ${maxHoldMinutes ?: 45} min · ${maxAttempts ?: 3} attempts"
}

private optionsSummary() {
    def bits = []
    if (robotTimingMode == true) bits << "robot timing"
    bits << ((confirmCycle == false) ? "no cycle confirmation" : "confirm cycle")
    bits << "rotation: ${rotationDetect ?: 'any'} · home: ${homeDetect ?: 'all'}"
    if (reassertOnCountdown == false) bits << "no countdown re-assert"
    if (retryEnabled == false) bits << "no retries"
    return bits.join(" · ")
}

private lightSummary() {
    if (!statusLight) return "No status light selected"
    return LIGHT_STEPS.collect { step ->
        def c = stepColor(step.key)
        "${step.key == 'FAULT' ? 'fault' : phaseLabel(step.key)}: ${c == 'off' ? 'off' : STATUS_COLOR_OPTIONS[c].toLowerCase()}"
    }.join(" · ")
}

private restrictionSummary() {
    def bits = []
    if (allowedModes) bits << "modes: ${allowedModes.join(', ')}"
    if (quietHoursEnabled) bits << "quiet hours (${quietHoursAction == 'skip' ? 'skip' : 'defer'})"
    return bits ? bits.join(" · ") : "No restrictions"
}

private statusText() {
    def lines = []
    lines << "<b>Version:</b> ${APP_VERSION}"
    lines << "<b>Phase:</b> ${phaseLabel(state.phase ?: 'IDLE')}"
    if (enableSwitch && !isEnabled()) {
        lines << "<b>Enabled:</b> No — ${enableSwitch.displayName} is off, motion is being ignored"
    }
    def sensors = sensorStatusText()
    if (sensors) lines << sensors

    def estBits = []
    def avg = avgCycleDurationSec()
    if (avg != null) {
        estBits << "~${fmtSecs(avg)} avg (last ${state.cycleDurations.size()} confirmed)"
    }
    def cfg = configuredCycleEstimateSec()
    if (cfg != null) estBits << "~${fmtSecs(cfg)} best case (current settings)"
    if (estBits) lines << "<b>Estimated cycle time:</b> ${estBits.join(' · ')}"

    if (state.phase && state.phase != "IDLE") {
        lines << "<b>Release attempts:</b> ${state.attempts ?: 0} of ${maxAttempts}"
        if (state.sequenceStarted) {
            lines << "<b>Sequence started:</b> ${fmt(state.sequenceStarted)} " +
                     "(${elapsed(state.sequenceStarted)} ago)"
        }
        if (state.deferredReason) lines << "<b>Deferred:</b> ${state.deferredReason}"
        def upcoming = upcomingEventsText()
        if (upcoming) lines << upcoming
    } else if (state.cooldownUntil && state.cooldownUntil > now()) {
        lines << "<b>Cooldown:</b> motion ignored for another ${fmtRemaining(state.cooldownUntil)} " +
                 "(until ${fmt(state.cooldownUntil)})"
        if (state.cooldownVisitAt) {
            lines << "<b>Cat visit during cooldown:</b> ${fmt(state.cooldownVisitAt as Long)} " +
                     "(${fmtSecs(state.cooldownVisitDurSec as int)}) -- will clean when the cooldown ends"
        }
    }

    if (state.lastSuccess) {
        def tookText = state.lastCycleDurationSec != null ? " (took ${fmtSecs(state.lastCycleDurationSec)})" : ""
        lines << "<b>Last confirmed cycle:</b> ${fmt(state.lastSuccess)}${tookText}"
    }
    if (state.lastFault)   lines << "<b>Last fault:</b> ${state.lastFaultReason} — ${fmt(state.lastFault)}"
    def resp = pulseResponseText()
    if (resp) lines << resp
    if (state.lowBatteryDevices) {
        def bits = state.lowBatteryDevices.collect { k, v -> "${v.name} (${v.pct}%)" }
        lines << "<b>Low battery:</b> ${bits.join(', ')}"
    }
    return lines.join("<br>")
}

// ---- "How it runs" (main page) -----------------------------------------------

// Status on the left, How it runs on the right. Hubitat stacks sections one
// under another, so the two columns are a single HTML block; flex-wrap drops
// the right column under the left one when the screen is too narrow for both.
private String statusAndFlowText() {
    if (!devicesReady()) return statusText()
    String col = "flex:1 1 320px;min-width:0"
    return "<div style='display:flex;flex-wrap:wrap;gap:16px 32px;align-items:flex-start'>" +
           "<div style='${col}'>${statusText()}</div>" +
           "<div style='${col}'><div style='font-weight:bold;margin-bottom:6px'>How it runs</div>" +
           "${processFlowText()}</div>" +
           "</div>"
}

// The whole process as an ordered list, built from the saved settings and
// devices, so it always describes what the app will actually do. The step the
// app is in right now is marked.
private String processFlowText() {
    boolean robotMode = robotTimingMode == true
    String phase = state.phase ?: "IDLE"
    String motionName = motionSensor?.displayName ?: "motion sensor"
    String catName = catSensorRemote?.displayName ?: "cat sensor"
    String contactNames = drumContacts ? drumContacts.collect { it.displayName }.join(" and ") : "drum contacts"
    String rotWord = (rotationDetect ?: "any") == "all" ? "all" : "any"
    String homeWord = (homeDetect ?: "all") == "any" ? "any" : "all"
    int pulse = (initialPulseSec ?: 60) as int
    int maxRe = maxReassertsSetting()
    int motionHold = countdownMotionDelaySetting()
    int cool = (cooldownSec ?: 90) as int

    def steps = []

    // CLEAN / trigger
    def trig = []
    trig << "Waiting for motion on <b>${motionName}</b>."
    def ignored = ["while ${enableSwitch?.displayName ?: 'the enable switch'} is off",
                   "while a fault is active",
                   "for ${fmtSecs(cool)} after every cycle (cooldown, also after a rotation seen while CLEAN)"]
    if (allowedModes) ignored << "outside modes ${allowedModes.join(', ')}"
    trig << "Motion is ignored ${ignored.join('; ')}."
    if (cooldownVisitSetting() > 0 && cool > 0) {
        trig << "Motion during the cooldown that adds up to <b>${cooldownVisitSetting()}s</b> or more is " +
                "remembered, and starts a sequence once the cooldown ends (unless the drum turns first). " +
                "Not after a cycle the app didn't start, e.g. Clean pressed on the robot."
    }
    steps << [key: "IDLE", title: "CLEAN", lines: trig]

    // WAIT (normal mode, or robot mode's fallback when the pulse is blocked)
    def waitLines = []
    int waitMin = (waitMinutes ?: 15) as int
    int holdMin = (maxHoldMinutes ?: 45) as int
    if (robotMode) {
        waitLines << "Skipped -- robot-timing mode pulses straight away."
        if (allowedModes || quietHoursEnabled) {
            waitLines << "Used only when quiet hours or a disallowed mode block the pulse: then it " +
                         "waits ${waitMin} min of no motion as below."
        }
    } else {
        waitLines << "Cat sensor stays off. Pulses after <b>${waitMin} min</b> with no motion; any " +
                     "motion restarts that ${waitMin} min."
        waitLines << "Pulses anyway after <b>${holdMin} min</b> in total (maximum wait)."
    }
    if (quietHoursEnabled) {
        waitLines << "Quiet hours: " + ((quietHoursAction == "skip") ? "the sequence is dropped." :
                     "the pulse is held until they end, at most ${(deferCapMinutes ?: 600) as int} min.")
    }
    steps << [key: "WAIT", title: "WAIT", lines: waitLines]

    // PULSE
    def pulseLines = ["<b>${catName}</b> on for <b>${pulse}s</b>, then off."]
    if (robotMode) pulseLines << "Motion during the pulse extends it, never past ${PULSE_CAP_SEC}s in total."
    steps << [key: "PULSE", title: "PULSE", lines: pulseLines]

    // LR-TIMER
    def timerLines = []
    timerLines << "The robot's own Clean Cycle Wait Time runs: <b>${robotWaitMinutes()} min</b>."
    if (robotMode || reassertOnCountdown != false) {
        timerLines << "Motion here: held ${motionHold}s (dropped if the drum starts), then " +
                      "${catName} is re-pulsed for ${reassertPulseLen()}s, which restarts the robot's " +
                      "${robotWaitMinutes()} min. At most <b>${maxRe}</b> re-pulse(s) per sequence; " +
                      "after that motion is left to the robot."
    } else {
        timerLines << "Motion here is ignored (re-pulsing is turned off)."
    }
    int attempts = (maxAttempts ?: 3) as int
    if (retryEnabled == false) {
        timerLines << "No rotation within <b>${fmtSecs(countdownSec())}</b> of the release: fault."
    } else {
        timerLines << "No rotation within <b>${fmtSecs(countdownSec())}</b> of the release: retry " +
                      "pulse of ${(retryPulseSec ?: 5) as int}s; fault after ${attempts} attempt(s)."
    }
    if (confirmCycle == false) {
        timerLines = ["Cycle confirmation is off: the app returns to CLEAN as soon as the pulse ends."]
    }
    steps << [key: "COUNTDOWN", title: "LR-TIMER", lines: timerLines]

    // CYCLING
    def cycLines = []
    cycLines << "Starts when <b>${rotWord}</b> of ${contactNames} opens. Motion is ignored."
    cycLines << "Home when <b>${homeWord}</b> read closed for <b>${(homeDebounceSec ?: 30) as int}s</b> " +
                "without reopening, and the drum has been rotating at least " +
                "<b>${minRotationSetting()}s</b>."
    cycLines << "Not home within <b>${fmtSecs(cycleTimeoutLen())}</b> of the rotation starting: fault."
    steps << [key: "CYCLING", title: "CYCLING", lines: cycLines]

    // back to CLEAN
    def doneLines = ["Cycle confirmed${notifySuccess ? ', notification sent' : ''}; " +
                     "motion ignored for <b>${fmtSecs(cool)}</b> (cooldown)."]
    steps << [key: "DONE", title: "back to CLEAN", lines: doneLines]

    def items = steps.collect { st ->
        boolean here = (st.key == phase) || (st.key == "COUNTDOWN" && phase == "REASSERT")
        String light = ""
        if (statusLight && st.key != "DONE") {
            String c = stepColor(st.key)
            light = " <small>(light: ${c == 'off' ? 'off' : STATUS_COLOR_OPTIONS[c]?.toLowerCase()})</small>"
        }
        String head = "<b>${st.title}</b>${light}" + (here ? " <b style='color:#c60'>&larr; now</b>" : "")
        "<li style='margin-bottom:6px'>${head}<br>${st.lines.join('<br>')}</li>"
    }

    def footer = []
    footer << "<b>Mode:</b> " + (robotMode ? "the Litter-Robot handles the timing" :
                                 "the app waits for a quiet box, then pulses")
    // One visit, no re-pulses: wait (normal mode) + pulse + robot wait +
    // a rotation (~2 min, never less than the minimum rotation) + debounce.
    int typical = (robotMode ? 0 : waitMin * 60) + pulse + robotWaitMinutes() * 60 +
                  Math.max(minRotationSetting(), 130) + ((homeDebounceSec ?: 30) as int)
    footer << "<b>Typical run</b> (one visit, no re-pulses): about ${fmtSecs(typical)} from motion to CLEAN"
    footer << "<b>Cat sensor check:</b> the drum should start ${robotWaitMinutes()} min after the " +
              "last pulse; if it follows an earlier pulse instead, the last one was missed " +
              "(two misses in a row send a notification)"
    footer << "<b>Watchdog:</b> resets a sequence stuck longer than its calculated budget " +
              "(${fmtSecs(postReleaseBudgetSec())} after each release); never during a rotation"
    if (statusLight) {
        footer << "<b>Fault:</b> light turns ${STATUS_COLOR_OPTIONS[stepColor('FAULT')]?.toLowerCase()}; " +
                  "clears on the reset button or a full manual cycle at the robot"
    } else {
        footer << "<b>Fault:</b> clears on the reset button or a full manual cycle at the robot"
    }

    return "<ol style='padding-left:20px;margin:0'>${items.join('')}</ol>" +
           "<small>${footer.join('<br>')}</small>"
}

// The single soonest scheduled event for the sequence in progress, from the
// deadlines scheduleTimer() recorded, with both its clock time and a countdown.
// Only ever considers timers relevant to the current phase -- a stale deadline
// from a phase we've since left is never a candidate.
private String upcomingEventsText() {
    def candidates = []
    def add = { String label, Long epoch ->
        if (epoch == null || epoch <= now()) return
        candidates << [label: label, epoch: epoch]
    }

    switch (state.phase) {
        case "WAIT":
            add("pulses cat sensor", state.deadlines?.waitElapsed)
            add("max-wait forces pulse", state.deadlines?.holdCapReached)
            break
        case "PULSE":
            add("pulse ends, watching for rotation begins", state.deadlines?.pulseDone)
            break
        case "COUNTDOWN":
            add("retry/fault if no rotation", state.deadlines?.rotateTimeout)
            add("re-pulse for motion unless the drum starts", state.deadlines?.countdownMotionCheck)
            add("retry pulse ends", state.deadlines?.retryPulseDone)
            break
        case "REASSERT":
            add("reassert pulse ends", state.deadlines?.reassertPulseDone)
            break
        case "CYCLING":
            add("fault if drum doesn't return home", state.deadlines?.cycleTimeout)
            add("confirming home", state.deadlines?.confirmHome)
            break
        case "IDLE":
            add("status light turns off", state.deadlines?.statusLightOff)
            break
        default:
            return null
    }
    add("watchdog forces reset", state.deadlines?.watchdog)

    if (!candidates) return null
    def next = candidates.min { it.epoch }
    def secs = ((next.epoch - now()) / 1000) as int
    return "<b>Next expected action:</b> ${next.label} at ${fmt(next.epoch)} (in ${fmtSecs(secs)})"
}

// Rolling average of how long the last few confirmed cycles actually took.
private Integer avgCycleDurationSec() {
    def list = state.cycleDurations
    if (!list) return null
    return (list.sum() / list.size()) as int
}

// Best-case total for a single clean visit under the current settings: the
// full wait window, the initial pulse, and the robot's own release-to-home
// timing budget.
private Integer configuredCycleEstimateSec() {
    if (!initialPulseSec || !cycleTimeoutSec) return null
    // Robot-timing mode has no WAIT window, and its countdown is its own setting.
    if (robotTimingMode != true && !waitMinutes) return null
    int waitSec = robotTimingMode == true ? 0 : ((waitMinutes as int) * 60)
    return waitSec + (initialPulseSec as int) + countdownSec() +
           cycleTimeoutLen() + ((homeDebounceSec ?: 0) as int)
}

private historyText() {
    if (!state.history) return "<i>No events recorded.</i>"
    def rows = state.history.collect { h ->
        "<tr><td style='padding-right:12px;white-space:nowrap;vertical-align:top'>" +
        "<small>${fmt(h.t)}</small></td><td><small>${h.e}</small></td></tr>"
    }.join("")
    return "<table>${rows}</table>"
}

// Live state of the motion sensor and each drum contact, read from the devices
// when the page renders, with how long each has been in that state. Lets the
// Status page be checked against what is physically happening at the robot.
private String sensorStatusText() {
    def lines = []
    if (motionSensor) {
        lines << "<b>Motion:</b> ${deviceStateText(motionSensor, 'motion', 'active')}"
    }
    if (drumContacts) {
        def bits = drumContacts.collect { dev ->
            "${dev.displayName} ${deviceStateText(dev, 'contact', 'open')}"
        }
        def closed = drumContacts.count { it.currentValue("contact") == "closed" }
        String home = closed == drumContacts.size() ? "all closed (home)" :
                      closed == 0 ? "all open" : "${closed} of ${drumContacts.size()} closed"
        lines << "<b>Drum contacts:</b> ${home}<br>&nbsp;&nbsp;" + bits.join("<br>&nbsp;&nbsp;")
    }
    return lines.join("<br>")
}

// "<value> for <duration> (since <time>)" for one attribute of one device, with
// the value in bold when it matches highlightValue (active motion / open contact).
private String deviceStateText(dev, String attr, String highlightValue) {
    try {
        def st = dev.currentState(attr)
        if (st == null) return "<i>no ${attr} reported yet</i>"
        String v = st.value
        String shown = v == highlightValue ? "<b>${v}</b>" : v
        Long since = st.date?.time
        return since ? "${shown} for ${elapsed(since)} (since ${fmt(since)})" : shown
    } catch (e) {
        return "<i>could not read ${attr}: ${e.message}</i>"
    }
}

private fmt(Long epoch) {
    return new Date(epoch).format("MMM d, h:mm:ss a", location.timeZone)
}

private elapsed(Long since) {
    return fmtSecs(((now() - since) / 1000) as int)
}

private String fmtRemaining(Long epoch) {
    return fmtSecs(((epoch - now()) / 1000) as int)
}

private String fmtSecs(int secs) {
    if (secs < 0) secs = 0
    if (secs < 60) return "${secs}s"
    def mins = (secs / 60) as int
    return (mins < 60) ? "${mins}m" : "${(mins / 60) as int}h ${mins % 60}m"
}

// User-facing display name for a phase. Internal state.phase values (IDLE,
// WAIT, PULSE, COUNTDOWN, REASSERT, CYCLING) are unchanged -- this only
// affects what's shown on the Status page, in History, and in notifications.
@Field static final Map<String, String> PHASE_LABELS = [IDLE: "CLEAN", COUNTDOWN: "LR-TIMER"]

private String phaseLabel(String phase) {
    return PHASE_LABELS[phase] ?: phase
}

// ============================================================================
//  Lifecycle
// ============================================================================

def installed() {
    state.phase = "IDLE"
    state.attempts = 0
    state.installedVersion = APP_VERSION
    addHistory("App installed, version ${APP_VERSION}")
    initialize()
}

def updated() {
    unsubscribe()
    unschedule()

    if (state.installedVersion != APP_VERSION) {
        def from = state.installedVersion ?: "unknown"
        logWarn "Upgraded from version ${from} to ${APP_VERSION}"
        addHistory("Upgraded ${from} &rarr; ${APP_VERSION}")
        state.installedVersion = APP_VERSION
        ["faultBlinking", "faultBlinkOn", "lightResyncStep"].each { state.remove(it) }
    }

    initialize()
}

def uninstalled() {
    unschedule()
    removeChildren()
}

def initialize() {
    if (state.phase == null) state.phase = "IDLE"
    if (state.attempts == null) state.attempts = 0

    ensureChildDevices()

    subscribe(motionSensor, "motion", "motionHandler")
    subscribe(drumContacts, "contact", "contactHandler")
    subscribe(enableSwitch, "switch", "enableSwitchHandler")
    subscribe(catSensorRemote, "switch", "catSensorHandler")
    subscribe(drumContacts, "battery", "batteryHandler")
    if (tempNotifiers) subscribe(tempNotifiers, "lastStatus", "tempStatusHandler")
    if (sitterAutoClearDue()) {
        clearSitter("Until date (${fmtDay(tempDay(tempNotifyEnd))}) has passed", false)
    } else if (tempUseSitterEmail) {
        applySitterEmail()
    }
    if (tempUseSitterEmail || getChildDevice(dniFor("sitter-email"))) {
        schedule("0 5 0 * * ?", "sitterAutoClearCheck")
    }
    if (sitterEmailDev()) subscribe(sitterEmailDev(), "lastStatus", "tempStatusHandler")
    if (resetButtonDevice) {
        subscribe(resetButtonDevice, resetButtonAction ?: "pushed", "resetButtonHandler")
    }
    checkBatteryLevels()

    // Hubitat convention: never leave debug logging on indefinitely.
    if (logEnable) {
        runIn(1800, "logsOff", [overwrite: true])
        logDebug "Debug logging will auto-disable in 30 minutes"
    }

    // Warn about settings that will misbehave together rather than failing quietly.
    if (((maxHoldMinutes ?: 45) as int) < ((waitMinutes ?: 15) as int) * 2) {
        logWarn "Max wait (${maxHoldMinutes} min) is less than 2x the wait window " +
                "(${waitMinutes} min) -- forced pulses will be common"
    }

    // A settings change mid-sequence leaves timers unscheduled by updated().
    // Rather than try to rebuild them, reset to a known-good state.
    if (state.phase != "IDLE") {
        logWarn "Settings changed during a ${state.phase} sequence -- resetting to IDLE"
        addHistory("Config saved during ${phaseLabel(state.phase)}; forced reset")
        resetToIdle()
    } else {
        applyIdleOutputs()
    }

    updateLabel()
    logInfo "Initialized v${APP_VERSION}. Wait window ${waitMinutes} min, max wait ${maxHoldMinutes} min."
}

private updateLabel() {
    def phase = state.phase ?: "IDLE"
    def suffix = ""
    def color
    if (!isEnabled()) {
        color = "gray"
        suffix = " disabled"
    } else {
        color = (phase == "IDLE") ? "green" : "orange"
        if (phase == "IDLE" && faultActive()) color = "red"
    }
    app.updateLabel("Litter Robot Cleanup Manager <span style='color:${color}'>(${phaseLabel(phase)}${suffix})</span>")
}

// Driven by state.lastFault, not a read-back of faultDev()'s switch attribute.
// faultDev() may be a real physical switch when autoCreateOutputs is off, and
// even the built-in virtual one goes through Hubitat's own command queue --
// either way, currentValue() isn't guaranteed to reflect an off() this app just
// sent in the same handler. That bit the status light specifically (2.3.1): a
// stale read-back at reset left the light on the fault color with nothing to
// ever flip it back to green.
// state.lastFault is set/cleared synchronously by this app itself, so checking
// it instead has no such race.
private boolean faultActive() {
    return state.lastFault != null
}

// ============================================================================
//  Child devices
// ============================================================================

private String dniFor(String key) {
    return "lrcm-${app.id}-${key}"
}

private void ensureChildDevices() {
    if (!autoCreateOutputs) return

    CHILD_SPECS.each { spec ->
        def dni = dniFor(spec.key)
        if (getChildDevice(dni)) return
        try {
            addChildDevice("hubitat", "Virtual Switch", dni,
                [name: "Virtual Switch", label: spec.label, isComponent: false])
            logInfo "Created child device '${spec.label}'"
            addHistory("Created child device ${spec.label}")
        } catch (e) {
            logWarn "Could not create child device '${spec.label}': ${e.message}. " +
                    "Create a Virtual Switch manually and select it instead."
        }
    }
}

// Only the switch outputs -- the sitter email device holds mail server
// settings the user typed in by hand, so it is never removed with them.
private List outputChildren() {
    Set outDnis = CHILD_SPECS.collect { dniFor(it.key) } as Set
    return getChildDevices().findAll { it.deviceNetworkId in outDnis }
}

private void removeChildren() {
    outputChildren().each { dev ->
        try {
            deleteChildDevice(dev.deviceNetworkId)
            logInfo "Removed child device '${dev.displayName}'"
        } catch (e) {
            logWarn "Could not remove child device '${dev.displayName}': ${e.message}. " +
                    "It may be in use by a dashboard or another app."
        }
    }
}

// Each accessor returns the app-managed child when auto-create is on, or the
// user-selected device when it is off. Both may legitimately be null.
private armedDev()    { autoCreateOutputs ? getChildDevice(dniFor("armed"))    : armedSwitch }
private sequenceDev() { autoCreateOutputs ? getChildDevice(dniFor("sequence")) : sequenceSwitch }
private dirtyDev()    { autoCreateOutputs ? getChildDevice(dniFor("dirty"))    : dirtySwitch }
private faultDev()    { autoCreateOutputs ? getChildDevice(dniFor("fault"))    : faultSwitch }

// ============================================================================
//  Buttons
// ============================================================================

void appButtonHandler(String btn) {
    switch (btn) {
        case "btnReset":
            performManualReset("Status page button", false)
            break
        case "btnEnable":
            logInfo "Auto-clean turned back on from the app's own Status page"
            addHistory("Auto-clean turned on (manual)")
            enableSwitch.on()
            break
        case "btnResetTiming":
            resetTimingDefaults()
            break
        case "btnClearSitter":
            clearSitter("cleared from the Notifications page", true)
            break
        case "btnCreateSitterEmail":
            createSitterEmailDev()
            break
        case "btnTempTest":
            sendTempTest()
            break
        case "btnClearHistory":
            state.history = []
            logInfo "Event history cleared"
            break
        case "btnRemoveChildren":
            logWarn "Manual removal of app-created devices requested"
            removeChildren()
            break
    }
}

// Shared by the Status page button and the optional physical/virtual reset
// button device -- both clear any fault and force IDLE. The Status page button
// clears everything, cooldown included (user, 2026-12-15); the physical button
// is pressed at the robot, usually right after a manual cycle, so it starts
// the post-cycle cooldown.
private void performManualReset(String source, boolean startCooldown = true) {
    logWarn "Manual reset requested (${source})"
    addHistory("Manual reset from ${phaseLabel(state.phase)} (${source})")
    if (faultActive()) notifyTempFaultCleared("reset (${source})")
    faultDev()?.off()
    state.lastFault = null
    state.lastFaultReason = null
    state.faultRecoveryContacts = []
    state.faultRecoveryRotationAt = null
    state.statusLightBoosted = true
    if (startCooldown) {
        // Same post-cycle cooldown a normal completed cycle gets -- the drum just
        // finished rotating, and the motion sensor tends to fire in the minutes after.
        state.cooldownUntil = now() + (((cooldownSec ?: 90) as int) * 1000)
        state.cooldownManual = true
    } else {
        state.cooldownUntil = null
        state.cooldownManual = false
    }
    clearCooldownMotion(null)
    resetToIdle()
}

// Fires when contactHandler sees a full rotation-then-home cycle while a fault
// is active -- the user fixed the robot by hand and ran a clean cycle on it
// directly. Clears the fault the same way a manual reset does, but driven by
// the drum itself rather than a button, and logged distinctly so history shows
// it wasn't the user pressing anything in Hubitat.
private void faultRecoveryComplete() {
    logInfo "Drum completed a full cycle while faulted -- treating as a manual fix, clearing fault"
    addHistory("Fault cleared automatically after a manual clean cycle on the robot")
    notifyTempFaultCleared("the robot ran a full clean cycle")
    faultDev()?.off()
    state.lastFault = null
    state.lastFaultReason = null
    state.faultRecoveryContacts = []
    state.faultRecoveryRotationAt = null
    state.statusLightBoosted = true
    // The drum has just finished a cycle: same cooldown as a normal completed
    // cycle, so its own movement (or the person who ran it walking away)
    // can't start a new sequence straight away.
    state.cooldownUntil = now() + (((cooldownSec ?: 90) as int) * 1000)
    state.cooldownManual = true
    clearCooldownMotion(null)
    resetToIdle()
}

// Fires on the configured action (pushed/held/doubleTapped) for the optional
// resetButtonDevice -- only reacts to the specific button number configured,
// since most button controllers have several.
def resetButtonHandler(evt) {
    def wantButton = (resetButtonNumber ?: 1) as Integer
    if ((evt.value as Integer) != wantButton) return
    performManualReset("${evt.device.displayName} button ${wantButton} ${evt.name}")
}

// ============================================================================
//  Event handlers
// ============================================================================

def motionHandler(evt) {
    logDebug "motion ${evt.value} (phase ${state.phase})"
    // Info-level record of every raw motion event (not just ones that act), so the
    // sensor's active/inactive pattern around cycles can be reviewed in the app log.
    String ctx = "phase ${state.phase}"
    if (inCooldown()) ctx += ", cooldown ${((state.cooldownUntil - now()) / 1000) as int}s left"
    if (faultActive()) ctx += ", fault active"
    logInfo "Motion sensor ${evt.value} (${ctx})"

    if (evt.value == "active") {
        switch (state.phase) {

            case "IDLE":
                if (faultActive()) {
                    logDebug "Motion ignored -- fault is active, waiting for a manual clean " +
                             "cycle on the robot to confirm it's fixed"
                    return
                }
                if (!isEnabled()) {
                    logDebug "Motion ignored -- ${enableSwitch.displayName} is off"
                    return
                }
                if (!modeAllowed()) {
                    logDebug "Motion ignored -- mode ${location.mode} is not permitted"
                    return
                }
                if (inCooldown()) {
                    logDebug "Motion ignored -- post-cycle cooldown for another " +
                             "${((state.cooldownUntil - now()) / 1000) as int}s"
                    noteCooldownMotionActive()
                    return
                }
                startSequence()
                break

            case "WAIT":
                // Rolling window: cancel the pending pulse. It gets re-armed when
                // motion goes inactive again, giving a full fresh wait window.
                clearTimer("waitElapsed")
                state.deferredReason = null
                logDebug "Wait extended -- window cancelled, will restart on inactive"
                break

            case "PULSE":
                if (robotTimingMode == true) {
                    extendPulse()
                    break
                }
                // The pulse is a short, fixed commitment -- extending it risks holding
                // the sensor past what the robot's hardware tolerates. Noted, not acted
                // on: if the cat is still there once it ends, the rotateTimeout retry
                // logic re-checks live motion before deciding what to do next.
                logDebug "Motion during initial pulse -- noted, pulse continues to completion"
                break

            case "COUNTDOWN":
                if (reassertOnCountdown == false && robotTimingMode != true) {
                    logDebug "Motion during countdown -- reassert disabled by config, ignoring"
                    return
                }
                int maxRe = maxReassertsSetting()
                if ((state.reassertCount ?: 0) >= maxRe) {
                    logInfo "Motion during robot countdown -- already re-pulsed ${maxRe} time(s) this " +
                            "sequence, leaving it to the robot's own cat detection"
                    return
                }
                int hold = countdownMotionDelaySetting()
                if (hold <= 0) {
                    countdownMotionConfirmed()
                } else if ((state.deadlines?.countdownMotionCheck ?: 0L) > now()) {
                    logDebug "Motion during countdown -- check already pending"
                } else {
                    logInfo "Motion during robot countdown -- re-pulsing in ${hold}s unless the drum starts rotating"
                    scheduleTimer(hold, "countdownMotionCheck")
                }
                break

            case "REASSERT":
                if (robotTimingMode == true) {
                    extendPulse()
                    break
                }
                // Same reasoning as PULSE: let the fixed pulse finish rather than
                // extend it.
                logDebug "Motion during reassert pulse -- noted, pulse continues to completion"
                break

            case "CYCLING":
                // Deliberately ignored. The drum is mid-rotation and cannot be stopped.
                logDebug "Motion during rotation -- ignored by design"
                break
        }
        return
    }

    // evt.value == "inactive"
    if (state.phase == "IDLE" && state.cooldownMotionStart) {
        noteCooldownMotionInactive()
        return
    }
    if (state.phase == "WAIT") {
        scheduleTimer(((waitMinutes ?: 15) as int) * 60, "waitElapsed")
        logDebug "Motion clear -- pulsing in ${waitMinutes ?: 15} min unless motion returns"
    }
}

def contactHandler(evt) {
    logDebug "${evt.displayName} ${evt.value} (phase ${state.phase})"

    // While a fault is active, the app isn't running a sequence of its own (phase
    // sits at IDLE, see fault()) and motionHandler ignores motion entirely. Instead,
    // watch the drum contacts directly for a full rotation-then-home cycle -- the
    // user fixing the problem at the robot itself and running a clean cycle by hand.
    // Seeing that through to completion is treated as confirmation it's fixed, and
    // clears the fault without ever touching the cat sensor or starting a WAIT timer.
    if (state.phase == "IDLE" && faultActive()) {
        if (evt.value == "open") {
            noteFaultRecoveryContactOpened(evt.device.id as String)
            if (faultRecoveryRotationStarted()) {
                logDebug "Rotation detected during fault -- watching for home to confirm the manual fix"
            }
            // The drum's position sensor(s) chatter open/closed repeatedly as
            // multiple lobes pass during a single rotation -- any contact
            // re-opening means it isn't actually home yet, so cancel a pending
            // confirmation the same way the normal CYCLING path does.
            clearTimer("confirmFaultRecoveryHome")
        } else if (evt.value == "closed" && faultRecoveryRotationStarted() && drumIsHome()) {
            // Don't trust the first "closed" event on its own -- it was firing
            // on mid-rotation chatter (one contact momentarily closed while
            // another was still open) and clearing the fault a couple of
            // minutes before the drum actually finished, in turn letting real
            // motion right after start a normal WAIT cycle instead of settling
            // at CLEAN. Debounce it exactly like confirmHome() does.
            scheduleTimer(homeConfirmDelaySec(state.faultRecoveryRotationAt), "confirmFaultRecoveryHome")
        }
        return
    }

    // Drum turning while CLEAN: Clean pressed on the robot, or the robot
    // cycling on its own. Not a sequence of ours, but the drum trips the motion
    // sensor (~38s into a rotation), so hold the cooldown until cooldownSec
    // after the last contact movement.
    if (state.phase == "IDLE") {
        if (evt.value == "open") {
            if (!inCooldown()) {
                logInfo "Drum rotating while CLEAN -- ignoring motion until ${cooldownSec ?: 90}s after it stops"
                addHistory("Drum rotated while CLEAN; cooldown held")
            }
            state.cooldownUntil = now() + (((cooldownSec ?: 90) as int) * 1000)
            state.cooldownManual = true
            // The robot is cleaning on its own, so a visit remembered from the
            // cooldown has been dealt with.
            clearCooldownMotion("the drum rotated")
        }
        return
    }

    if (evt.value == "open") {
        if (state.phase == "COUNTDOWN") {
            noteContactOpened(evt.device.id as String)
            if (rotationStarted()) {
                // Two drum contacts can open within milliseconds of each other at
                // rotation start, and Hubitat can run their event handlers as
                // overlapping executions that each read state.phase as COUNTDOWN
                // before either's setPhase() write lands -- causing a duplicate
                // transition. A prior fix used an atomicState-backed latch here,
                // but that's still a check-then-set: two executions can both read
                // it as unset before either's write commits if the two contact
                // events land in the same tick (observed live 2026-09-20). Defer
                // to a scheduled job instead -- runIn's own overwrite:true
                // collapses any number of same-tick schedule calls into a single
                // queued job, so confirmRotationDetected() only ever runs once.
                runIn(1, "confirmRotationDetected", [overwrite: true])
            } else {
                logDebug "Rotation partially detected (${state.openedContacts?.size() ?: 0} of " +
                         "${drumContacts.size()}) -- waiting for the rest"
            }
        } else if (state.phase == "CYCLING") {
            clearTimer("confirmHome")
        } else if (state.phase in ["WAIT", "PULSE", "REASSERT"]) {
            // The drum is turning although the robot was never (successfully)
            // triggered by this app. Require every contact so one chattering
            // sensor can't abort the wait, whatever rotationDetect says.
            // Opens must also land close together: a long WAIT could otherwise
            // add up unrelated stray events hours apart into "all contacts".
            if (!state.openedContacts || (now() - (state.unexpectedOpenStart ?: 0L)) > 300000L) {
                state.openedContacts = []
                state.unexpectedOpenStart = now()
            }
            noteContactOpened(evt.device.id as String)
            if ((state.openedContacts?.size() ?: 0) >= drumContacts.size()) {
                runIn(1, "confirmUnexpectedRotation", [overwrite: true])
            }
        }
        return
    }

    // evt.value == "closed"
    if (state.phase == "CYCLING" && drumIsHome()) {
        int delay = homeConfirmDelaySec(state.rotationStartedAt)
        scheduleTimer(delay, "confirmHome")
        logDebug "Drum reads home -- confirming in ${delay}s"
    }
}

// Fires countdownMotionDelaySec after motion during COUNTDOWN. Still in
// COUNTDOWN means the drum didn't start moving, so it was a cat: re-pulse.
// Any other phase (rotation confirmed, reset, fault) means there's nothing to do.
def countdownMotionCheck() {
    clearTimer("countdownMotionCheck")
    if (state.phase != "COUNTDOWN") {
        logDebug "Countdown motion check fired in ${state.phase} -- nothing to do"
        return
    }
    countdownMotionConfirmed()
}

private void countdownMotionConfirmed() {
    state.reassertCount = (state.reassertCount ?: 0) + 1
    logInfo "Cat returned during robot countdown -- firing reassert pulse " +
            "(${state.reassertCount} of ${maxReassertsSetting()})"
    addHistory("Motion during countdown; pulsed cat sensor ${reassertPulseLen()}s")
    enterReassert()
}

// ---- Motion during the post-cycle cooldown ------------------------------------
//
// The cooldown keeps the drum's own movement from starting a new sequence, but
// a cat can use the box a few minutes after a cycle (2026-12-14 07:39:44, 4m17s,
// 3.5 min after the drum got home). That motion is remembered here and, once
// the cooldown is over, a visit of at least cooldownVisitSec starts a sequence.
// Bursts are added up (state.cooldownMotionTotalSec): the Zooz sensor reports
// one visit as several short bursts (2026-12-16 21:59, 36s + 52s).

// 0 is a valid value (off), so no "?: default" fallback.
private int cooldownVisitSetting() {
    return settings.cooldownVisitSec != null ? (settings.cooldownVisitSec as int) : 60
}

private void noteCooldownMotionActive() {
    if (cooldownVisitSetting() <= 0) return
    if (state.cooldownManual == true) {
        // Clean pressed on the robot (or similar): the motion is almost
        // certainly the person still there, e.g. emptying the drawer.
        logDebug "Cooldown after a cycle the app didn't start -- motion not remembered"
        return
    }
    if (!state.cooldownMotionStart) state.cooldownMotionStart = now()
    // Check once the cooldown is over (or once the visit is long enough to
    // count, if that is later) -- cooldownMotionCheck() re-arms itself if the
    // cooldown gets extended in the meantime.
    scheduleCooldownMotionCheck()
}

private void noteCooldownMotionInactive() {
    Long started = state.cooldownMotionStart as Long
    state.cooldownMotionStart = null
    int dur = ((now() - started) / 1000) as int
    if (!state.cooldownMotionFirstAt) state.cooldownMotionFirstAt = started
    int total = ((state.cooldownMotionTotalSec ?: 0) as int) + dur
    state.cooldownMotionTotalSec = total
    if (state.cooldownVisitAt) {
        state.cooldownVisitDurSec = total
        logInfo "More motion during the cooldown (${fmtSecs(dur)}, ${fmtSecs(total)} in all)"
    } else if (total >= cooldownVisitSetting()) {
        state.cooldownVisitAt = state.cooldownMotionFirstAt
        state.cooldownVisitDurSec = total
        logInfo "Motion during the cooldown lasted ${fmtSecs(dur)} (${fmtSecs(total)} in all) -- " +
                "counts as a visit, starting a sequence when the cooldown ends"
        addHistory("Cat visit during cooldown (${fmtSecs(total)}); will clean after it")
    } else {
        logInfo "Motion during the cooldown lasted ${fmtSecs(dur)} (${fmtSecs(total)} in all) -- " +
                "under ${cooldownVisitSetting()}s so far"
    }
    if (inCooldown()) {
        scheduleCooldownMotionCheck()
    } else {
        cooldownMotionCheck()
    }
}

private void scheduleCooldownMotionCheck() {
    long at = (state.cooldownUntil ?: now()) as long
    if (state.cooldownMotionStart) {
        int need = Math.max(0, cooldownVisitSetting() - ((state.cooldownMotionTotalSec ?: 0) as int))
        at = Math.max(at, (state.cooldownMotionStart as long) + need * 1000L)
    }
    int secs = Math.max(1, (((at - now()) / 1000) as int) + 1)
    scheduleTimer(secs, "cooldownMotionCheck")
}

private void clearCooldownMotion(String why) {
    if (why && state.cooldownVisitAt) {
        logInfo "Forgetting the cat visit seen during the cooldown -- ${why}"
    }
    state.cooldownMotionStart = null
    state.cooldownVisitAt = null
    state.cooldownVisitDurSec = null
    state.cooldownMotionTotalSec = null
    state.cooldownMotionFirstAt = null
    clearTimer("cooldownMotionCheck")
}

def cooldownMotionCheck() {
    clearTimer("cooldownMotionCheck")
    if (state.phase != "IDLE") {
        clearCooldownMotion(null)
        return
    }
    if (inCooldown()) {
        // Extended (e.g. the drum turned while CLEAN) -- look again later.
        if (state.cooldownMotionStart || state.cooldownVisitAt) scheduleCooldownMotionCheck()
        return
    }

    boolean visit = state.cooldownVisitAt != null
    Long started = state.cooldownMotionStart as Long
    if (!visit && started) {
        int sofar = (((now() - started) / 1000) as int) + ((state.cooldownMotionTotalSec ?: 0) as int)
        if (sofar >= cooldownVisitSetting()) {
            visit = true
            logInfo "Motion that began during the cooldown has lasted ${fmtSecs(sofar)} -- counts as a visit"
            addHistory("Cat visit during cooldown (${fmtSecs(sofar)} so far)")
        } else {
            // Still active but not long enough yet: check again when it would be.
            scheduleCooldownMotionCheck()
            return
        }
    }
    if (!visit) return

    if (faultActive() || !isEnabled() || !modeAllowed()) {
        logInfo "Cat visit during the cooldown not acted on -- " +
                (faultActive() ? "fault active" : !isEnabled() ? "${enableSwitch.displayName} is off" :
                 "mode ${location.mode} is not permitted")
        clearCooldownMotion(null)
        return
    }
    logInfo "Cooldown over -- starting a sequence for the cat visit seen during it"
    startSequence()
}

private int maxReassertsSetting() {
    return (maxReasserts ?: 3) as int
}

// 0 is a valid value (off), so no "?: default" fallback.
private int countdownMotionDelaySetting() {
    return settings.countdownMotionDelaySec != null ? (settings.countdownMotionDelaySec as int) : 20
}

// Runs once per rotation no matter how many near-simultaneous drum-contact
// events raced to schedule it -- runIn(..., [overwrite: true]) guarantees only
// one queued invocation of this job name exists at a time.
def confirmRotationDetected() {
    if (state.phase != "COUNTDOWN") {
        logDebug "Rotation confirm job fired but phase is already ${state.phase} -- ignoring"
        return
    }
    logInfo "Drum rotation detected -- confirming completion"
    if (state.deadlines?.countdownMotionCheck) {
        logInfo "Motion just before rotation was the drum, not a cat -- no reassert pulse"
        addHistory("Motion just before rotation ignored (drum)")
    }
    clearTimer("countdownMotionCheck")
    // This job runs 1s after the first contact opened.
    state.rotationStartedAt = now() - 1000L
    checkPulseResponse(state.rotationStartedAt)
    clearTimer("rotateTimeout")
    // The drum is moving now: the whole-sequence watchdog must not cut this
    // short. cycleTimeout covers CYCLING and faults on a real jam.
    clearTimer("watchdog")
    setPhase("CYCLING")
    scheduleTimer(cycleTimeoutLen(), "cycleTimeout")
}

// The drum rotated while the app was still in WAIT/PULSE/REASSERT: the robot
// cycled without the cat-sensor pulse landing (e.g. a command lost to a bad
// mesh) or someone ran it by hand. Adopt it as the cycle rather than leave the
// app waiting on a cycle that already happened.
def confirmUnexpectedRotation() {
    if (!(state.phase in ["WAIT", "PULSE", "REASSERT"])) return
    String was = phaseLabel(state.phase)
    logWarn "Drum rotated during ${was} -- robot cycled without the expected pulse; tracking it as the cycle"
    // Most likely Clean pressed on the robot: its cooldown is treated as manual.
    state.manualCycle = true
    addHistory("Drum rotated during ${was}; treating as the cycle")
    ["waitElapsed", "holdCapReached", "pulseDone", "reassertPulseDone",
     "rotateTimeout", "retryPulseDone"].each { clearTimer(it) }
    state.deferStarted = null
    state.deferredReason = null
    setCatSensor(false)
    state.rotationStartedAt = state.unexpectedOpenStart ?: now()
    // The drum is moving now: the whole-sequence watchdog must not cut this
    // short. cycleTimeout covers CYCLING and faults on a real jam.
    clearTimer("watchdog")
    setPhase("CYCLING")
    scheduleTimer(cycleTimeoutLen(), "cycleTimeout")
    // The drum may already be back home, in which case no further "closed"
    // event will arrive to start the home debounce.
    if (drumIsHome()) scheduleTimer(homeConfirmDelaySec(state.rotationStartedAt), "confirmHome")
}

def enableSwitchHandler(evt) {
    if (evt.value == "off" && state.phase != "IDLE") {
        logWarn "${enableSwitch.displayName} turned off during a ${state.phase} sequence -- aborting"
        addHistory("Disabled during ${phaseLabel(state.phase)}; sequence aborted")
        resetToIdle()
    }
    // Covers both directions -- label shows "disabled" the moment the switch
    // goes off, and clears it the moment it comes back on, not just on the
    // next phase change.
    updateLabel()
}

def batteryHandler(evt) {
    if (batteryMonitorEnabled == false) return
    evaluateBattery(evt.device, evt.value as int)
}

// Runs once on every save/boot, since subscribe() only catches battery
// reports from here on -- a sensor already low when the app starts wouldn't
// otherwise be noticed until its next periodic report.
private void checkBatteryLevels() {
    if (batteryMonitorEnabled == false) return
    drumContacts?.each { dev ->
        def battery = dev.currentValue("battery")
        if (battery != null) evaluateBattery(dev, battery as int)
    }
}

// Notifies once when a sensor first drops below threshold, and again if it
// later recovers and drops below a second time -- state.lowBatteryDevices
// tracks which sensors are currently in the "already notified" state.
private void evaluateBattery(dev, int percent) {
    def threshold = (batteryThreshold ?: 50) as int
    def low = state.lowBatteryDevices ?: [:]
    def dni = "${dev.id}"
    if (percent < threshold) {
        if (low[dni] == null) {
            logWarn "${dev.displayName} battery at ${percent}% -- below ${threshold}% threshold"
            addHistory("${dev.displayName} battery low (${percent}%)")
            sendNotif "Litter Robot: ${dev.displayName} battery at ${percent}% -- below " +
                      "${threshold}% threshold, consider replacing."
        }
        low[dni] = [name: dev.displayName, pct: percent]
    } else if (low.containsKey(dni)) {
        addHistory("${low[dni].name} battery recovered (${percent}%)")
        low.remove(dni)
    }
    state.lowBatteryDevices = low
}

// ============================================================================
//  Scheduled callbacks
// ============================================================================

def logsOff() {
    log.warn "${app.label}: debug logging disabled automatically after 30 minutes"
    app.updateSetting("logEnable", [value: "false", type: "bool"])
}

def waitElapsed() {
    if (state.phase != "WAIT") {
        logDebug "waitElapsed fired in phase ${state.phase} -- ignoring"
        return
    }
    if (motionSensor.currentValue("motion") == "active") {
        logDebug "waitElapsed fired but motion is active -- deferring"
        return
    }

    // Restrictions block the pulse, not the wait.
    def block = releaseBlockedReason()
    if (block) {
        if (quietHoursEnabled && quietHoursAction == "skip") {
            logInfo "Pulse blocked (${block}) and action is skip -- abandoning sequence"
            addHistory("Pulse skipped — ${block}")
            resetToIdle()
            return
        }
        if (state.deferStarted == null) state.deferStarted = now()
        def deferredFor = ((now() - state.deferStarted) / 60000) as int
        if (deferredFor >= ((deferCapMinutes ?: 600) as int)) {
            logWarn "Deferral cap of ${deferCapMinutes} min reached -- pulsing despite ${block}"
            addHistory("Deferral cap reached; forced pulse")
            if (notifyForcedRelease != false) {
                sendNotif "Litter Robot: cycling despite ${block} — deferred ${deferredFor} min."
            }
            beginPulse()
            return
        }
        state.deferredReason = "${block} (${deferredFor} min so far)"
        clearTimer("holdCapReached")   // do not count restriction time against the wait cap
        scheduleTimer(300, "waitElapsed")
        logInfo "Pulse deferred -- ${block}. Re-checking in 5 min."
        return
    }

    state.deferredReason = null
    state.deferStarted = null
    logInfo "Box quiet for ${waitMinutes} min -- starting pulse"
    beginPulse()
}

def holdCapReached() {
    if (state.phase != "WAIT") return
    logWarn "Maximum wait of ${maxHoldMinutes} min reached -- pulsing despite motion"
    addHistory("Max wait ${maxHoldMinutes}m reached; forced pulse")
    if (notifyForcedRelease != false) {
        sendNotif "Litter Robot: motion never settled in ${maxHoldMinutes} min. Pulsing anyway -- " +
                  "something may be triggering ${motionSensor.displayName} that is not a cat."
    }
    beginPulse()
}

def pulseDone() {
    if (state.phase != "PULSE") return
    release()
}

def reassertPulseDone() {
    if (state.phase != "REASSERT") return
    release()
}

def rotateTimeout() {
    if (state.phase != "COUNTDOWN") return

    state.attempts = (state.attempts ?: 0) + 1
    logWarn "Drum did not start moving within ${countdownSec()}s (attempt ${state.attempts})"
    addHistory("No rotation within ${countdownSec()}s (attempt ${state.attempts})")
    recordNoResponse()

    if (retryEnabled == false) {
        fault("Robot did not begin a cycle and retries are disabled")
        return
    }
    if (state.attempts >= ((maxAttempts ?: 3) as int)) {
        fault("Robot did not begin a cycle after ${state.attempts} release attempts -- " +
              "check the robot's light (drawer full, cat sensor fault, pinch) and run a cycle on it")
        return
    }

    if (motionSensor.currentValue("motion") == "active" && robotTimingMode != true) {
        logInfo "Retrying, but motion is active -- waiting for it to clear"
        enterWait()
    } else {
        logInfo "Retrying release (attempt ${state.attempts + 1})"
        state.pulseStarted = now()
        setCatSensor(true)
        scheduleTimer((retryPulseSec ?: 5) as int, "retryPulseDone")
    }
}

def retryPulseDone() {
    if (state.phase != "COUNTDOWN") return
    release()
}

def confirmHome() {
    if (state.phase != "CYCLING") return
    if (!drumIsHome()) {
        logDebug "confirmHome fired but the drum does not read home -- waiting"
        return
    }
    int wait = minRotationRemainingSec(state.rotationStartedAt)
    if (wait > 0) {
        logDebug "Drum reads home but has only been rotating ${rotationElapsedSec(state.rotationStartedAt)}s -- re-checking in ${wait}s"
        scheduleTimer(wait, "confirmHome")
        return
    }
    succeed()
}

// Same debounce idea as confirmHome(), for the fault-recovery path in
// contactHandler(). Re-checks both that a fault is still actually active (it
// could have been cleared some other way, e.g. the manual reset button, while
// this was pending) and that the drum still reads home before trusting it.
def confirmFaultRecoveryHome() {
    if (state.phase != "IDLE" || !faultActive()) return
    if (!drumIsHome()) {
        logDebug "confirmFaultRecoveryHome fired but the drum does not read home -- waiting"
        return
    }
    int wait = minRotationRemainingSec(state.faultRecoveryRotationAt)
    if (wait > 0) {
        scheduleTimer(wait, "confirmFaultRecoveryHome")
        return
    }
    faultRecoveryComplete()
}

def cycleTimeout() {
    if (state.phase != "CYCLING") return
    fault("Drum started rotating but never returned home -- check for a jam")
}

def watchdog() {
    if (state.phase == "IDLE") return
    // Belt and braces for a watchdog job queued before rotation was confirmed:
    // never abandon a rotation in progress.
    if (state.phase == "CYCLING") {
        logInfo "Watchdog fired during CYCLING -- ignored, the rotation timeout covers this phase"
        return
    }
    logWarn "Watchdog fired -- sequence stuck in ${state.phase} past its calculated time budget"
    addHistory("Watchdog reset from ${phaseLabel(state.phase)}")
    sendAlert("Litter Robot: cleanup sequence stalled in ${phaseLabel(state.phase)} and was reset automatically.",
              "Litter Robot: cleaning sequence reset",
              "Nothing to do right now -- the app reset itself and starts again on the next cat visit. " +
              "If these keep coming, check the light on the robot.")
    resetToIdle()
}

// ============================================================================
//  State transitions
// ============================================================================

private startSequence() {
    logInfo "Motion detected -- starting cleanup sequence"
    addHistory("Sequence started")

    state.sequenceStarted = now()
    state.attempts = 0
    state.reassertCount = 0
    state.releaseTimes = []
    state.openedContacts = []
    state.deferStarted = null
    state.deferredReason = null
    state.manualCycle = false
    clearCooldownMotion(null)

    armedDev()?.off()
    sequenceDev()?.on()
    dirtyDev()?.on()
    faultDev()?.off()

    // Cat sensor stays OFF here -- WAIT never asserts it, only PULSE/REASSERT do.
    boolean pulseNow = robotTimingMode == true && !releaseBlockedReason()
    scheduleTimer(preReleaseBudgetSec(pulseNow) + postReleaseBudgetSec(), "watchdog")
    if (pulseNow) {
        logInfo "Robot-timing mode -- pulsing the cat sensor right away"
        beginPulse()
    } else {
        enterWait()
    }
}

private enterWait() {
    setPhase("WAIT")

    clearTimer("waitElapsed")
    clearTimer("rotateTimeout")
    clearTimer("retryPulseDone")
    state.openedContacts = []

    // Hard cap on the wait phase, re-armed each time we enter it.
    scheduleTimer(((maxHoldMinutes ?: 45) as int) * 60, "holdCapReached")
    // Coming back here from a missed rotation means a whole new wait is
    // ahead, so the watchdog gets the full wait budget again.
    scheduleTimer(preReleaseBudgetSec(false) + postReleaseBudgetSec(), "watchdog")

    if (motionSensor.currentValue("motion") == "inactive") {
        scheduleTimer(((waitMinutes ?: 15) as int) * 60, "waitElapsed")
        logDebug "Waiting -- pulsing the cat sensor in ${waitMinutes ?: 15} min unless motion returns"
    } else {
        logDebug "Waiting -- motion active, wait timer starts when it clears"
    }
}

private beginPulse() {
    clearTimer("waitElapsed")
    clearTimer("holdCapReached")

    setPhase("PULSE")
    state.pulseStarted = now()
    setCatSensor(true)
    scheduleTimer((initialPulseSec ?: 60) as int, "pulseDone")
    logInfo "Pulsing cat sensor for ${initialPulseSec ?: 60}s"
}

private enterReassert() {
    setPhase("REASSERT")
    clearTimer("rotateTimeout")
    state.openedContacts = []
    state.pulseStarted = now()
    setCatSensor(true)
    scheduleTimer(reassertPulseLen(), "reassertPulseDone")
}

// Robot-timing mode pulses the same length every time; the normal flow keeps
// its separate (longer) reassert length.
private int reassertPulseLen() {
    return robotTimingMode == true ? ((initialPulseSec ?: 60) as int) : ((reassertPulseSec ?: 90) as int)
}

// Robot-timing mode only: motion while the sensor is already on pushes the
// pulse's end out by another full pulse length, but never past PULSE_CAP_SEC
// since it started -- holding the sensor continuously interferes with the robot.
private void extendPulse() {
    boolean initial = (state.phase == "PULSE")
    int baseSec = initial ? ((initialPulseSec ?: 60) as int) : reassertPulseLen()
    long capMs = ((state.pulseStarted ?: now()) as long) + (PULSE_CAP_SEC * 1000L)
    long untilMs = Math.min(now() + (baseSec * 1000L), capMs)
    int secs = Math.max(((untilMs - now()) / 1000) as int, 1)
    scheduleTimer(secs, initial ? "pulseDone" : "reassertPulseDone")
    logDebug "Motion during pulse -- pulse now ends in ${secs}s (cap ${PULSE_CAP_SEC}s from start)"
}

// ---- Calculated timers ------------------------------------------------------

private int robotWaitMinutes() {
    return (robotTimingMinutes ?: 15) as int
}

// Release -> rotation: the robot's own Clean Cycle Wait Time plus margin (the
// drum has been seen starting a few seconds after the wait, so it can't be exact).
private int countdownSec() {
    return robotWaitMinutes() * 60 + ROBOT_TIMING_MARGIN_SEC
}

// Rotation -> home, never shorter than the drum is required to take before it
// can be confirmed home (minimum rotation + debounce) plus margin.
private int cycleTimeoutLen() {
    int floor = minRotationSetting() + ((homeDebounceSec ?: 30) as int) + CYCLE_TIMEOUT_MARGIN_SEC
    return Math.max((cycleTimeoutSec ?: 300) as int, floor)
}

// Longest a sequence can legitimately sit before control first passes to the
// robot: the max wait (or a deferral, if quiet hours defer) plus a full pulse.
// pulseNow: robot-timing mode pulsing straight away. Robot-timing mode falls
// back to the normal WAIT flow in quiet hours / disallowed modes, so it is the
// path actually taken that counts, not the mode setting.
private int preReleaseBudgetSec(boolean pulseNow) {
    if (pulseNow) return PULSE_CAP_SEC
    int waitSec = ((maxHoldMinutes ?: 45) as int) * 60
    // waitElapsed() defers a blocked pulse (disallowed mode or quiet hours) for
    // up to deferCapMinutes, unless quiet hours are set to skip.
    boolean skip = quietHoursEnabled && quietHoursAction == "skip"
    if ((allowedModes || quietHoursEnabled) && !skip) {
        waitSec = Math.max(waitSec, ((deferCapMinutes ?: 600) as int) * 60)
    }
    return waitSec + PULSE_CAP_SEC
}

// Longest a sequence can legitimately take from a release to a confirmed home:
// the robot's countdown, a full rotation-to-home, plus slack.
private int postReleaseBudgetSec() {
    return countdownSec() + cycleTimeoutLen() + WATCHDOG_MARGIN_SEC
}

private String calculatedTimersText() {
    def lines = []
    lines << "<b>Release → rotation:</b> ${fmtSecs(countdownSec())} " +
             "(robot wait ${robotWaitMinutes()} min + ${ROBOT_TIMING_MARGIN_SEC / 60} min margin) — " +
             "a retry pulse is sent if the drum hasn't started by then"
    String cycleNote = cycleTimeoutLen() > ((cycleTimeoutSec ?: 300) as int) ?
        " (raised from your ${cycleTimeoutSec}s to fit minimum rotation + debounce)" : ""
    lines << "<b>Rotation → home limit:</b> ${fmtSecs(cycleTimeoutLen())}${cycleNote}"
    lines << "<b>Watchdog:</b> ${fmtSecs(preReleaseBudgetSec(robotTimingMode == true) + postReleaseBudgetSec())} from the " +
             "start of a sequence, then ${fmtSecs(postReleaseBudgetSec())} from each time the cat " +
             "sensor is released (a reassert or retry pulse restarts the robot's own timer, so the " +
             "watchdog restarts with it)"
    return lines.join("<br>")
}

// Called whenever a cat-sensor pulse legitimately ends and control passes back
// to the robot: the initial pulse, a no-rotation retry pulse, or a mid-countdown
// reassert pulse all funnel through here.
private release() {
    state.openedContacts = []
    notePulseEnded()
    setCatSensor(false)

    if (confirmCycle == false) {
        logInfo "Cat sensor released -- cycle confirmation disabled, returning to idle"
        addHistory("Released; confirmation disabled")
        state.cooldownUntil = now() + (((cooldownSec ?: 90) as int) * 1000)
        state.cooldownManual = false
        resetToIdleKeepingRemoteOff()
        return
    }

    setPhase("COUNTDOWN")
    scheduleTimer(countdownSec(), "rotateTimeout")
    // The robot's timer just restarted, so the sequence legitimately has a
    // whole countdown + cycle ahead of it again.
    scheduleTimer(postReleaseBudgetSec(), "watchdog")
    logInfo "Cat sensor released -- robot's timer running, watching for rotation"
}

private succeed() {
    Integer durSec = state.sequenceStarted ? (((now() - state.sequenceStarted) / 1000) as int) : null
    def dur = durSec != null ? fmtSecs(durSec) : "unknown"
    logInfo "Cycle confirmed complete (sequence took ${dur})"
    addHistory("Cycle confirmed complete after ${dur}")

    state.lastSuccess = now()
    state.lastCycleDurationSec = durSec
    if (durSec != null) {
        state.cycleDurations = ((state.cycleDurations ?: []) + [durSec]).takeRight(CYCLE_HISTORY_MAX)
    }
    state.attempts = 0
    state.cooldownUntil = now() + (((cooldownSec ?: 90) as int) * 1000)
    state.cooldownManual = (state.manualCycle == true)
    state.manualCycle = null
    state.lastFault = null
    state.lastFaultReason = null

    faultDev()?.off()
    if (notifySuccess) sendNotif "Litter Robot: cycle confirmed complete."

    resetToIdle()
}

private fault(String reason) {
    logWarn "FAULT: ${reason}"
    addHistory("<b>FAULT</b> — ${reason}")

    state.lastFault = now()
    state.lastFaultReason = reason
    // Seed from whichever contacts are already open at the moment of the fault --
    // the common case (e.g. "started rotating but never returned home") faults
    // with the drum already mid-rotation, so no further "open" event will ever
    // fire for those contacts. Without this, a fault that started this way could
    // never be detected as recovered, since faultRecoveryRotationStarted() would
    // wait forever for an "open" event that already happened before the fault.
    // Only when the fault happened mid-rotation: a contact that is merely left
    // open from an earlier cycle (Drum Position 2 often ends a cycle reading
    // open) would otherwise count as a rotation already under way, and the
    // next stray "closed" could clear the fault without any manual cycle.
    if (state.phase == "CYCLING") {
        state.faultRecoveryContacts = drumContacts.findAll {
            it.currentValue("contact") == "open"
        }.collect { it.id as String }
        state.faultRecoveryRotationAt = state.faultRecoveryContacts ?
            (state.rotationStartedAt ?: now()) : null
    } else {
        state.faultRecoveryContacts = []
        state.faultRecoveryRotationAt = null
    }
    faultDev()?.on()
    sendAlert("Litter Robot: FAULT -- ${reason}",
              "Litter Robot: FAULT -- needs attention",
              tempFaultAdviceText())

    // Clear timers and restore control, but leave the fault indicator set so the
    // status page and app label show that something needs attention.
    unscheduleAll()
    setPhase("IDLE")
    sequenceDev()?.off()
    dirtyDev()?.off()
    armedDev()?.on()
    setCatSensor(false)
    state.attempts = 0
    state.deferredReason = null
    state.cooldownUntil = now() + (((cooldownSec ?: 90) as int) * 1000)
    state.cooldownManual = false
    clearCooldownMotion(null)
    updateLabel()
}

private resetToIdle() {
    unscheduleAll()
    setPhase("IDLE")
    state.attempts = 0
    state.deferStarted = null
    state.deferredReason = null
    applyIdleOutputs()
    updateLabel()
}

// Same as resetToIdle but does not re-issue an off() to the cat sensor, used on the
// confirmation-disabled path where we have just released it deliberately.
private resetToIdleKeepingRemoteOff() {
    unscheduleAll()
    setPhase("IDLE")
    state.attempts = 0
    state.deferStarted = null
    state.deferredReason = null
    armedDev()?.on()
    sequenceDev()?.off()
    dirtyDev()?.off()
    updateLabel()
}

// Every cat-sensor command goes through here so it can be verified -- the
// switch is read back shortly after and resent if it didn't take. A lost on()
// means the robot was never triggered; a lost off() leaves the sensor asserted,
// which interferes with the robot.
private void setCatSensor(boolean on) {
    state.catSensorWant = on ? "on" : "off"
    state.catSensorRetries = 0
    if (on) catSensorRemote.on() else catSensorRemote.off()
    scheduleTimer(CAT_VERIFY_DELAY_SEC, "verifyCatSensor")
}

def verifyCatSensor() {
    String want = state.catSensorWant
    if (!want) return
    String actual = catSensorRemote.currentValue("switch")
    if (actual == want) {
        if (state.catSensorRetries) logInfo "${catSensorRemote.displayName} confirmed ${want} after ${state.catSensorRetries} resend(s)"
        state.catSensorRetries = 0
        state.catSensorStuckNotified = false
        return
    }

    int tries = ((state.catSensorRetries ?: 0) as int) + 1
    state.catSensorRetries = tries

    if (want == "on") {
        if (tries <= CAT_VERIFY_MAX_RETRIES) {
            logWarn "${catSensorRemote.displayName} still reads ${actual} after on() -- resending (${tries}/${CAT_VERIFY_MAX_RETRIES})"
            catSensorRemote.on()
            scheduleTimer(CAT_VERIFY_DELAY_SEC, "verifyCatSensor")
        } else if (state.phase in ["PULSE", "REASSERT", "COUNTDOWN"]) {
            state.catSensorWant = null
            fault("Cat sensor ${catSensorRemote.displayName} did not turn on after ${tries} attempts " +
                  "-- the robot was never triggered, check the device/mesh")
        } else {
            state.catSensorWant = null
            logWarn "${catSensorRemote.displayName} never confirmed on"
        }
        return
    }

    // want == "off": a sensor stuck on is worse than a failed pulse, so keep trying.
    logWarn "${catSensorRemote.displayName} still reads ${actual} after off() -- resending (attempt ${tries})"
    catSensorRemote.off()
    if (tries > CAT_VERIFY_MAX_RETRIES && !state.catSensorStuckNotified) {
        state.catSensorStuckNotified = true
        sendAlert("Litter Robot: ${catSensorRemote.displayName} did not turn off after ${tries} attempts " +
                  "-- it may be stuck ON. Still retrying.",
                  "Litter Robot: cat sensor stuck on",
                  "The robot may not clean on its own while this lasts. If the box looks dirty, press the " +
                  "Cycle button on the robot.")
    }
    scheduleTimer(tries > CAT_VERIFY_MAX_RETRIES ? CAT_OFF_RETRY_SEC : CAT_VERIFY_DELAY_SEC, "verifyCatSensor")
}

private applyIdleOutputs() {
    armedDev()?.on()
    sequenceDev()?.off()
    dirtyDev()?.off()
    setCatSensor(false)
    updateStatusLight()
}

private setPhase(String p) {
    if (state.phase != p) {
        logInfo "Phase ${state.phase} -> ${p}"
        addHistory("${phaseLabel(state.phase)} &rarr; ${phaseLabel(p)}")
        state.phase = p
        updateLabel()
    }
    // Outside the change check: a fault clearing or being raised without a phase
    // change (e.g. the manual reset button) still needs to be reflected.
    updateStatusLight()
}

// The configured color for one step (a state.phase value, or "FAULT"), falling
// back to that step's default when the setting is unset or not a known color --
// a code-only paste leaves new settings null until their page is saved. Returns
// "off" when the step is set to turn the light off (never for the fault).
private String stepColor(String stepKey) {
    def step = LIGHT_STEPS.find { it.key == stepKey } ?: LIGHT_STEPS[0]
    String c = settings[step.setting] ?: step.dflt
    if (c == "off") return step.key == "FAULT" ? step.dflt : "off"
    return STATUS_COLORS.containsKey(c) ? c : step.dflt
}

// Shows the configured color for the current step (see LIGHT_STEPS for the
// defaults). An unresolved fault overrides every step with the fault color
// (steady -- it used to blink, see 2.12.2).
private void updateStatusLight() {
    if (!statusLight) return

    if (faultActive()) {
        // The light must never go dark while faulted.
        clearTimer("statusLightOff")
        try {
            statusLight.on()
            statusLight.setColor(STATUS_COLORS[stepColor("FAULT")] + [level: (statusLightLevel ?: 100) as int])
        } catch (e) {
            logWarn "Could not set status light (${statusLight.displayName}) to the fault color: ${e.message}"
        }
        return
    }

    // Anything that is not a sequence phase counts as idle, as before.
    boolean idle = !(state.phase in ["WAIT", "PULSE", "REASSERT", "COUNTDOWN", "CYCLING"])
    String color = stepColor(idle ? "IDLE" : state.phase)

    // The reset-notify boost (see performManualReset()/faultRecoveryComplete())
    // only ever applies to the idle step it was set for -- any other step
    // means the phase has since moved on, so the boost is stale and
    // clears here rather than carrying over into a later idle period.
    if (!idle) state.statusLightBoosted = false
    Integer configuredLevel = (statusLightLevel ?: 100) as int
    Integer level = (idle && state.statusLightBoosted) ?
        Math.max(configuredLevel, RESET_NOTIFY_LEVEL) : configuredLevel

    try {
        if (color == "off") {
            statusLight.off()
        } else {
            statusLight.on()
            statusLight.setColor(STATUS_COLORS[color] + [level: level])
        }
    } catch (e) {
        logWarn "Could not set status light (${statusLight.displayName}) to ${color}: ${e.message}"
    }

    // Auto-off only ever applies to the idle step -- any other step means
    // there's a pending sequence, active fault, or countdown, so cancel it there.
    def offMin = (statusLightAutoOffMinutes ?: 0) as int
    if (idle && color != "off" && offMin > 0) {
        scheduleTimer(offMin * 60, "statusLightOff")
    } else {
        clearTimer("statusLightOff")
    }
}

// Scheduled callback -- turns the light off after the configured idle delay.
// The next updateStatusLight() call (any phase change or fault) turns it back
// on with the correct color, since statusLight.on() runs unconditionally there.
// Also clears the reset-notify boost -- once the light has gone dark on its
// own, the next time it comes back on should be at the normal configured
// brightness, not still boosted from a reset that happened minutes earlier.
def statusLightOff() {
    statusLight?.off()
    state.statusLightBoosted = false
}

// Left over from the fault blink (removed in 2.12.2): a blink job scheduled by
// the old code can still fire once after the new code is pasted, before Done.
def faultBlinkTick() {
    updateStatusLight()
}

private unscheduleAll() {
    ["waitElapsed", "holdCapReached", "pulseDone", "rotateTimeout", "retryPulseDone",
     "reassertPulseDone", "confirmRotationDetected", "confirmUnexpectedRotation", "confirmHome", "confirmFaultRecoveryHome",
     "cycleTimeout", "watchdog", "statusLightOff", "countdownMotionCheck",
     "cooldownMotionCheck"].each { clearTimer(it) }
}

// ============================================================================
//  Timer bookkeeping (drives the "next event" status line)
// ============================================================================

// runIn()/unschedule() wrappers that also remember each deadline as an absolute
// epoch, since Hubitat has no general API to ask "how long until job X fires."
private void scheduleTimer(int seconds, String handler) {
    runIn(seconds, handler, [overwrite: true])
    if (state.deadlines == null) state.deadlines = [:]
    state.deadlines[handler] = now() + (seconds * 1000L)
}

private void clearTimer(String handler) {
    unschedule(handler)
    state.deadlines?.remove(handler)
}

// ============================================================================
//  Cat sensor response check
// ============================================================================

// The switch's own reports, so pulse timing reflects what the device actually
// did rather than what was asked of it. Also catches anything else (another
// app, a dashboard, a button) turning the cat sensor on behind this app's back.
def catSensorHandler(evt) {
    if (evt.value == "on") {
        state.catOnAt = now()
        if (state.catSensorWant != "on") {
            logWarn "${catSensorRemote.displayName} turned on but this app did not ask for it " +
                    "(phase ${state.phase}) -- something else is controlling it"
            addHistory("Cat sensor turned on outside the app")
        }
    } else if (evt.value == "off") {
        state.catOffAt = now()
    }
}

// Called as a pulse ends (initial, reassert or retry): records how long the
// switch really reported on, and the release time the response check uses.
private void notePulseEnded() {
    Long started = state.pulseStarted as Long
    Long onAt = state.catOnAt as Long
    if (started && onAt && onAt >= started - 2000L) {
        int held = ((now() - onAt) / 1000) as int
        state.lastPulseHeldSec = held
        if (held < MIN_EFFECTIVE_PULSE_SEC) {
            logWarn "${catSensorRemote.displayName} was only on for ${held}s of the pulse -- " +
                    "it reported on late, the robot may not have noticed"
            addHistory("Cat sensor pulse only ${held}s effective")
        }
    } else if (started) {
        state.lastPulseHeldSec = null
        logWarn "${catSensorRemote.displayName} never reported on during this pulse -- " +
                "the robot was probably not triggered"
        addHistory("Cat sensor never reported on during a pulse")
    }
    state.releaseTimes = ((state.releaseTimes ?: []) + [now()]).takeRight(60)
}

// When the drum starts, work out which release the robot was counting from.
// It restarts its own wait every time the cat sensor clears, so it should
// start one robot wait after the LAST release.
private void checkPulseResponse(Long rotationAt) {
    List rel = (state.releaseTimes ?: []) as List
    if (!rel || !rotationAt) return
    int expected = robotWaitMinutes() * 60
    def fits = { Long r ->
        int d = ((rotationAt - r) / 1000) as int
        d >= expected - RESPONSE_EARLY_SEC && d <= expected + RESPONSE_LATE_SEC
    }
    Long last = rel[-1] as Long
    int sinceLast = ((rotationAt - last) / 1000) as int
    String result
    String text
    if (fits(last)) {
        result = "ok"
        text = "robot registered the last pulse -- drum started ${fmtSecs(sinceLast)} after it" +
               (state.lastPulseHeldSec != null ? " (switch on ${state.lastPulseHeldSec}s)" : "")
    } else {
        Long matched = rel.reverse().find { fits(it as Long) } as Long
        if (matched) {
            result = "missed"
            text = "robot did NOT register the pulse released at ${fmt(last)} -- the drum started " +
                   "${fmtSecs(((rotationAt - matched) / 1000) as int)} after an earlier one (${fmt(matched)})"
        } else if (sinceLast < expected - RESPONSE_EARLY_SEC) {
            result = "other"
            text = "drum started ${fmtSecs(sinceLast)} after the last pulse, sooner than the robot's " +
                   "${robotWaitMinutes()} min wait -- check the Clean Cycle Wait Time setting matches the robot"
        } else {
            result = "other"
            text = "drum started ${fmtSecs(sinceLast)} after the last pulse, later than the robot's " +
                   "${robotWaitMinutes()} min wait -- a cat in the box holds the robot off; if this keeps " +
                   "happening, check the Clean Cycle Wait Time setting"
        }
    }

    def stats = (state.pulseStats ?: [ok: 0, missed: 0, other: 0]) as Map
    stats[result] = ((stats[result] ?: 0) as int) + 1
    state.pulseStats = stats
    state.pulseCheckResult = result
    state.pulseCheckText = text
    state.pulseCheckAt = now()

    if (result == "ok") {
        logInfo "Cat sensor check: ${text}"
        state.pulseMissStreak = 0
    } else {
        logWarn "Cat sensor check: ${text}"
        addHistory("Cat sensor check: ${result}")
        if (result == "missed") {
            state.pulseMissStreak = ((state.pulseMissStreak ?: 0) as int) + 1
            if (state.pulseMissStreak == 2) {
                sendAlert("Litter Robot: the robot ignored the cat sensor pulse twice in a row -- " +
                          "check ${catSensorRemote.displayName} and its wiring to the robot.",
                          "Litter Robot: robot not responding",
                          tempFaultAdviceText())
            }
        }
    }
}

// The drum never moved after a release (rotateTimeout). checkPulseResponse()
// only runs when the drum starts, so without this a robot that ignores every
// pulse left the last ✓ on the Status page (2026-12-20: drawer full, 3 pulses
// ignored, page still read "registered ... 0 missed"). Not counted toward the
// 2-misses notification: the fault after the last attempt already notifies,
// and the cause is usually the robot (drawer full, cat in the box), not the
// cat sensor wiring that notification points at.
private void recordNoResponse() {
    List rel = (state.releaseTimes ?: []) as List
    Long last = rel ? rel[-1] as Long : null
    def stats = (state.pulseStats ?: [ok: 0, missed: 0, other: 0]) as Map
    stats.none = ((stats.none ?: 0) as int) + 1
    state.pulseStats = stats
    state.pulseCheckResult = "none"
    state.pulseCheckText = "robot did not respond to the pulse" +
        (last ? " released at ${fmt(last)}" : "") +
        " -- no rotation within ${fmtSecs(countdownSec())} (drawer full, cat in the box, or the pulse was not registered)"
    state.pulseCheckAt = now()
    addHistory("Cat sensor check: no response")
}

private String pulseResponseText() {
    if (!state.pulseCheckAt) return null
    def st = (state.pulseStats ?: [:]) as Map
    String mark = state.pulseCheckResult == "ok" ? "&#10003;" :
                  state.pulseCheckResult in ["missed", "none"] ? "<b style='color:#c00'>&#10007;</b>" : "<b>?</b>"
    return "<b>Cat sensor check:</b> ${mark} ${state.pulseCheckText} (${fmt(state.pulseCheckAt as Long)})" +
           "<br>&nbsp;&nbsp;<small>${st.ok ?: 0} registered · ${st.missed ?: 0} missed · " +
           "${st.none ?: 0} no response · ${st.other ?: 0} unclear</small>"
}

// ============================================================================
//  Contact logic
// ============================================================================

private void noteContactOpened(String devId) {
    if (state.openedContacts == null) state.openedContacts = []
    if (!state.openedContacts.contains(devId)) {
        state.openedContacts = state.openedContacts + [devId]
    }
}

private boolean rotationStarted() {
    if ((rotationDetect ?: "any") == "all") {
        return (state.openedContacts?.size() ?: 0) >= drumContacts.size()
    }
    return (state.openedContacts?.size() ?: 0) >= 1
}

// Separate tracking from openedContacts above -- that one belongs to the normal
// COUNTDOWN->CYCLING sequence and gets cleared by startSequence(). This is its
// own list so a fault-recovery cycle can't collide with (or get wiped by) a
// normal sequence's bookkeeping, and vice versa.
private void noteFaultRecoveryContactOpened(String devId) {
    if (state.faultRecoveryContacts == null) state.faultRecoveryContacts = []
    if (!state.faultRecoveryContacts) state.faultRecoveryRotationAt = now()
    if (!state.faultRecoveryContacts.contains(devId)) {
        state.faultRecoveryContacts = state.faultRecoveryContacts + [devId]
    }
}

private boolean faultRecoveryRotationStarted() {
    if ((rotationDetect ?: "any") == "all") {
        return (state.faultRecoveryContacts?.size() ?: 0) >= drumContacts.size()
    }
    return (state.faultRecoveryContacts?.size() ?: 0) >= 1
}

// Minimum rotation time setting. 0 is a valid value (off), so it can't use the
// usual "?: default" fallback, which would treat 0 as unset.
private int minRotationSetting() {
    return settings.minRotationSec != null ? (settings.minRotationSec as int) : 100
}

private int rotationElapsedSec(Long startedAt) {
    return startedAt ? (((now() - startedAt) / 1000) as int) : 0
}

// Seconds until the minimum rotation time has passed (0 once it has, or when
// the start time is unknown -- then only the debounce applies, as before).
private int minRotationRemainingSec(Long startedAt) {
    if (!startedAt) return 0
    return Math.max(0, minRotationSetting() - rotationElapsedSec(startedAt))
}

// How long to wait before checking that the drum is really home: the home
// debounce, stretched so the check can't land before the minimum rotation time.
private int homeConfirmDelaySec(Long startedAt) {
    return Math.max((homeDebounceSec ?: 30) as int, minRotationRemainingSec(startedAt))
}

private boolean drumIsHome() {
    if ((homeDetect ?: "all") == "any") {
        return drumContacts.any { it.currentValue("contact") == "closed" }
    }
    return drumContacts.every { it.currentValue("contact") == "closed" }
}

// ============================================================================
//  Restrictions
// ============================================================================

private boolean modeAllowed() {
    return !allowedModes || allowedModes.contains(location.mode)
}

private boolean inQuietHours() {
    if (!quietHoursEnabled || !quietStart || !quietEnd) return false
    return timeOfDayIsBetween(toDateTime(quietStart), toDateTime(quietEnd),
                              new Date(), location.timeZone)
}

// Returns a human-readable reason the release is blocked, or null if it may proceed.
private String releaseBlockedReason() {
    if (!modeAllowed()) return "mode is ${location.mode}"
    if (inQuietHours())  return "quiet hours"
    return null
}

// ============================================================================
//  Helpers
// ============================================================================

private boolean isEnabled() {
    return enableSwitch.currentValue("switch") == "on"
}

private boolean inCooldown() {
    return state.cooldownUntil != null && now() < state.cooldownUntil
}

private void addHistory(String entry) {
    if (state.history == null) state.history = []
    state.history = ([[t: now(), e: entry]] + state.history).take(HISTORY_MAX)
}

// NOTE: deliberately not named notify() -- java.lang.Object.notify() already exists
// and Groovy's dynamic dispatch can resolve to it in unexpected ways.
private void sendNotif(String msg) {
    notifiers?.each { it.deviceNotification(msg) }
}

// Errors and faults: the normal notifiers get msg exactly as before; the
// temporary contact (while its dates are active) also gets it -- as an email
// with subject and a fuller body when its device can (2.13.1).
private void sendAlert(String msg, String subject, String advice) {
    sendNotif(msg)
    if (tempContactActive()) {
        sendTemp(subject, msg, advice)
        logInfo "Also sent to the temporary contact: ${subject}"
    }
}

// Only the temporary contact gets this -- it tells them the fault they were
// sent is handled, so they don't go check the robot for nothing.
private void notifyTempFaultCleared(String how) {
    if (!tempContactActive()) return
    // Sent just before the fault state is cleared, so name the box state here.
    sendTemp("Litter Robot: fault cleared", "Litter Robot: fault cleared -- ${how}. Back to normal.",
             "Nothing to do -- the box is cleaned automatically again.", phaseLabel("IDLE"))
}

private void sendTempTest() {
    if (tempUseSitterEmail) applySitterEmail()
    if (!tempDevices()) return
    sendTemp("Litter Robot: test message",
             "Litter Robot: test message. This device gets litter box errors and faults " +
             "(${tempContactStatus()}).",
             "Nothing to do -- this only checks that messages reach you.")
    logInfo "Test message sent to the temporary contact"
    addHistory("Test message sent to the temporary contact")
}

// A device with sendEmail(message, subject) (Hubitat's Email Notification
// driver) gets the email; any other device gets the short text as before.
private void sendTemp(String subject, String msg, String advice, String boxState = null) {
    String body = buildTempEmailBody(msg, advice, boxState)
    subject = tempSubject(subject)
    tempDevices().each { dev ->
        try {
            if (dev.hasCommand("sendEmail")) {
                dev.sendEmail(body, subject)
            } else {
                dev.deviceNotification(msg)
            }
        } catch (e) {
            logWarn "Could not send to the temporary contact ${dev.displayName}: ${e.message}"
        }
    }
}

// Subjects are written "Litter Robot: ..."; swap in the configured start.
private String tempSubject(String subject) {
    String prefix = (tempSubjectPrefix ?: "").trim() ?: DEFAULT_TEMP_SUBJECT_PREFIX
    String std = "Litter Robot: "
    return subject.startsWith(std) ? "${prefix}: ${subject.substring(std.length())}" : subject
}

private String tempFaultAdviceText() {
    String t = (tempFaultAdvice ?: "").trim()
    return t ?: DEFAULT_TEMP_FAULT_ADVICE
}

private String tempEmailPreview() {
    String msg = "Litter Robot: FAULT -- Robot did not begin a cycle and retries are disabled -- " +
                 "check the robot's light (drawer full, cat sensor fault, pinch) and run a cycle on it"
    return "Subject: " + tempSubject("Litter Robot: FAULT -- needs attention") + "\n\n" +
           buildTempEmailBody(msg, tempFaultAdviceText(), "FAULT")
}

private String htmlEscape(String t) {
    return (t ?: "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

private String buildTempEmailBody(String msg, String advice, String boxState) {
    String end = tempDay(tempNotifyEnd)
    List lines = [
        msg.replaceFirst(/^Litter Robot: /, ""),
        "",
        "What to do: ${advice}",
        "",
        "Time: ${fmt(now())}",
        "Litter box: ${boxState ?: (faultActive() ? 'FAULT' : phaseLabel(state.phase))}",
        "",
    ]
    String note = (tempEmailNote ?: "").trim()
    if (note) lines += [note, ""]
    lines += [
        "Sent by the Litter Robot Cleanup Manager on the Hubitat hub" +
            (end ? " -- you get these until ${fmtDay(end)}." : "."),
    ]
    return lines.join("\n")
}

// ---- Temporary contact devices -------------------------------------------

// Everything the temporary contact is sent to: devices picked by hand plus the
// app-managed sitter email device when that option is on (2.15.0).
private List tempDevices() {
    List devs = (tempNotifiers ?: []) as List
    // The sitter device counts only once it has an address -- without one
    // (not set yet, or cleared) a send would just fail.
    def sitter = state.sitterEmailApplied ? sitterEmailDev() : null
    if (sitter && !devs.any { it.id == sitter.id }) devs = devs + [sitter]
    return devs
}

private sitterEmailDev() {
    return tempUseSitterEmail ? getChildDevice(dniFor("sitter-email")) : null
}

// Child device on Hubitat's built-in Email Notification driver. The user fills
// in its mail server settings once (the app can't read them from another
// device); the app only ever writes the To address (smtpToEmails).
private void createSitterEmailDev() {
    String dni = dniFor("sitter-email")
    if (getChildDevice(dni)) return
    try {
        addChildDevice("hubitat", "Email Notification driver", dni,
            [name: "Email Notification driver", label: SITTER_EMAIL_LABEL, isComponent: false])
        logInfo "Created child device '${SITTER_EMAIL_LABEL}'"
        addHistory("Created child device ${SITTER_EMAIL_LABEL}")
        state.sitterEmailError = null
        state.sitterEmailApplied = null
    } catch (e) {
        state.sitterEmailError = "could not create the device: ${e.message}"
        logWarn "Could not create '${SITTER_EMAIL_LABEL}': ${e.message}. Create an Email Notification " +
                "device by hand and pick it above instead."
    }
}

private String cleanSitterAddress() {
    return ((tempEmailTo ?: "") as String).split(",")*.trim().findAll { it }.join(",")
}

// null when fine (or empty), otherwise what's wrong with the typed address.
private String sitterAddressProblem() {
    String to = cleanSitterAddress()
    if (!to) return null
    List bad = to.split(",").findAll { !(it ==~ /[^@\s]+@[^@\s]+\.[^@\s]+/) }
    return bad ? "doesn't look like an email address: ${bad.join(', ')}" : null
}

// Writes the To address into the sitter email device. Parent apps can call
// any method on their own child devices, including updateSetting(); updated()
// makes the driver pick it up (it reports lastStatus "Configured").
private void applySitterEmail() {
    def dev = sitterEmailDev()
    String to = cleanSitterAddress()
    if (!dev || !to || sitterAddressProblem()) return
    // Only on a change: updated() resets the driver's lastStatus to
    // "Configured", which would hide the last send result on every Done.
    if (state.sitterEmailApplied == to) return
    try {
        dev.updateSetting("smtpToEmails", [type: "text", value: to])
        try { dev.updated() } catch (e) { logDebug "Sitter email updated() not callable: ${e.message}" }
        state.sitterEmailApplied = to
        state.sitterEmailAppliedAt = now()
        state.sitterEmailClearedAt = null
        state.sitterEmailError = null
        logInfo "Sitter email address set on ${dev.displayName}"
    } catch (e) {
        state.sitterEmailError = "could not set the address on the device: ${e.message}"
        logWarn "Could not set the sitter email address on ${dev.displayName}: ${e.message}"
    }
}

// The address is written into the device's settings, so it stays there until
// something removes it: the button, or the day after the Until date.
private boolean sitterAutoClearDue() {
    if (tempAutoClear == false) return false
    String end = tempDay(tempNotifyEnd)
    if (!end || todayDay() <= end) return false
    return state.sitterEmailApplied || cleanSitterAddress()
}

// Daily at 00:05 (scheduled in initialize()).
def sitterAutoClearCheck() {
    if (sitterAutoClearDue()) clearSitter("Until date (${fmtDay(tempDay(tempNotifyEnd))}) has passed", false)
}

// Removes the sitter's address from the app-managed email device and from the
// app; with clearDates also the From/Until dates. Mail server settings on the
// device are kept for the next sitter.
private void clearSitter(String why, boolean clearDates) {
    def dev = getChildDevice(dniFor("sitter-email"))
    String deviceNote = ""
    if (dev) {
        try {
            dev.removeSetting("smtpToEmails")
        } catch (e) {
            try {
                dev.updateSetting("smtpToEmails", [type: "text", value: ""])
            } catch (e2) {
                deviceNote = " -- could not clear the device's To address (${e2.message}); clear it on the device"
            }
        }
    }
    app.removeSetting("tempEmailTo")
    if (clearDates) {
        app.removeSetting("tempNotifyStart")
        app.removeSetting("tempNotifyEnd")
    }
    state.sitterEmailApplied = null
    state.sitterEmailClearedAt = now()
    state.sitterEmailClearedWhy = why + deviceNote
    logInfo "Sitter cleared: ${why}${deviceNote}"
    addHistory("Sitter address cleared (${why})")
    if (deviceNote) sendNotif "Litter Robot: sitter address not removed from ${dev.displayName}${deviceNote}."
}

private String sitterEmailSetupText() {
    def dev = sitterEmailDev()
    List lines = []
    if (state.sitterEmailError) lines << "${CHECK_BAD} ${htmlEscape(state.sitterEmailError as String)}"
    if (!dev) {
        lines << "Step 1: press the button below to create <b>${SITTER_EMAIL_LABEL}</b>."
        return "<small>" + lines.join("<br>") + "</small>"
    }
    String link = "<a href='/device/edit/${dev.id}' target='_blank'>${dev.displayName}</a>"
    String st = dev.currentValue("lastStatus") as String
    if (!st) {
        lines << "${CHECK_WARN} Step 2 (once): open ${link} and fill in the mail server settings -- the " +
                 "same as your working email device (provider Custom SMTP, host, port 465, SSL/TLS, " +
                 "username, password, From address). Leave the To address: the app sets it. Save Preferences."
    } else {
        lines << "Device: ${link} (mail server settings live there)."
    }
    String to = cleanSitterAddress()
    if (!to && state.sitterEmailClearedAt) {
        lines << "${CHECK_OK} No sitter address on the device -- cleared " +
                 "${fmt(state.sitterEmailClearedAt as Long)} (${htmlEscape(state.sitterEmailClearedWhy as String)}). " +
                 "Type a new address below for the next sitter."
    } else if (!to) {
        lines << "${CHECK_WARN} Step 3: type the sitter's address below and press Done (or the test button)."
    } else if (state.sitterEmailApplied == to) {
        lines << "${CHECK_OK} Address set on the device: ${htmlEscape(to)} " +
                 "(${fmt(state.sitterEmailAppliedAt as Long)})"
    } else {
        lines << "${CHECK_WARN} ${htmlEscape(to)} is applied to the device when you press Done or the test button."
    }
    return "<small>" + lines.join("<br>") + "</small>"
}

// Checks for the temporary contact section (2.13.3). The app can't read a
// device's settings (address, password, port), so for an email device the
// real test is its lastStatus attribute: "Configured" after Save, "Sent"
// after a good send, "Error sending email ..." after a failed one.
private String tempContactCheckText() {
    List lines = []
    tempDevices().each { dev ->
        lines << "${dev.displayName}: ${tempDeviceCheck(dev)}"
    }
    String start = tempDay(tempNotifyStart)
    String end = tempDay(tempNotifyEnd)
    if (start && end && end < start) {
        lines << "${CHECK_BAD} Until (${fmtDay(end)}) is before From (${fmtDay(start)}) -- never active"
    } else if (end && todayDay() > end) {
        lines << "${CHECK_WARN} Until (${fmtDay(end)}) has passed -- not active"
    } else if (tempDevices() && !end) {
        lines << "${CHECK_WARN} No Until date -- not active"
    } else if (!tempDevices() && (start || end)) {
        lines << "${CHECK_WARN} Dates set but no device picked"
    }
    return "<small>" + lines.join("<br>") + "</small>"
}

private String tempDeviceCheck(dev) {
    boolean disabled = false
    try { disabled = dev.isDisabled() } catch (e) { }
    if (disabled) return "${CHECK_BAD} device is disabled -- it won't send anything"
    if (!dev.hasCommand("sendEmail")) {
        return "${CHECK_OK} notification device -- gets the short text (no email check possible)"
    }
    String st = dev.currentValue("lastStatus") as String
    def ev = null
    try { ev = dev.currentState("lastStatus") } catch (e) { }
    String when = ev?.date ? " (${fmt(ev.date.time as Long)})" : ""
    if (!st) return "${CHECK_WARN} email device has not been set up or used yet -- open it, fill in the " +
                    "settings, Save, then press the test button below"
    if (st.startsWith("Error")) return "${CHECK_BAD} last email FAILED${when}: ${st}"
    if (st == "Sent") return "${CHECK_OK} last email sent OK${when}"
    if (st == "Configured") return "${CHECK_WARN} settings saved${when} but no email sent since -- " +
                                   "press the test button below"
    return "${CHECK_WARN} last status: ${st}${when}"
}

// An email to the temporary contact failed (test or real alert): tell the
// owner on the normal notifiers, since the sitter is not getting alerts.
def tempStatusHandler(evt) {
    String v = evt.value as String
    if (!v?.startsWith("Error")) return
    logWarn "Email to the temporary contact failed (${evt.device.displayName}): ${v}"
    addHistory("Temporary contact email failed")
    sendNotif "Litter Robot: email to the temporary contact (${evt.device.displayName}) failed -- ${v}"
}

// Hubitat "date" inputs come back as yyyy-MM-dd (some versions add a time
// part); only the day matters. Same-format strings compare correctly.
private String tempDay(def v) {
    return v ? v.toString().take(10) : null
}

private String todayDay() {
    return new Date().format("yyyy-MM-dd", location.timeZone)
}

private boolean tempContactActive() {
    if (!tempDevices()) return false
    String end = tempDay(tempNotifyEnd)
    if (!end) return false
    String start = tempDay(tempNotifyStart)
    String today = todayDay()
    return (!start || today >= start) && today <= end
}

// "2026-12-22" -> "Dec 22" without date parsing (kept sandbox-safe).
private String fmtDay(String day) {
    List months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
    def m = day =~ /^(\d{4})-(\d{2})-(\d{2})$/
    if (!m.matches()) return day
    int mon = m.group(2) as int
    return (mon >= 1 && mon <= 12) ? "${months[mon - 1]} ${m.group(3) as int}" : day
}

private String tempContactStatus() {
    String start = tempDay(tempNotifyStart)
    String end = tempDay(tempNotifyEnd)
    List devs = tempDevices()
    String names = devs ? devs*.displayName.join(", ") : "nobody"
    if (!end) return "${names} -- no Until date set, not active"
    String range = (start ? "${fmtDay(start)} – " : "now – ") + fmtDay(end)
    String today = todayDay()
    String when = tempContactActive() ? "active" : (today > end ? "ended" : "starts ${fmtDay(start)}")
    return "${names}, ${range} (${when})"
}

private void logDebug(String msg) { if (logEnable) log.debug "${app.label}: ${msg}" }
private void logInfo(String msg)  { if (txtEnable != false) log.info "${app.label}: ${msg}" }
private void logWarn(String msg)  { log.warn "${app.label}: ${msg}" }
