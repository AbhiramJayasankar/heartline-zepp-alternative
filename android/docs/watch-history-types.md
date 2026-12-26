# Everything the watch stores (history fetch types)

On 23 December 2026 the watch (GTR 2e, V1.7.3.1) was asked for each of the 256 fetch types on `0004` with `01 <type> <since>`,
which transfers nothing. An unused code answers with the year 1970. "File" is the name in the watch's own log.

| Type | What it is | File on the watch | In Heartline |
|---|---|---|---|
| `01` | activity, one row a minute | | yes |
| `02` | heart rates measured by hand | | yes |
| `03`, `04` | nothing behind them: asked for either, the watch opens no file and names no store, unlike every type that holds data | | no |
| `05`, `06` | workouts and their details | | yes |
| `07` | **the watch's debug log**, plain text, up to 2 MB: everything since it was last read | | yes, saved every 90 minutes to 4 hours (`DiaryCollector`) |
| `09` | usage counters, since the last start and for life (protobuf, below) | | no |
| `0D` | PAI | | yes |
| `12`, `13` | stress by hand, and all day | `stress_store_allday_data` | yes |
| `25`, `26` | blood oxygen by hand, and each minute asleep | `spo2_store_data`, `spo2_store_osa_spo2_data` | yes |
| `27` | **blood oxygen dips in sleep, second by second** | `spo2_store_osa_data` | yes, `breathing_dip` |
| `2C` | event log | `hmstatis_stat` | workouts only |
| `2E` | skin temperature each minute | `therm_store_*h_data` | yes |
| `2F` | temperatures measured on the watch's Temperature page: u16 and u16 (both 0 here), u32 time. Only three tries, within 12 s on 22 August 2025, all without a value | `therm_store_ui_data` | no |
| `30` | **body temperature estimates** | `therm_store_80s_data` | yes, `body_temperature` |

The rest answered 1970, which also means "nothing stored", so a type with no data yet can't be told from one that
doesn't exist. `38`, `3A`, `3D`, `48` and `49` (sleep breathing rate, resting heart rate, highest heart rate, sleep sessions, HRV) are
among them: this watch has never answered them.

**`27` and `07` empty when they are read**, without the `03` acknowledgement, so what is read has to be kept (each debug log began 2 to 15 s after
the last one ended, three times out of three). Heartline keeps both the rows
and the raw copy for good. A question about a type that has data leaves the watch answering `10 01 02` (busy) for up
to a minute.

The record layouts are described at `parseBreathingDips` and `parseBodyTemperature` in `Health.kt`.

## `01`: the four bytes after the heart rate

The debug log prints them each minute as `ext1` to `ext4`, next to the numbers they are made from. All four matched the stored
row in 757 of 757 minutes that lined up by themselves.

| Byte | In Heartline | What it is | Checked |
|---|---|---|---|
| `ext1`, bits 3 to 7 | `unknown1 >> 3` | **kilocalories burned in that minute** | the day's sum equals the watch's own calorie total on 7 of 7 days (17 to 23 December: 229, 88, 1029, 697, 311, 1174, 69) |
| `ext1`, bit 1 | `unknown1 & 2` | the wrist was moving: set in 0.3% of minutes with an intensity under 10, 53% at 30 to 39, 99% above 90 | exact rule not known |
| `ext1`, bits 0 and 2 | | always 1 | 85,361 minutes |
| `ext2` | `sleep` | **how sure the watch is that you sleep**: `floor(63 * probability)` | 816 of 816 |
| `ext3`, low 7 bits | `deep` | **probability of deep sleep**: `floor(127 * p)`; the top bit is always set, so 128 means none | 16 of 16 minutes of sleep staging |
| `ext4`, low 7 bits | `rem` | **probability of REM sleep**, in the same way. Light sleep is the rest: `1 - deep - rem` | 16 of 16 |

Only 16 minutes were staged while a log was kept, so the last two want one more night. "Calories" is what the watch itself shows as the day's total.

## `09`: usage counters

About 2.5 KB of protobuf. Field 1 counts since the last start, field 4 over the watch's life, field 3 is the battery percentage. Read three times on
23 December (02:51, 12:09 and 12:24 IST) and compared with the debug log's lines in between.

