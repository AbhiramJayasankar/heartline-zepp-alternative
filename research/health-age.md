# A health age for Heartline

Research for a "biological age" style feature, 1 Dec 2026. **Built in 0.15.0** (`HealthAge.kt`), with these changes from
the recommendation below: VO2max is compared with the FRIEND registry's medians (Kaminsky 2015, Table 3, read
directly), not HUNT3, whose healthy Norwegians run 4 to 7 years "older" for everyone else; heart rate recovery,
rest-activity relative amplitude and weekly heart-rate minutes are left for later (relative amplitude from steps isn't
on the same scale as the accelerometer studies); the medication switch is a sentence on the page for now. Sources were read directly where marked;
Gemini (Neon, thinking High) was used as a second reader twice, and its claims are kept only where checked.

## What exists today

- Heartline shows a **Fitness age** on the Activity trends page: `fitnessAge()` in `DailyLoad.kt`,
  `20 + (base - VO2max) / slope` with base 54 / 44 and slope 0.36 / 0.28 for men / women. VO2max comes from outdoor GPS
  runs and walks (ACSM over % heart rate reserve) or, without them, the Uth ratio (15.3 x HRmax / HRrest).
- Inputs available for a health age: VO2max, sleeping and awake resting HR, per-minute HR and steps, sleep stages and
  regularity, overnight HRV (RMSSD from raw PPG), SpO2, skin temperature, workouts, profile (age, sex, weight, height,
  max HR). No blood tests, blood pressure or waist.

## How others do it

| Product / paper | Inputs | Method | Evidence |
|---|---|---|---|
| NTNU fitness age (Nes 2011, 2014) | Age, waist or BMI, activity, resting HR | Non-exercise VO2peak; fitness age = the age whose healthy-population VO2peak equals yours | 4,637 measured VO2peak (SEE 5.7 / 5.1 ml/kg/min); predicts CVD death, 21% lower per MET (HUNT, 24 y) |
| Garmin fitness age | VO2max, BMI or body fat, resting HR, vigorous minutes | Undisclosed | Not validated (Garmin docs; the5krunner) |
| WHOOP Age | 9 metrics: sleep hours and consistency, HR zones, strength time, steps, VO2max, RHR, lean mass | Proprietary, weekly, 6 months of data | Marketing summaries only |
| Oura cardiovascular age | Finger PPG waveform (PWV estimate) | Proprietary | Company white paper; waveform features, not the score, validated independently |
| Google CKM Health Age (Esmaeilpour 2026, arXiv 2603.27787) | RHR, steps, Active Zone Minutes, sleep duration (+ Chol/HDL, eGFR, HOMA-IR) | Age + sum w ln(HR) / G, G = 0.1, floor 18 | Wearable-only: r 0.38 with metabolic syndrome severity, 0.37 with LE7; + blood: about 0.64 |
| Google Coachable Health Age (2026, arXiv 2611.08568) | Same family | Same | All of Us N = 14,663: C-index gain over age, sex, BMI only +0.0056 (+0.011 under 50) |

Google's wearable model, read from the paper's methods: resting HR flat below 60, HR 1.08 at 70, 1.17 at 80, then 1.33
per 10 bpm (heart failure, Zhang 2016); steps 0.88 per 1,000, capped at 9,000 (Master 2022); sleep flat 6 to 9 h, 1.20
per hour short, 1.34 per hour long (Daghlas 2019, self-reported sleep); AZM 1.0 at 115 min/week to 0.68 at 500 (Kany
2024, accelerometer MVPA); a collinearity correction in the supplement.

**Where it is too restrictive for this watch**
- No VO2max, the strongest single modifiable predictor (Kodama 2009: RR 0.87 per MET; Mandsager 2018).
- Each factor's hazard ratio is for a different outcome (heart failure, CVD, cardiometabolic, all-cause), but they share
  one Gompertz rate. Heart failure rises faster with age than all-cause death, so RHR is over-weighted.
- Steps flat above 9,000 and sleep flat from 6 to 9 h: most people sit in the dead zones, and sleep regularity, which
  beats duration in joint models (Windred 2024, UK Biobank, 60,977 people), is absent.
