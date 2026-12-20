import unittest

from engine.market_structure import Pivot, confirmed_pivots, fibonacci_levels, latest_directional_swing
from engine.signal_scoring import score_evidence


class MarketStructureTests(unittest.TestCase):
    def test_confirmed_pivots(self):
        highs = [2, 3, 5, 3, 2, 4, 3]
        lows = [1, 2, 3, 2, 1, 2, 2]
        result = confirmed_pivots(highs, lows, left=1, right=1)
        self.assertIn(Pivot(2, 5.0, "high"), result)
        self.assertIn(Pivot(4, 1.0, "low"), result)

    def test_pivot_confirmation_excludes_unconfirmed_tail(self):
        result = confirmed_pivots([1, 2, 5], [0, 1, 2], left=1, right=1)
        self.assertEqual(result, [])

    def test_fibonacci_direction(self):
        levels = fibonacci_levels(100, 200, (0.5,))
        self.assertEqual(levels[0.5], 150.0)
        down = fibonacci_levels(200, 100, (0.5,))
        self.assertEqual(down[0.5], 150.0)

    def test_latest_swing(self):
        pivots = [Pivot(1, 90, "low"), Pivot(5, 120, "high")]
        self.assertEqual(latest_directional_swing(pivots), (pivots[0], pivots[1]))


class SignalScoringTests(unittest.TestCase):
    def test_strong_bullish_evidence(self):
        decision = score_evidence({"trend": 0.9, "momentum": 0.8, "structure": 0.7})
        self.assertEqual(decision.action, "BUY")

    def test_conflict_abstains(self):
        decision = score_evidence({"trend": 0.9, "momentum": -0.8})
        self.assertEqual(decision.action, "WAIT")

    def test_empty_evidence_abstains(self):
        self.assertEqual(score_evidence({}).action, "WAIT")


if __name__ == "__main__":
    unittest.main()