| Field | Meaning | Checked |
|---|---|---|
| 1.1 | seconds since the last start | equals the log's `upTime` |
| 1.2, 1.3, 1.4, 1.5 | milliseconds of optical sensor, vibration motor, lit screen (always-on face included), flash storage | equal the log's `ppg`, `vibrator`, `lcdOn`, `flash` |
| 1.6, 1.7, 1.17 | milliseconds of Bluetooth connected, processor busy, always-on face | equal `BLEConnect`, `mcuActive`, `lcdIdle` |
| 1.12, 1.13, 1.14 | wrist raises, notifications, calls | equal `lcd on wrist .. phone .. notify` |
| 4.26 | calls, for life | +2 and +1, as counted |
| 4.27 | one pair per page or app: times opened by hand, and by something else. Entry 71 is the notification page | 71: +3 and +2, as counted; the other entries not named |
| 4.31 | wrist wake requests, for life | +253 and +18, exactly as counted |
| 4.32 | times the screen was put out: by the button (probably), by lowering the wrist, by a palm | +83 and +6; +10 and 0: as counted. The first stood still while no button was pressed |
| 4.66, 4.67 | face now shown, faces held | id and count match |
| 4.68 | flash storage writes, reads, erases since the last start | equal `Nand` |

Not known: 1.8 (a time, 4,691 s after 2.7 days), 1.9, 1.10, 1.11, 1.15, 1.16 and the rest of field 4. 1.10 rose by one across one charge and one reconnection, so it is
probably one of the two.

## `27`: dips in sleep

Recorded because Heartline turns on sleep breathing (`06 3D`). 44 between 14 and 22 December, falls of 4 to 11 points, each with
125 to 189 seconds of SpO2 and pulse. The SpO2 agrees with the minute readings of type `26` (0.7 points apart on average). Many
have gaps and jumps to 40-50, which are the sensor losing the skin, and lying on the watch looks the same as a fall, so they are
shown as what the watch recorded and not as breathing events.

The layout below accounts for all 485 bytes of a `27` record: 4 of time, 1 of the fall, 240 of SpO2 and 240 of pulse.

## `2E` and `30`: temperatures

- `2E`, 8 bytes a minute: the second sensor's temperature, then the skin's (both in hundredths of a degree), then four bytes that were `5a`
  in all 20,574 records: unused places. The debug log prints the same pair, skin last, as `alg_therm:therm_data`.
- `30`: the i32 before the 80 places is where the measurement began, in seconds before its end (-79 in 52 of 54, -26 and -56 in the others), and
  the filled place is the second the estimate was made. The third temperature (16.4 to 28.9 °C) lies well under the skin's and rises with
  it, so it is probably the air or the watch's case. The u32 after it (1, 47 times; 2 or 3, 7 times) is not known.

## Stress is HRV

The watch measures HRV about every 5 minutes and stores only the stress score made from it. The debug log prints both, and all
58 pairs fit `stress = 166.24 - 33.35 ln(hrv)`; asleep it stores `(stress - 10) * 0.625`. So every stress score turns back into RMSSD
with nothing recorded. How well that agrees with Heartline's own measurements is at `rmssdFromStress` in `StressHrv.kt`.

## `07`: the debug log

Lines are `[tick]text`, 500 ticks a second, and `[TIME] 2026-12-23 2:51:58` once a minute ties ticks to the clock. A full 2 MB takes about
75 seconds to fetch and held 4 to 9 hours, a busy evening filling it twice as fast as a night. After a fetch it starts empty. **It holds notification titles and texts and the phone's name, so it is as private as the database.**

| Line | Says |
|---|---|
| `hrv_stress,hrv=,stress=,stress_sleep=` | HRV and the stress made from it |
| `LCD Off Reason is n. ... Time spend is s` | why the screen went off, and how long it was lit |
| `setCurrentScreen:a->b` | the page: `2020100` watch face, `82100` always-on, `1431700` flashlight, `4c50500` charging |
| `start press,x,y`, `[touch] palm cover`, `New WRIST_UP`, `WRIST_DOWN`, `FLIP` | touches and wrist movements |
| `SleepDetection:... prob:`, `AS: enter sleep`, `sleep_fusion`, `StagingCallMin` | the sleep decision, each minute |
| `WEAR:`, `isNowear`, `spo2_state` | whether it is worn |
| `percent:`, `avg cur=`, `Charging...` | battery level and current |
| `[BX ECF] handle ... cmd`, `exec cmd ... ret code`, `warn: unknown cmd` | what it made of a command on `0003` |
| `>>>Statistics:<<<<` | time lit, sensor time, vibration and connection since the last start |

### Everything it prints

88,840 lines from 13.6 hours (22 December 22:32 to 23 December 12:09 IST), about 750 kinds. "Store" is whether it holds something Heartline
can't get elsewhere.

