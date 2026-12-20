# BITCOIN AI NUCLEAR

An Android-first Bitcoin market intelligence and trading-analysis platform.

## Vision

BITCOIN AI NUCLEAR is designed to study Bitcoin markets across multiple timeframes, identify market structure, map important price levels, and produce explainable trade scenarios with disciplined risk controls.

## Planned capabilities

- Live BTC market data through supported exchange APIs and WebSocket feeds.
- Multi-timeframe analysis: M1, M5, M15, M30, H1, H4, and D1 where data availability permits.
- Automatic swing-high and swing-low detection.
- Trendlines, price channels, support and resistance zones.
- Adaptive Fibonacci retracements and extensions.
- Liquidity and order-book analysis, including cautious interpretation of large orders and potential liquidity sweeps.
- Breakout and false-breakout detection.
- Harmonic-pattern recognition.
- Volatility and market-regime classification.
- Explainable BUY/SELL/WAIT scenarios with entry area, invalidation level, multiple targets, confidence score, and evidence.
- Risk calculator, trade journal, alerts, and historical walk-forward testing.

## Research and validation principles

The project will prioritize robust out-of-sample performance over novelty. Strategies must be evaluated with walk-forward testing, realistic fees and slippage, protection against look-ahead bias, and clear reporting of drawdown and risk. No algorithm can guarantee profits or predict every market move.

## Safety

The initial product is an analysis and decision-support tool. Live order execution, if ever added, will be optional and disabled by default. Testing should begin with historical data and paper trading. Never commit API secrets, passwords, exchange credentials, or private keys to this repository.

## Project status

Early project setup. Features listed above are planned and are not claims of already implemented functionality.

## License

This project currently uses the MIT License. See [LICENSE](LICENSE).
