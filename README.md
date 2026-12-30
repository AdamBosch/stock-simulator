# Stock Simulator

An Android app that gives you $5,000 in fake money to buy US stocks and index funds, or to short them. Your portfolio follows real market prices.

This is a personal project. The money is simulated, and nothing here is financial advice.

## Try it

1. Build and install the app: `./gradlew :app:installDebug`. You need Android Studio, or the Android SDK with platform 37.2.
2. It starts with made-up prices, so you can look around straight away.
3. For real prices, create a free [Alpaca](https://app.alpaca.markets/signup) account and generate API keys on its paper trading page. Paste them into Settings in the app. It fetches a real price to confirm that they work.

The keys stay in the app's private storage on your phone. They are never part of the code or of backups. The sample account and the real-price account are separate.

The app follows your phone's light or dark theme. You can pick one yourself in Settings.

## Trading rules

- Orders fill at the latest price. When the market is closed, they wait and fill at the next opening price.
- You can trade by dollar amount or share count, with fractions. There is no commission.
- A short locks up the sale proceeds plus 50% from your cash. It closes by itself once the locked money is worth less than 130% of the cost to buy the shares back.
- Dividends are paid to owners and charged to shorts. Splits adjust your share count.

## Known limits

- Alpaca's free plan reports trades from one exchange (IEX), so prices can differ slightly from other apps. Its terms do not allow showing the prices to other people.
- While the app is closed, Android checks prices about every 30 minutes. A risky short can close later, and at a worse price, than the limit.
- Mergers, spin-offs and delistings are not handled.
- The S&P 500 comparison leaves out that fund's dividends.

## Code

| Folder | What it holds |
| --- | --- |
| `engine` | Trading rules in plain Kotlin, with no Android code |
| `app/.../data` | Price sources, saved account, and the `Simulator` that joins them to the rules |
| `app/.../ui` | Screens in Jetpack Compose |
| `docs/plan.md` | The full plan |

To use another data provider, write a new `PriceSource`.

## Tests

`./gradlew test` runs everything. Add `-Proborazzi.test.record=true` to save a picture of each screen in `app/build/screens`.
