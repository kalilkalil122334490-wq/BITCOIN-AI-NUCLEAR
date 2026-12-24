"""Instrument profiles for the multi-market analysis engine.

Profiles describe contract identity and conservative analysis defaults only.
They do not imply that a quote/candle provider is connected or that symbols
from different brokers are interchangeable.
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Literal


@dataclass(frozen=True)
class MarketProfile:
    symbol: str
    display_name: str
    asset_class: Literal["CRYPTO", "INDEX_CFD", "ENERGY_CFD"]
    quote_currency: str
    tick_size: float
    price_decimals: int
    session: Literal["24_7", "WEEKDAY_EXTENDED"]
    volume_semantics: Literal["EXCHANGE", "PROVIDER_DEFINED"]
    atr_stop_multiple: float
    min_atr_fraction: float
    max_spread_atr_fraction: float


PROFILES: dict[str, MarketProfile] = {
    "BTCUSDT": MarketProfile(
        "BTCUSDT", "Bitcoin / USDT", "CRYPTO", "USDT", 0.01, 2,
        "24_7", "EXCHANGE", 1.8, 0.00015, 0.12,
    ),
    "US30USD": MarketProfile(
        "US30USD", "US Wall St 30", "INDEX_CFD", "USD", 0.01, 2,
        "WEEKDAY_EXTENDED", "PROVIDER_DEFINED", 2.0, 0.00020, 0.10,
    ),
    "NAS100USD": MarketProfile(
        "NAS100USD", "US Nas 100", "INDEX_CFD", "USD", 0.01, 2,
        "WEEKDAY_EXTENDED", "PROVIDER_DEFINED", 2.0, 0.00025, 0.10,
    ),
    "USOILSPOT": MarketProfile(
        "USOILSPOT", "WTI Oil Spot", "ENERGY_CFD", "USD", 0.01, 2,
        "WEEKDAY_EXTENDED", "PROVIDER_DEFINED", 2.2, 0.00030, 0.12,
    ),
}


def get_profile(symbol: str) -> MarketProfile:
    """Return an explicit supported instrument profile; never guess aliases."""
    key = symbol.strip().upper()
    try:
        return PROFILES[key]
    except KeyError as exc:
        raise ValueError(f"Unsupported market symbol: {symbol}") from exc


def validate_market_quote(
    symbol: str,
    *,
    bid: float,
    ask: float,
    timestamp: int,
    now_timestamp: int,
    max_age_seconds: int = 15,
) -> None:
    """Reject invalid, stale, or crossed quotes before analysis."""
    from math import isfinite

    get_profile(symbol)
    if not all(isfinite(value) for value in (bid, ask)):
        raise ValueError("Quote values must be finite")
    if bid <= 0 or ask < bid:
        raise ValueError("Invalid bid/ask quote")
    if timestamp <= 0 or timestamp > now_timestamp:
        raise ValueError("Invalid quote timestamp")
    if max_age_seconds <= 0 or now_timestamp - timestamp > max_age_seconds:
        raise ValueError("Quote is stale")
