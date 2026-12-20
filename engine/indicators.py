"""Causal technical indicators for OHLCV candle series.

All functions return aligned lists with None during warm-up. Inputs must be
chronological (oldest first). These are features, not standalone trade signals.
"""
from __future__ import annotations

from math import sqrt
from typing import Sequence

def _same_length(*series: Sequence[float]) -> None:
    if not series or any(len(s) != len(series[0]) for s in series):
        raise ValueError("all input series must have equal length")

def ema(values: Sequence[float], period: int) -> list[float | None]:
    if period < 1: raise ValueError("period must be >= 1")
    out: list[float | None] = [None] * len(values)
    if len(values) < period: return out
    seed = sum(values[:period]) / period
    out[period - 1] = seed
    alpha = 2.0 / (period + 1)
    prev = seed
    for i in range(period, len(values)):
        prev = alpha * values[i] + (1 - alpha) * prev
        out[i] = prev
    return out

def sma(values: Sequence[float], period: int) -> list[float | None]:
    if period < 1: raise ValueError("period must be >= 1")
    out: list[float | None] = [None] * len(values)
    for i in range(period - 1, len(values)):
        out[i] = sum(values[i-period+1:i+1]) / period
    return out

def true_range(highs: Sequence[float], lows: Sequence[float], closes: Sequence[float]) -> list[float]:
    _same_length(highs, lows, closes)
    out=[]
    for i, (h,l) in enumerate(zip(highs,lows)):
        out.append(h-l if i == 0 else max(h-l, abs(h-closes[i-1]), abs(l-closes[i-1])))
    return out

def wilder_smooth(values: Sequence[float], period: int) -> list[float | None]:
    if period < 1: raise ValueError("period must be >= 1")
    out: list[float | None] = [None] * len(values)
    if len(values) < period: return out
    prev = sum(values[:period]) / period
    out[period-1] = prev
    for i in range(period, len(values)):
        prev = (prev * (period - 1) + values[i]) / period
        out[i] = prev
    return out

def atr(highs: Sequence[float], lows: Sequence[float], closes: Sequence[float], period: int = 14) -> list[float | None]:
    return wilder_smooth(true_range(highs,lows,closes), period)

def rsi(closes: Sequence[float], period: int = 14) -> list[float | None]:
    if period < 1: raise ValueError("period must be >= 1")
    out: list[float | None] = [None] * len(closes)
    if len(closes) <= period: return out
    gains=[]; losses=[]
    for a,b in zip(closes, closes[1:]):
        change=b-a; gains.append(max(change,0)); losses.append(max(-change,0))
    avg_g=sum(gains[:period])/period; avg_l=sum(losses[:period])/period
    def value(g: float,l: float) -> float:
        if l == 0: return 100.0 if g > 0 else 50.0
        return 100.0 - 100.0/(1.0+g/l)
    out[period]=value(avg_g,avg_l)
    for i in range(period, len(gains)):
        avg_g=(avg_g*(period-1)+gains[i])/period
        avg_l=(avg_l*(period-1)+losses[i])/period
        out[i+1]=value(avg_g,avg_l)
    return out

def macd(closes: Sequence[float], fast: int = 12, slow: int = 26, signal: int = 9):
    if fast >= slow: raise ValueError("fast period must be less than slow period")
    ef=ema(closes,fast); es=ema(closes,slow)
    line=[None if a is None or b is None else a-b for a,b in zip(ef,es)]
    valid=[x for x in line if x is not None]
    sig_valid=ema(valid,signal)
    sig: list[float | None]=[None]*len(line); hist: list[float | None]=[None]*len(line)
    j=0
    for i,x in enumerate(line):
        if x is not None:
            y=sig_valid[j]; sig[i]=y
            if y is not None: hist[i]=x-y
            j+=1
    return line,sig,hist

def bollinger_bands(closes: Sequence[float], period: int = 20, deviations: float = 2.0):
    mid=sma(closes,period); upper=[None]*len(closes); lower=[None]*len(closes)
    for i in range(period-1,len(closes)):
        window=closes[i-period+1:i+1]; mean=mid[i]
        variance=sum((x-mean)**2 for x in window)/period
        sd=sqrt(variance); upper[i]=mean+deviations*sd; lower[i]=mean-deviations*sd
    return lower,mid,upper

def stochastic_rsi(closes: Sequence[float], period: int = 14, smooth_k: int = 3, smooth_d: int = 3):
    values=rsi(closes,period); raw: list[float | None]=[None]*len(closes)
    for i in range(len(values)):
        window=values[max(0,i-period+1):i+1]
        valid=[x for x in window if x is not None]
        if len(valid)==period and values[i] is not None:
            lo=min(valid); hi=max(valid)
            raw[i]=0.0 if hi==lo else (values[i]-lo)/(hi-lo)*100.0
    k_input=[0.0 if x is None else x for x in raw]
    k=sma(k_input,smooth_k); d_input=[0.0 if x is None else x for x in k]
    d=sma(d_input,smooth_d)
    for i,x in enumerate(raw):
        if x is None: k[i]=None; d[i]=None
    return raw,k,d

def obv(closes: Sequence[float], volumes: Sequence[float]) -> list[float]:
    _same_length(closes,volumes)
    out=[0.0]*len(closes)
    for i in range(1,len(closes)):
        out[i]=out[i-1]+(volumes[i] if closes[i]>closes[i-1] else -volumes[i] if closes[i]<closes[i-1] else 0.0)
    return out

def vwap(highs: Sequence[float], lows: Sequence[float], closes: Sequence[float], volumes: Sequence[float]):
    _same_length(highs,lows,closes,volumes)
    out: list[float | None]=[]; pv=0.0; vol=0.0
    for h,l,c,v in zip(highs,lows,closes,volumes):
        typical=(h+l+c)/3.0; pv+=typical*v; vol+=v
        out.append(pv/vol if vol>0 else None)
    return out

def mfi(highs: Sequence[float], lows: Sequence[float], closes: Sequence[float], volumes: Sequence[float], period: int = 14):
    _same_length(highs,lows,closes,volumes)
    if period < 1: raise ValueError("period must be >= 1")
    tp=[(h+l+c)/3.0 for h,l,c in zip(highs,lows,closes)]
    pos=[0.0]*len(tp); neg=[0.0]*len(tp)
    for i in range(1,len(tp)):
        flow=tp[i]*volumes[i]
        if tp[i]>tp[i-1]: pos[i]=flow
        elif tp[i]<tp[i-1]: neg[i]=flow
    out: list[float | None]=[None]*len(tp)
    for i in range(period,len(tp)):
        p=sum(pos[i-period+1:i+1]); n=sum(neg[i-period+1:i+1])
        out[i]=100.0 if n==0 and p>0 else 50.0 if n==0 else 100.0-100.0/(1.0+p/n)
    return out
