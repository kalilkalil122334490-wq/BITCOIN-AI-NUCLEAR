import unittest

from engine.market_profiles import PROFILES, get_profile, validate_market_quote


class MarketProfileTests(unittest.TestCase):
    def test_all_four_markets_have_independent_profiles(self):
        self.assertEqual(
            set(PROFILES),
            {"BTCUSDT", "US30USD", "NAS100USD", "USOILSPOT"},
        )
        self.assertEqual(get_profile("us30usd").asset_class, "INDEX_CFD")
        self.assertEqual(get_profile("NAS100USD").asset_class, "INDEX_CFD")
        self.assertEqual(get_profile("USOILSPOT").asset_class, "ENERGY_CFD")
        self.assertEqual(get_profile("BTCUSDT").volume_semantics, "EXCHANGE")
        self.assertEqual(get_profile("USOILSPOT").volume_semantics, "PROVIDER_DEFINED")
        for symbol in ("US30USD", "NAS100USD", "USOILSPOT"):
            self.assertEqual(get_profile(symbol).tick_size, 0.01)
            self.assertEqual(get_profile(symbol).price_decimals, 2)

    def test_unknown_symbol_is_not_guessed(self):
        with self.assertRaises(ValueError):
            get_profile("GOLD")

    def test_quote_validation_accepts_fresh_quote(self):
        validate_market_quote(
            "US30USD", bid=50299.5, ask=50299.7,
            timestamp=1000, now_timestamp=1005,
        )

    def test_quote_validation_rejects_stale_and_crossed_quotes(self):
        with self.assertRaisesRegex(ValueError, "stale"):
            validate_market_quote(
                "NAS100USD", bid=27959.0, ask=27959.2,
                timestamp=900, now_timestamp=1000,
            )
        with self.assertRaisesRegex(ValueError, "Invalid bid/ask"):
            validate_market_quote(
                "USOILSPOT", bid=80.1, ask=80.0,
                timestamp=1000, now_timestamp=1001,
            )


if __name__ == "__main__":
    unittest.main()
