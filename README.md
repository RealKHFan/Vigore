# Vigore

A free, open-source nutrition coach and strength log for Android, made on GrapheneOS.

- **Adaptive coaching:** Vigore works out your real energy expenditure from what you eat and how your weight trends, and proposes new calorie and macro targets at a weekly check-in that you confirm.
- **Fast food logging** on a timeline, from built-in German (BLS) and US (USDA) food data and Open Food Facts.
- **A strength log** with workout plans, progression suggestions and strength stats.
- **Privacy:** no account, no ads, no paywall, no tracking and no Google code. Your log stays on your phone.

<p>
<img src="docs/screenshots/food.png" width="200" alt="Food timeline">
<img src="docs/screenshots/add.png" width="200" alt="Adding food">
<img src="docs/screenshots/idea.png" width="200" alt="A meal idea and how to make it">
<img src="docs/screenshots/nutrients.png" width="200" alt="Nutrients against D-A-CH values">
<img src="docs/screenshots/energy.png" width="200" alt="Expenditure and energy balance">
<img src="docs/screenshots/check-in.png" width="200" alt="Weekly check-in">
<img src="docs/screenshots/plan.png" width="200" alt="Workout plan">
<img src="docs/screenshots/workout.png" width="200" alt="Workout with suggestions">
<img src="docs/screenshots/strength.png" width="200" alt="Strength stats">
</p>

## What it does
**Food.** A timeline per day with totals against your targets (a gentle amber hint above 10 % over, never red). Search
about 15,000 foods offline in German or English, scan barcodes, search Open Food Facts by name when you ask for it,
or read a nutrition label with the camera, on the phone. With your own free api.data.gov key, a search that finds
nothing on the phone can also ask USDA online for US branded foods. Favourites, the foods you usually eat around this
time, a tray to log several foods at once, meal names, your own units ("1 egg = 60 g"), logging by calories or a
macro, recipes, copying to other days, and sharing foods and recipes as files. A day you didn't log fully can be
marked incomplete.

**Meal ideas.** About 40 everyday dishes for breakfast, lunch, dinner and snacks, sized to that meal's share of your
day's targets and sorted by how close they come to its protein, fat and carbs. Tap one to see the ingredients at that
size, the time it takes and how to make it, step by step. Leave out pork, meat and fish, or all animal foods; one tap
puts a dish's foods in the tray to adjust and log.

**Coach.** One small Kalman filter estimates your expenditure and trend weight from your log and weigh-ins, a few a
week are enough. Once a week, on your check-in day, Vigore proposes new targets that you accept or keep. Programs
are Coached (balanced, low fat, low carb, keto or no carb; higher-calorie days, also on your training days; a calorie
floor) or Collaborative (your protein, carb–fat split and days; Vigore sets the week's calories). Goals are losing,
maintaining or gaining at a rate you choose, and an earlier goal can be reopened.

**Stats.** Expenditure and energy balance over 7, 30 and 90 days, nutrients against the D-A-CH reference values with
the foods that supplied each one, weight trend with its weekly rate and a forecast, a consistency calendar, body
measurements, and progress photos that stay inside Vigore.

**Training.** A library of 739 exercises plus your own. Log weight, reps and reps in reserve, with last time's sets as
hints, warm-up sets, a rest timer that also signals with the screen off, and a plate calculator. Vigore makes a
workout plan from your days a week (2, 3, 4 or 6) and equipment (a gym, dumbbells and a bench, or a home with a
pull-up bar, dip bars, rings and light dumbbells), which you can change completely, and fills in the weight and reps
to aim for: more weight once every set reaches the top of the range with reps to spare, otherwise one more rep. With
fixed dumbbells it only uses the ones you have, and where the weight can't go up it tells you how to make the
exercise harder. Strength stats show hard sets per muscle, records and estimated one-rep maxes.

**Daily extras.** Water against a goal, a step counter on the phone's own sensor (steps never add calories; they let
the estimate follow a change sooner), and optional reminders to log food, weigh in and check in.

