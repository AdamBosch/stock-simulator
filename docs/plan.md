# Plan for a fake-money stock trading app

Dec 30, 2026 · @Adam

Build a native Android app that gives each user $5,000 in fake cash to buy US stocks and index funds, or short them, at real market prices. Start with a free version for one phone, then add a server and a paid data licence before other people use it.

The main choices:

- **App:** Kotlin with Jetpack Compose, because Android is the only target.
- **Prices:** Alpaca’s free plan while building, then Twelve Data from $149 a month for a public release.
- **First version:** stocks, index funds and shorts. Crypto and options come later.

## Scope

The first version covers one complete loop: get $5,000, find a stock, buy or short it, and watch the portfolio move with real prices.

| Feature | First version | Later |
| --- | --- | --- |
| Starting money | $5,000 in fake cash, with a reset button | Custom amounts, challenges |
| Stocks | US stocks, whole or fractional shares | Other countries |
| Index funds | Funds that track an index, such as SPY (S&P 500) and QQQ (Nasdaq-100) | Sector and bond funds |
| Shorts | Open, close, and forced close when losses get too large | Variable borrowing fees |
| Orders | Buy or sell now | Limit and stop orders |
| Portfolio | Total value, profit or loss, history chart, comparison with the S&P 500 | Leaderboards, sharing |
| Other assets | None | Crypto, then options |

An index itself cannot be bought in real life, so the app lists the funds that track it. Options come last because pricing and expiry need their own data feed and rules.

## Trading rules

The rules copy a real brokerage where that teaches something, and stay simple elsewhere.

- **Fills:** an order fills at the latest price the app has. The screen shows how old that price is.
- **Closed market:** orders wait and fill at the first price after the market opens.
- **Fractions:** users can buy by dollar amount, because $5,000 buys only a few whole shares of many funds.
- **Fees:** no commission.
- **Dividends:** added to cash for owners and charged to anyone who is short.
- **Splits:** share counts and average cost adjust automatically, so a split never looks like a crash.

### How a short works

A short locks up 150% of its opening value: the sale proceeds plus 50% from the user’s own cash. The app closes the short when the locked money falls below 130% of what it would cost to buy the shares back.

Example: a user shorts 10 shares at $100.

| Price | Cost to buy back | Locked money | Result |
| --- | --- | --- | --- |
| $100 | $1,000 | $1,500 | Position opens, using $500 of the user’s cash |
| $80 | $800 | $1,500 | $200 profit |
| $115 | $1,150 | $1,500 | $150 loss, still open |
| $115.39 | $1,153.90 | $1,500 | Below 130%, so the app closes it |

A price can jump past the limit overnight, so a short can lose more than its locked money. The loss then comes out of cash, and an account below $0 must be reset.

## Market data

Build with Alpaca’s free plan, then switch to Twelve Data’s Venture plan before anyone else uses the app. Data licences, not code, are the main running cost: free plans generally do not allow showing prices to other people.

| Provider | Price per month | What it gives | Can other users see the prices? |
| --- | --- | --- | --- |
| [Alpaca Basic](https://docs.alpaca.markets/docs/about-market-data-api) | $0 | Live prices from one exchange (IEX), history since 2016, 200 history calls a minute | [No redistribution](https://alpaca.markets/support/redistribute-alpaca-api) |
| [Twelve Data Venture](https://twelvedata.com/pricing-business.md) | [$149 to $499](https://twelvedata.com/llms-full.txt) | Live US prices, 610 to 2,584 credits a minute | [Yes](https://support.twelvedata.com/en/articles/18932660-how-you-can-use-the-data) |
| [Marketstack Professional](https://marketstack.com/pricing) | $49.99 | US prices at intervals under 15 minutes, 100,000 requests a month | Lists commercial use, but its [terms](https://marketstack.com/agreement) do not mention display |
| [EODHD internal use](https://eodhd.com/commercial-pricing?ref1=Meneses&via=kmg) | $499 | Commercial data for use inside one company | No |

Twelve Data’s live US prices come from venues covering [about 5% of US trading volume](https://support.twelvedata.com/en/articles/9935903-us-equities-market-data). That is accurate enough for a simulator, though a price can differ slightly from a brokerage’s.

Marketstack could cut the bill by about two thirds. Ask its sales team for written permission to show prices in an app before relying on it.

The app talks to one `PriceSource` interface, so changing provider means writing one new class.

## Architecture

The public version needs a small server, for two reasons: a data key inside an app can be extracted, and one shared price cache serves many users for one request.

```mermaid
flowchart LR
    app[Android app] <--> server[Server: trading rules, accounts, price cache, data key]
    server <--> provider[Price provider]
    server <--> db[(PostgreSQL database)]
```


The personal version has no server. The same trading code runs on the phone, and the data key stays on the developer’s own device. Keeping the trading rules in their own Kotlin module lets them move to a Kotlin (Ktor) server without a rewrite.

### What gets stored

| Record | Main fields |
| --- | --- |
| Account | Owner, cash, starting amount, reset date |
| Order | Symbol, buy, sell, short or cover, amount, status, times |
| Fill | Order, price, quantity, age of the price |
| Position | Symbol, long or short, quantity, average cost, locked money |
| Cash entry | Amount, reason (trade, dividend, reset), date |
| Daily value | Account, date, total value |

Portfolio value = free cash + value of shares owned + money locked in shorts − cost to buy the shorts back.

Money is stored as exact decimals, never floating point. Cash and positions can always be rebuilt from the order, fill and cash records, which makes bugs traceable.

## Build phases

Phases 1 to 3 cost nothing to run and end with a working app on one phone. The paid data plan starts only in phase 4.

1. **Trading rules.** Write buying, selling, shorting, forced closes, splits and dividends as plain Kotlin with tests. Done when the short example above passes to the cent.
2. **App with sample prices.** Build the portfolio, search, stock detail and trade screens in Jetpack Compose. Done when a user can buy, short and reset with made-up prices.
3. **Real prices.** Connect Alpaca, market hours, waiting orders, and the history chart against the S&P 500. Done when a week of use matches a hand-checked spreadsheet.
4. **Server and accounts.** Move trades to the server, add sign-in, and switch to a licensed data plan. Done when two phones on one account show the same portfolio.
5. **Play Store release.** Complete the store forms, privacy policy and account deletion, then run the closed test.
6. **Extras.** Limit orders, leaderboards, crypto, then options.

## Release rules and risks

- **Test group:** personal developer accounts created after November 13, 2023 need [12 testers opted in for 14 days in a row](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en) before release. Those testers see prices, so the paid data plan must start first.
- **Android version:** new apps must target [Android 16 (API 36) or newer](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en).
- **Finance form:** every Play Store app completes the [financial features declaration](https://support.google.com/googleplay/android-developer/answer/13849271?hl=en), which lists stock trading. It does not mention simulators, so describe the app clearly as fake money.
- **No prizes:** paying for extra fake cash combined with real prizes could fall under Google’s [gambling policy](https://support.google.com/googleplay/android-developer/answer/9877032). Keep both out.
- **Clear labelling:** show “Simulated money, not financial advice” at sign-up and on the trade screen.

## Open decisions

- [ ] Decided: this is a personal project that uses free data. Phases 4 and 5 are on hold.
- [ ] Is a short closed automatically at the limit, or does the user get a warning first? This plan closes it automatically.
- [ ] What is the app called? The working name is Stock Simulator.