| Subject | Lines | What they carry | Store |
|---|---|---|---|
| History transfers (`gdsp`, `appdata`, `hmstatis`) | 11,195 | which file each type comes from, read and write positions | no |
| Heart rate (`hr:`, `HRM:`, `hr_avg`, `rhr`) | 10,392 | each second's reading with a motion level, failed tries, the day's resting heart rate (`resetRestHeart`) | no |
| Sleep (`SleepDetection`, `LGBM`, `_DS_2`, `sleep_fusion`) | 8,260 | probabilities each minute, the stage chosen (`CR:1` light, `CR:2` REM), breaths and pulse from the sensor | already in type `01` |
| Optical sensor (`led`, `max8617x`, `ADPD`) | 7,986 | LED current and gain | no |
| Pages (`setCurrentScreen`, `setupDial`) | 7,558 | the page shown, see below | maybe |
| Offline voice (`get_regist_region`, `online vad`) | 7,108 | nothing: it checks its language each time the face is drawn | no |
| Screen power (`DIS_MSG_WAKEUP`, `LCD Off`) | 6,889 | why it lit and went out, see below | mostly in the event log |
| Movement (`store`, `ext1`, `stand`, `sedentary`, `WRIST_UP`) | 5,313 | the minute row, standing hours so far (`standcnt`), minutes still, automatic walk detection (`sport_auto:1-6`) | standing hours |
| Wear (`WEAR:`, `offwrist`) | 4,152 | on or off the wrist, the moment it changes | yes |
| Battery (`percent`, `cur`, `max1726x`) | 3,342 | charge to 0.01%, current each minute, the battery chip's registers each hour | yes |
| Notifications (`New Notif`, `New alert`) | 3,306 | **titles and texts**, type of alert | never |
| Temperature (`alg_therm`) | 2,236 | the same as type `2E`, once a minute | no |
| Stress and HRV (`hrv_stress`) | 1,900 | HRV and the stress made from it | already derived from stress |
| Commands (`BX ECF`, `CHANNEL`, `settings`) | 1,166 | what it made of each command | no |
| Storage, touch, Bluetooth, motor | 3,042 | wear of the flash, touches with position, connection details and **keys**, each buzz | no |
| PAI | 365 | the score's parts and heart rate zones | no |
| Totals (`>>>Statistics`), breathing in sleep | 213 | the same as type `09`; when the sleep oxygen measurement ran | no |

Pages: `2020100` watch face, `82100` always-on, `20200` app list, `20101` choosing a face, `503000` editing it, `2a202` and `28901` the cards left and right of the face, `21000` music, `80d01` a notification,
`4c0f01` a reminder or call, `23501` temperature, `21400` settings, `21418` display, `421405` always-on display, `21401` do not disturb, `1420301` brightness, `431701` keep the screen on, `31800` power saving,
`20404` find phone, `1431700` flashlight, `4c50500` charging. The control centre's buttons are printed by name: `[Control Centre]: Press Theater Mode Button.`

Wake reasons (`DIS_MSG_WAKEUP: msg`): `21d` wrist (658 lines), `301` touch (46), `212` heart nudge (9), `300` side button (6), `211` call (4), `210` notification while
the screen is on (2), `307` charger (2), `20f` phone lost (2), `20d` battery at 10% (1).

**Whether an ordinary notification lights the screen is a setting on the watch** ("light up the screen for notifications", on its Display page). With it off, none of 18 that found the screen dark or
on the always-on face lit it; they only buzzed. The owner switched it on on 23 December at 12:33 IST, and from then on they do (wake `210`). That is why the lab saw 1 in 10.

The battery chip's hourly dump follows the public register map of the Maxim MAX17260 family (from memory, checked against the `percent`, `cur` and `temp` lines
beside it; capacities assume the usual 0.5 mAh a step): `05` charge left, `06` percent, `07` health, `10` full capacity, `17` hundredths of a charge cycle, `18` design capacity (481 mAh). Until the
charge of 23 December it said 79.8% health. At 05:12 IST the watch reset the chip's model on reaching full, and it has said 100% since, so that number is worth little until it has learned again.

It is the way to find out what a command did: send it, fetch the log, and read what the watch says about it. It already shows that
`06 19` (tell the watch the phone is on silent), which Heartline sends at each connection, is a command this watch doesn't know.

### What Heartline keeps of it

`DiaryCollector` reads it before it fills, at the pace it last filled. `parseWatchDiary` takes numbers only, into the `watch_log` table (`LogKind` lists the kinds), and
keeps the lines they came from compressed in `files/diary/`. Those lines are picked by a list of what to keep, so a message or a key can't get in; the text itself is deleted.

What each thing costs in battery is fitted from the `avg cur` line of every minute against what ran in it (`BatteryUse.kt`). On 23 December 2026, from 455 minutes: 2.7 mA for the watch
just being on with its always-on face, 9.9 more with the screen lit, and 1.4 with the heart sensor's light on, whether for its own reading or for an HRV check.

## Trying it

Debug builds only, through `WatchProbeReceiver`:

    adb shell "am broadcast -n dev.heartline/dev.heartline.debug.WatchProbeReceiver --es history '00-64 0'"
    adb shell "am broadcast -n dev.heartline/dev.heartline.debug.WatchProbeReceiver --es save '07 1'"
    adb exec-out run-as dev.heartline cat files/watchdump/<file> > <somewhere outside the repository>
