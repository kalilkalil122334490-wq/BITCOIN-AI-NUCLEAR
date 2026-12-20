import unittest
from engine.indicators import atr, bollinger_bands, ema, macd, mfi, obv, rsi, sma, vwap

class IndicatorTests(unittest.TestCase):
    def test_ema_warmup_and_value(self):
        x=ema([1,2,3,4],3)
        self.assertIsNone(x[1]); self.assertEqual(x[2],2.0); self.assertAlmostEqual(x[3],3.0)
    def test_rsi_rising_series(self):
        x=rsi([1,2,3,4,5,6],3)
        self.assertEqual(x[3],100.0)
    def test_atr_flat_range(self):
        x=atr([2,2,2,2],[1,1,1,1],[1.5,1.5,1.5,1.5],2)
        self.assertAlmostEqual(x[1],1.0)
    def test_bollinger_middle(self):
        low,mid,high=bollinger_bands([1,2,3,4],2)
        self.assertEqual(mid[1],1.5); self.assertLess(low[1],mid[1]); self.assertGreater(high[1],mid[1])
    def test_macd_lengths(self):
        line,sig,hist=macd(list(range(1,60)))
        self.assertEqual(len(line),59); self.assertEqual(len(sig),59); self.assertEqual(len(hist),59)
    def test_obv(self):
        self.assertEqual(obv([1,2,1],[10,20,5]),[0,20,15])
    def test_vwap(self):
        x=vwap([2,3],[1,2],[1.5,2.5],[10,10])
        self.assertAlmostEqual(x[0],1.5); self.assertAlmostEqual(x[1],2.0)
    def test_mfi_bounds(self):
        x=mfi([2,3,2,4],[1,2,1,3],[1.5,2.5,1.5,3.5],[10]*4,2)
        self.assertTrue(all(0<=v<=100 for v in x if v is not None))

if __name__ == "__main__": unittest.main()
