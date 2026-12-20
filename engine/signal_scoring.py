"""Evidence-based signal scoring with an explicit abstain/WAIT outcome."""
from __future__ import annotations

from dataclasses import dataclass
from typing import Mapping


@dataclass(frozen=True)
class SignalDecision:
    action: str
    confidence: float
    bullish_score: float
    bearish_score: float
    reasons: tuple[str, ...]


def score_evidence(
    evidence: Mapping[str, float],
    minimum_confidence: float = 0.68,
    minimum_edge: float = 0.18,
) -> SignalDecision:
    """Score named evidence in [-1, 1]; positive is bullish, negative bearish.

    Values are expected to be normalized by upstream feature extractors.
    Missing, contradictory, or weak evidence results in WAIT.
    """
    if not 0.5 < minimum_confidence <= 1.0:
        raise ValueError("minimum_confidence must be in (0.5, 1]")
    if not 0.0 < minimum_edge <= 1.0:
        raise ValueError("minimum_edge must be in (0, 1]")
    if not evidence:
        return SignalDecision("WAIT", 0.0, 0.0, 0.0, ("No evidence available",))
    if any(not -1.0 <= float(v) <= 1.0 for v in evidence.values()):
        raise ValueError("evidence values must be within [-1, 1]")

    values = [float(v) for v in evidence.values()]
    bullish = sum(max(v, 0.0) for v in values) / len(values)
    bearish = sum(max(-v, 0.0) for v in values) / len(values)
    total = bullish + bearish
    if total == 0:
        return SignalDecision("WAIT", 0.0, bullish, bearish, ("Evidence is neutral",))

    confidence = max(bullish, bearish) / total
    edge = abs(bullish - bearish)
    reasons = tuple(
        f"{name}: {'bullish' if value > 0 else 'bearish' if value < 0 else 'neutral'} ({value:+.2f})"
        for name, value in evidence.items()
    )
    if confidence < minimum_confidence or edge < minimum_edge:
        return SignalDecision("WAIT", confidence, bullish, bearish, reasons + ("Evidence is mixed or too weak",))
    return SignalDecision(
        "BUY" if bullish > bearish else "SELL",
        confidence,
        bullish,
        bearish,
        reasons,
    )
