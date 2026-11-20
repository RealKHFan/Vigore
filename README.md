# Vigore

A free, open-source nutrition coach and strength log for Android, made on GrapheneOS.

- **Adaptive coaching:** Vigore works out your real energy expenditure from what you eat and how your weight trends. It adjusts your calorie and macro targets at a weekly check-in that you confirm.
- **Fast food logging** on a timeline, from built-in German (BLS) and US (USDA) food data and Open Food Facts.
- **A strength-training log** with programs, progression suggestions and strength stats.
- **Privacy:** no account, no ads, no paywall, no tracking and no Google code. Your log stays on your phone.

## Status
The app is being planned and isn't built yet.

What exists today is [`bridge/`](bridge/), an optional small server for your own Raspberry Pi or home server. The app sends it a food photo; it asks the AI you choose which foods and how many grams it sees and sends that list back. Nutrients always come from Vigore's own food data. Install it as a CasaOS app or with Docker Compose; see [bridge/README.md](bridge/README.md). The image is `ghcr.io/realkhfan/vigore-bridge` (amd64 + arm64).

## License
[GPL-3.0](LICENSE)