**AI food photos (optional).** Take or pick a photo of a meal; your own AI at home names the foods and estimates grams
through the [Pi bridge](#pi-bridge), and you check everything before it's logged. Nutrients never come from the AI.
For meal prep, save what the AI found as a named meal (whole batch or one box) and log it again from Library or
search on the next days; the photo itself is still deleted.
While the AI computer is off, photos wait on the phone.

Vigore is not a medical device. Its numbers are estimates.

## Install
Download the APK from [Releases](https://github.com/RealKHFan/Vigore/releases). Updates install over it and keep
your data, because every release is signed with the same key. Its certificate's SHA-256 is:

```
11:33:9C:31:04:27:54:AF:05:A8:03:D1:8B:B9:F3:32:0E:65:5E:04:29:F5:BA:6D:BF:67:1A:C9:2A:0C:03:AE
```

Android 8 or newer. Label reading needs a 64-bit ARM phone, which nearly every recent phone is.

## Privacy and permissions
Everything is optional except the app itself; each feature asks when you first use it and the rest works without it.

- **Camera:** barcodes and label photos (read in memory, not kept), progress photos (kept only inside Vigore and its
  backup folder, without location or camera data) and AI food photos.
- **Network:** Open Food Facts lookups by barcode, and searches by name when you tap "Search Open Food Facts" (they
  see the barcode or the words and your IP); the USDA online search when you tap it (USDA sees the words, your key
  and your IP; the key stays on the phone, not in the backup); AI food photos, only to your own bridge, which you
  pair by its certificate's fingerprint.
- **Physical activity** and a quiet ongoing notification, only if you turn on step counting: Android sends no sensor
  data to apps in the background otherwise.
- **Notifications:** reminders, the step count, a quiet notification during a workout and the end of a rest.
- Without asking: run at start-up (to set reminders again), keep the phone awake only while a rest runs, vibrate,
  and the sensor access Android requires for a workout's notification.

Nobody else sees your food log, weights, workouts or photos. Vigore keeps them out of Android's own backup (which
would send them to Google Drive on most phones); its backup is a plain copy in a folder you pick, so anything that
can read that folder can read your data and photos.

**No Google:** no Play Services, Firebase, ML Kit or analytics. Only open-source libraries: AndroidX, Jetpack Compose,
CameraX, zxing-cpp (barcodes) and [Tesseract](https://github.com/tesseract-ocr/tesseract) 5.5 (labels, through
`dev.ffmpegkit-maintained:tesseract-android`).

## Data sources and licences
- **[BLS 4.0](https://blsdb.de)** (Bundeslebensmittelschlüssel), Max Rubner-Institut, CC BY 4.0: about 7,100 German
  foods.
- **[USDA FoodData Central](https://fdc.nal.usda.gov)**, public domain (CC0): SR Legacy and Foundation Foods built in
  (about 8,200 foods), Branded Foods and FNDDS through the online search.
- **[Open Food Facts](https://openfoodfacts.org)**, ODbL: packaged products when you scan, search or open them.
  Contains information from Open Food Facts, made available under the ODbL.
- **[free-exercise-db](https://github.com/yuhonas/free-exercise-db)**, public domain (the Unlicense): the exercises
  done with weight and reps, without pictures.
- **Tesseract** `tessdata_fast` German and English models, Apache-2.0.
- **D-A-CH reference values** for nutrients (DGE, ÖGE, SGE).

Both food databases are built into the app by [`tools/build_foods.py`](tools/build_foods.py), the exercises by
[`tools/build_exercises.py`](tools/build_exercises.py). Carbohydrates are counted the EU way, without fibre.

## Build
`./gradlew testDebugUnitTest assembleDebug` (JDK 21, Android SDK 36). Release builds are signed with the key from
`VIGORE_KEYSTORE`, `VIGORE_KEYSTORE_PASSWORD`, `VIGORE_KEY_ALIAS`; without them they use the debug key and can't
update an installed release.

## Pi bridge
[`bridge/`](bridge/) is an optional small server for your own Raspberry Pi or home server. The app sends it a food
photo; it asks the AI you choose (a local model through Ollama, or a cloud API) which foods and how many grams it
sees and sends that list back. Install it as a CasaOS app or with Docker Compose; see
[bridge/README.md](bridge/README.md). The image is `ghcr.io/realkhfan/vigore-bridge` (amd64 + arm64).

## License
[GPL-3.0](LICENSE)