- Sources measured differently from the wearable: the sleep risks come from questionnaires, where people overstate
  their sleep by 30 to 60 min, so a 6 h cut-off from a survey is closer to 5 to 5.5 h of measured sleep. The GTR 2e's
  sleep start and end are within about 5 min (owner's experience), so the thresholds need shifting, not the watch
  data. Also accelerometer MVPA vs heart-rate AZM.

## The two kinds of "age"

1. **Norm-matching age**: the age whose typical value equals yours. Clean for VO2max, which falls steeply and steadily
   (HUNT3, Loe 2013, healthy men / women, ml/kg/min: 20s 54.4 / 43.0, 30s 49.1 / 40.0, 40s 47.2 / 38.4, 50s 42.6 / 34.4,
   60s 39.2 / 31.1, 70+ 35.3 / 28.3, read from Table 2). Meaningless for measures that barely change with age (resting
   HR, sleep regularity): small noise would swing the "age" by decades.
2. **Risk-equivalent age** (Spiegelhalter 2016 "effective age"; Framingham heart age; Google): add ln(HR) / G years,
   with G = 0.087 for all-cause death (doubling about every 8 years, sound for 35 to 75). For users under about 35,
   death from injuries dominates and the curve is flat, so say it describes long-term risk, not current health.

## Recommendation

Three system ages, each from the measures it is honest for, with an optional summary.

| System | Measures | How it becomes years | Cap |
|---|---|---|---|
| **Cardio fitness** | VO2max from GPS runs and walks, and from treadmill runs with the console's speed and incline (ACSM running equation, steady 3+ min stretches) (HUNT3 norms, interpolated between decade midpoints); weekly minutes at moderate or vigorous heart rate (lower weight, overlaps steps); weekly strength time from gym sessions (30 to 60 min linked to 10 to 17% lower all-cause risk, independent of aerobic fitness; Momma 2022, BJSM); heart rate recovery 1 min after hard workouts (Cole 1999: 12 bpm or less doubles risk) | Norm-matching fitness age, and its risk years via Kodama (0.87 per MET, G 0.087) | +/- 5 y |
| **Heart and nervous system** | Sleeping resting HR (benefit floored at 52 bpm); night-time dip of HR vs awake (under 10% flagged; Ben-Dov 2007) | All-cause RR 1.09 per 10 bpm (CMAJ 2016 meta-analysis) | +/- 3 y |
| **Daily rhythm** | Sleep regularity (Windred 2024); rest-activity relative amplitude from per-minute steps (Feng 2023: low quintile HR 1.54); steps (Paluch 2022, tapering, no hard cap); long sitting stretches from per-minute steps (small weight, mostly covered by steps); sleep duration (mild penalty below about 5.5 h of watch-measured sleep, the survey 6 h shifted for over-reporting) | Each factor's all-cause HR, regularity and rhythm weighted above duration | +/- 3.5 y |

- **Overlap.** The meta-analysis hazard ratios aren't adjusted for each other. Fitness explains much of the benefit of steps
  and low resting HR (Gemini, citing Jensen 2013 and Nauman 2017: 30 to 60% attenuation, unchecked here). So down-weight
  steps and RHR when a GPS VO2max exists, and shrink the summary (about 0.85).
- **Uth fallback.** When VO2max comes only from the Uth ratio, it is resting HR in disguise. Then drop the fitness system
  and keep RHR, so it isn't counted twice.
- **Watch data only.** No smoking question, blood pressure, waist or blood results: the people who use it are trying to
  improve, and the score should come from what the watch measures.
- **HRV, SpO2 and temperature** stay out of the age. Between-person differences in HRV dwarf a decade of ageing, and
  optical RMSSD has device bias. Show HRV only against your own 60-day baseline.
- **Medication switch** in the profile ("takes heart-rate-lowering medicine"). It turns off every heart-rate-based input.
  Beta blockers make an easy jog look like elite fitness.
- **Uncertainty band** from input quality. About +/- 2.5 y with 3 or more GPS runs and a measured max HR, wider otherwise.
  A 4.5 ml/kg/min VO2max error is about 2 years by itself.
- **Wording.** Call it "Health age", not "biological age", which suggests a blood or DNA test. "0" means typical for your
  age and sex, not optimal. Say it is not a diagnosis, and say what it can't see (blood pressure, cholesterol, kidneys).
- **Cadence.** Weekly, from 4 to 6 weeks of data (VO2max 6 to 12 weeks), trimmed means so one bad night or one hot run
  can't move it.

Gemini expects this stack to correlate about 0.45 to 0.55 with metabolic syndrome severity, against Google's 0.38. That
is its guess; nothing published tests it.

## Checking it with one user

No mortality calibration is possible for one person. What can be checked:
1. **Stability.** Over 6 to 8 steady weeks, the week-to-week SD gives the smallest real change, MDC95 = 1.96 x sqrt(2) x
   SD. The summary should move less than about 0.5 y a week.
2. **Illness is a state, not ageing.** After a cold or a heavy night, the daily signals (HRV against baseline, sleeping
   HR) should react within a day or two. The age should move less than 0.5 y and recover within 2 to 3 weeks.
3. **Responsiveness.** A 6 to 10 week training block should move the cardio system beyond the MDC, and leave the rhythm
   system flat. A fixed-wake-time block should do the reverse.
4. **Anchors.** A 5 km time trial checks VO2max. A chest strap for 2 or 3 nights checks sleeping HR, RMSSD and HR
   recovery. A yearly blood panel shows what the watch can't see.

## Not recommended now

- **Vascular age from the PPG waveform** (pulse crest time, stiffness index; the idea behind Oura's cardiovascular age).
  Crest time grows by about 50 ms over adult life, which is 1 to 2 samples at 25 to 50 Hz. Green light reflected from the
  wrist damps the wave's shape, and there is no population to calibrate one person against. Possible later as an
  experiment on the stored overnight recordings, shown as a trend only.

## Sources

- Loe H et al. 2013, PLOS ONE 8:e64319 (HUNT3 VO2max reference, Table 2 read directly)
- Nes BM et al. 2011, MSSE 43:2024 (non-exercise VO2peak); Nes 2014, MSSE 46:1159 (predicts mortality); NTNU CERG
  fitness calculator page
- Kodama S et al. 2009, JAMA 301:2024 (RR 0.87 per MET)
- Zhang D et al. 2016, CMAJ 188:E53 (RR 1.09 per 10 bpm)
- Paluch AE et al. 2022, Lancet Public Health 7:e219 (steps, quartile HRs 0.60 / 0.55 / 0.47)
- Windred DP et al. 2024, Sleep (regularity vs duration, 60,977 UK Biobank)
- Feng H et al. 2023, Lancet Healthy Longevity (relative amplitude, HR 1.54)
- Cole CR et al. 1999, NEJM (heart rate recovery)
- Spiegelhalter D 2016, BMJ (effective age)
- Esmaeilpour Z et al. 2026, arXiv 2603.27787 (methods read directly); Google Coachable Health Age 2026, arXiv 2611.08568
  (C-index from the search summary of its supplement)
- Oura cardiovascular age white paper (2024); Garmin fitness age docs; WHOOP healthspan pages
