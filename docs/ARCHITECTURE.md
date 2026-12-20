# Initial architecture

## Components

- **Android client**: Kotlin + Jetpack Compose. Displays market connection state and analysis outputs.
- **Market data adapter (next phase)**: exchange REST/WebSocket ingestion, timestamp normalization, gap detection, and source-health monitoring.
- **Research engine**: Python reference implementation for confirmed pivots, Fibonacci levels, and evidence scoring.
- **Validation**: deterministic unit tests first, then historical walk-forward evaluation with fees, slippage, and no look-ahead leakage.

## Signal contract

Every future signal must include action (BUY/SELL/WAIT), instrument, timeframe, observation timestamp, entry region, invalidation level, targets, confidence, evidence, and data freshness. Missing or stale market data must force WAIT.

## Safety and scope

The initial Android screen is a UI shell, not a live trading terminal. No exchange credentials or order execution are included. Paper trading and out-of-sample validation precede any optional execution feature.
