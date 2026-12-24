<script lang="ts">
  import {
    createChart,
    CandlestickSeries,
    HistogramSeries,
    LineSeries,
    LineStyle,
    type IChartApi,
    type IPriceLine,
    type ISeriesApi,
    type UTCTimestamp
  } from 'lightweight-charts';
  import type { CandleDto, LevelsDto } from '../../lib/types';

  interface Props {
    candles: CandleDto[];
    levels?: LevelsDto | null;
    theme?: 'dark' | 'light';
    height?: number;
  }

  let { candles = [], levels = null, theme = 'dark', height = 270 }: Props = $props();

  let container: HTMLDivElement | undefined = $state();
  let showMa = $state(true);

  let chartReady = $state(false);
  let chart: IChartApi | null = null;
  let candleSeries: ISeriesApi<'Candlestick'> | null = null;
  let volSeries: ISeriesApi<'Histogram'> | null = null;
  let maSeries: ISeriesApi<'Line'> | null = null;
  let priceLines: IPriceLine[] = [];

  function toUtcSeconds(ts: string): UTCTimestamp | null {
    const d = new Date(ts.includes('T') ? ts : `${ts}T00:00:00Z`);
    if (Number.isNaN(d.getTime())) return null;
    return Math.floor(d.getTime() / 1000) as UTCTimestamp;
  }

  // 1) Create TradingView canvas ONCE when container mounts (never rebuild on data/MA20 change)
  $effect(() => {
    const el = container;
    if (!el) return;

    const c = createChart(el, {
      width: el.clientWidth || 340,
      height: 240,
      layout: {
        background: { color: 'transparent' },
        textColor: '#94a3b8',
        fontFamily: 'JetBrains Mono, monospace',
        fontSize: 10
      },
      grid: {
        vertLines: { color: 'rgba(255,255,255,0.04)' },
        horzLines: { color: 'rgba(255,255,255,0.05)' }
      },
      rightPriceScale: {
        borderVisible: false,
        scaleMargins: { top: 0.08, bottom: 0.22 }
      },
      timeScale: {
        borderVisible: false,
        timeVisible: false
      },
      crosshair: {
        vertLine: { color: 'rgba(56,189,248,0.35)', width: 1 },
        horzLine: { color: 'rgba(56,189,248,0.35)', width: 1 }
      }
    });

    const cs = c.addSeries(CandlestickSeries, {
      upColor: '#10b981',
      downColor: '#f43f5e',
      borderVisible: false,
      wickUpColor: '#10b981',
      wickDownColor: '#f43f5e'
    });

    const vs = c.addSeries(HistogramSeries, {
      priceFormat: { type: 'volume' },
      priceScaleId: 'vol'
    });
    c.priceScale('vol').applyOptions({
      scaleMargins: { top: 0.82, bottom: 0 }
    });

    const ms = c.addSeries(LineSeries, {
      color: '#38bdf8',
      lineWidth: 1,
      priceLineVisible: false,
      lastValueVisible: false
    });

    chart = c;
    candleSeries = cs;
    volSeries = vs;
    maSeries = ms;
    chartReady = true;

    const ro = new ResizeObserver((entries) => {
      const w = entries[0]?.contentRect.width;
      if (w && w > 0) c.applyOptions({ width: w });
    });
    ro.observe(el);

    return () => {
      ro.disconnect();
      chartReady = false;
      priceLines = [];
      candleSeries = null;
      volSeries = null;
      maSeries = null;
      chart = null;
      c.remove();
    };
  });

  // 2) Lightweight theme/height update in-place
  $effect(() => {
    if (!chartReady || !chart) return;
    const isLight = theme === 'light';
    chart.applyOptions({
      height,
      layout: { textColor: isLight ? '#475569' : '#94a3b8' },
      grid: {
        vertLines: { color: isLight ? 'rgba(15,23,42,0.05)' : 'rgba(255,255,255,0.04)' },
        horzLines: { color: isLight ? 'rgba(15,23,42,0.06)' : 'rgba(255,255,255,0.05)' }
      }
    });
  });

  // 3) Lightweight series data & price lines update in-place
  $effect(() => {
    if (!chartReady || !chart || !candleSeries || !volSeries || !maSeries) return;

    const seen = new Set<number>();
    const ohlc: Array<{ time: UTCTimestamp; open: number; high: number; low: number; close: number }> = [];
    const vols: Array<{ time: UTCTimestamp; value: number; color: string }> = [];
    const ma20: Array<{ time: UTCTimestamp; value: number }> = [];

    for (const c of candles) {
      const t = toUtcSeconds(c.timestamp);
      if (t == null || seen.has(t)) continue;
      if (c.open == null || c.high == null || c.low == null || c.close == null || c.close <= 0) continue;
      seen.add(t);
      ohlc.push({ time: t, open: c.open, high: c.high, low: c.low, close: c.close });
      vols.push({
        time: t,
        value: Math.max(0, c.volume ?? 0),
        color: c.close >= c.open ? 'rgba(16,185,129,0.28)' : 'rgba(244,63,94,0.28)'
      });
      if (c.sma20 && c.sma20 > 0) {
        ma20.push({ time: t, value: c.sma20 });
      }
    }

    ohlc.sort((a, b) => a.time - b.time);
    vols.sort((a, b) => a.time - b.time);
    ma20.sort((a, b) => a.time - b.time);

    candleSeries.setData(ohlc);
    volSeries.setData(vols);
    maSeries.setData(showMa ? ma20 : []);

    for (const pl of priceLines) {
      candleSeries.removePriceLine(pl);
    }
    priceLines = [];

    if (levels?.tp2 && levels.tp2 > 0) {
      priceLines.push(
        candleSeries.createPriceLine({
          price: levels.tp2,
          color: 'rgba(16,185,129,0.6)',
          lineWidth: 1,
          lineStyle: LineStyle.Dotted,
          title: 'TP2'
        })
      );
    }
    if (levels?.tp1 && levels.tp1 > 0) {
      priceLines.push(
        candleSeries.createPriceLine({
          price: levels.tp1,
          color: '#10b981',
          lineWidth: 1,
          lineStyle: LineStyle.Dashed,
          title: 'TP1'
        })
      );
    }
    if (levels?.entryPullbackMa20 && levels.entryPullbackMa20 > 0) {
      priceLines.push(
        candleSeries.createPriceLine({
          price: levels.entryPullbackMa20,
          color: '#38bdf8',
          lineWidth: 1,
          lineStyle: LineStyle.Dashed,
          title: 'ENTRY'
        })
      );
    }
    if (levels?.sl1xAtr && levels.sl1xAtr > 0) {
      priceLines.push(
        candleSeries.createPriceLine({
          price: levels.sl1xAtr,
          color: '#f43f5e',
          lineWidth: 1,
          lineStyle: LineStyle.Dashed,
          title: 'SL'
        })
      );
    }

    chart.timeScale().fitContent();
  });
</script>

<div class="relative w-full">
  <div bind:this={container} class="w-full" style="height:{height}px;touch-action:pan-y"></div>
  <button
    type="button"
    onclick={() => (showMa = !showMa)}
    class="mono absolute left-2 top-2 z-10 rounded-md px-2 py-0.5 text-[10px] font-bold transition-colors cursor-pointer {showMa
      ? 'bg-[var(--info-bg)] text-[var(--info)]'
      : 'bg-[var(--bg-subtle)] text-[var(--text-muted)]'}"
  >
    MA20
  </button>
</div>
