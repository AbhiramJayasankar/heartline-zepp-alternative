# The watch's settings service (2021 channel, endpoint 0x000A)

Found on the GTR 2e (firmware V1.7.3.1) on 2026-12-22. It reads the settings the watch really has, with the values each
one allows, and writes them. Before this, Heartline only knew what it had last sent.

## Services the watch has

Every endpoint from 0x0000 to 0x00AF except 0x0082 (pairing) was sent the unused command `ff`. The watch acks a message with
`04 handle status` on 0016: status 05 for a service it doesn't have, 01 for one it does. It has 0x0000 (sends the message
back), 0x0009 (quick cards: `07` reads the list, `09 count (id u16, on)...` sets it and is answered `0a 01`), 0x000A (settings), 0x000C (firmware update), 0x000D (file transfer),
0x0010, 0x0011 (Alexa, known before), 0x0017 (user info) and 0x0030. The names are Zepp 10.11.4's own module names. 0x0010
is a bare message channel and 0x0030 takes a text; what they are for is not known yet.

Heartline refuses to send anything to 0x000C and 0x0082 (`neverSendTo`).

## Messages

| Message | Bytes |
|---|---|
| What it supports | `01`, answered `02 01` |
| Read | `03 constraints(0/1) groupCount (group version=01)...` |
| Answer | `04 status`, then `groupCount group version constraints count` and the entries; status 01 ok, 03 no such group |
| Write | `05 groupCount group version=01 00 count (code type value)...`, answered `06 01` |

An entry is `code type value`: type 0B a yes/no byte, 01 a u16, 10 one byte, 20 text ending in 00, 30 hour and minute.
With constraints on, a u16 is followed by its lowest and highest value, and a byte by how many values are allowed and which.

## What it answered

| Group | Code | Value then | Allowed | Meaning |
|---|---|---|---|---|
| 1 display | 01 | on | | automatic brightness |
| | 02 | 0 | 0 to 100 | brightness |
| | 03 | 10 | 5, 10, 15, 20, 25, 30 | screen timeout, seconds (written and read back: 15, then 10 again) |
| | 04 | 1 | 0 to 3 | always-on display mode |
| | 05, 06 | 07:00, 22:00 | | always-on hours |
| | 07 | 2 | 0, 1, 2 | always-on dial style (Zepp's name; what each number looks like is not known) |
| | 08 | 1 | 0, 1, 2 | raise to wake mode |
| | 09, 0A | 00:00, 00:00 | | raise to wake hours |
| | 0B | 1 | 0, 1 | raise to wake sensitivity |
| 3 vibration | 03, 05 | on, on | | notifications, system (Zepp's names) |
| 4 lock screen | 01, 02 | | | passcode on or off, and the passcode in plain text: Heartline refuses to read this group |
| 5 | 01 | 0 | 0, 1 | probably which wrist |
| 6 offline voice | 01 | off | | listens after a wrist turn |
| | 02 | off | | listens for 5 s after the screen lights |
| | 03 | off | | listens the whole time the screen is lit (switched on and tried: it works) |
| 7 | 01 | 2 | 27 values from 0 to 29 | probably language |

Groups 2 and 8 to 35 don't exist. Only the timeout and group 6 code 03 have been written. The names in group 1 come from the value types, ranges
and order, which match Gadgetbridge's names for newer watches; the ones marked "probably" are guesses.

Do not disturb is not here (newer watches have it in group 0A), and the older command on 0003 is refused in every form:
`09 82`, `09 83`, `09 03` and `09 81 ...` were all answered `10 09 05`. Heartline no longer offers it.

## In the app

`WatchConfig` (core/protocol) reads groups 1, 3 and 6 when the watch settings page opens, and writes one setting at a time,
then reads its group back. Lift to wake is still set with the older `06 05` command; code 08 follows at once. Turning it off and on
reset its sensitivity (code 0B) from 1 to 0, so the app reads that first and writes it again afterwards.

A face the watch already has is shown with `FE 00 00 id32` on 0003, answered `10 FE 00 00 01`, with no file sent
(`WatchFaceFile.switchCommand`), or `10 FE 00 00 03` when it has no face with that id. `FE 00 01` then says which face it shows.
