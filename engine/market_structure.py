"""Confirmed swing pivots and adaptive Fibonacci reference levels.

Only pivots with a complete right-hand confirmation window are returned.
This intentionally adds confirmation delay to avoid look-ahead bias.
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Literal, Sequence


@dataclass(frozen=True)
class Pivot:
    index: int
    price: float
    kind: Literal["high", "low"]


def confirmed_pivots(
    highs: Sequence[float],
    lows: Sequence[float],
    left: int = 3,
    right: int = 3,
) -> list[Pivot]:
    """Return strict local swing highs/lows after right-side confirmation."""
    if len(highs) != len(lows):
        raise ValueError("highs and lows must have equal length")
    if left < 1 or right < 1:
        raise ValueError("left and right must be >= 1")
    if any(h < l for h, l in zip(highs, lows)):
        raise ValueError("each high must be >= its low")

    pivots: list[Pivot] = []
    for i in range(left, len(highs) - right):
        h = highs[i]
        l = lows[i]
        neighbors = range(i - left, i + right + 1)
        if all(h > highs[j] for j in neighbors if j != i):
            pivots.append(Pivot(i, float(h), "high"))
        if all(l < lows[j] for j in neighbors if j != i):
            pivots.append(Pivot(i, float(l), "low"))
    return sorted(pivots, key=lambda p: p.index)


def fibonacci_levels(
    start_price: float,
    end_price: float,
    ratios: Sequence[float] = (0.236, 0.382, 0.5, 0.618, 0.786, 1.0, 1.272, 1.618),
) -> dict[float, float]:
    """Calculate retracement/extension references along a directed price swing."""
    if start_price <= 0 or end_price <= 0:
        raise ValueError("prices must be positive")
    if start_price == end_price:
        raise ValueError("swing range must be non-zero")
    distance = end_price - start_price
    return {float(r): float(end_price - distance * r) for r in ratios}


def latest_directional_swing(pivots: Sequence[Pivot]) -> tuple[Pivot, Pivot] | None:
    """Return the latest chronologically valid low->high or high->low swing."""
    for a, b in zip(reversed(pivots[:-1]), reversed(pivots[1:])):
        if a.index < b.index and a.kind != b.kind:
            if a.kind == "low" and b.kind == "high":
                return a, b
            if a.kind == "high" and b.kind == "low":
                return a, b
    return None
