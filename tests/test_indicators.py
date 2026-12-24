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


    def test_adx_outputs_aligned_series(self):
        from engine.indicators import adx
        h=[10,11,12,13,14,15,16,17]
        l=[8,9,10,11,12,13,14,15]
        c=[9,10,11,12,13,14,15,16]
        p,m,a=adx(h,l,c,3)
        self.assertEqual(len(p),len(h)); self.assertEqual(len(m),len(h)); self.assertEqual(len(a),len(h))

    def test_adx_wilder_warmup_and_direction(self):
        from engine.indicators import adx
        highs=[float(i+2) for i in range(60)]
        lows=[float(i) for i in range(60)]
        closes=[float(i+1) for i in range(60)]
        plus,minus,value=adx(highs,lows,closes,14)
        self.assertIsNone(value[26])
        self.assertAlmostEqual(value[27],100.0)
        self.assertGreater(plus[27],0.0)
        self.assertEqual(minus[27],0.0)

    def test_adx_flat_market_is_zero(self):
        from engine.indicators import adx
        highs=[101.0]*40; lows=[99.0]*40; closes=[100.0]*40
        _,_,value=adx(highs,lows,closes,14)
        self.assertAlmostEqual(value[27],0.0)

    def test_donchian_channel(self):
        from engine.indicators import donchian_channels
        lo,mid,hi=donchian_channels([2,4,3],[1,2,0],2)
        self.assertEqual(hi[1],4); self.assertEqual(lo[1],1)
    def test_cci_constant_series_is_zero(self):
        from engine.indicators import cci
        x=cci([2]*5,[1]*5,[1.5]*5,3)
        self.assertEqual(x[2],0.0)
    def test_realized_volatility_flat_series(self):
        from engine.indicators import realized_volatility
        x=realized_volatility([100]*6,3)
        self.assertEqual(x[3],0.0)

if __name__ == "__main__": unittest.main()
