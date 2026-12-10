# SahamBot Offline Quant-ML Research Lab (Fase 1+)

Folder ini terpisah sepenuhnya dari `backend/Dockerfile` agar runtime produksi di **Fly.io (1 GB RAM)** tetap super ringan tanpa dependensi ML berat (PyTorch/CatBoost/Optuna).

## Arsitektur Anti-Leakage
- **`research/features.py`**: Pembuat fitur *strictly Point-in-Time* (semua input di-slice `<= as_of`) + normalisasi peringkat *cross-sectional* per tanggal (`cs_rank_*`). Menggunakan pure stdlib Python agar identik antara training offline dan shadow inference di Fly.io (*zero train/serve skew*).
- **`research/validation.py`**: Implementasi *Purged K-Fold*, *Combinatorial Purged CV (CPCV)* dengan purge 28 hari kalender + embargo 7 hari, *Cross-Sectional Spearman RankIC/ICIR*, *Brier Score*, *ECE*, kalibrasi *Isotonic PAVA*, *Rolling Conformal Prediction*, *Deflated Sharpe Ratio (DSR)*, *Probability of Backtest Overfitting (PBO)*, dan *Promotion Gate*.
- **`research/train_meta_model.py`**: Pipeline training end-to-end berbasis Triple-Barrier `exit_partial` (selaras 1-to-1 dengan `backend/alpha/exit_replay.py`: fee 0.45% + 1 tick BEI + SL-first) yang mengekspor *Shadow Model Bundle* ber-SHA256 (`manifest.json` + `lgb_meta_v2.txt`).

## Cara Menjalankan (Google Colab / Kaggle / PC Lokal)

```bash
# 1. Install dependensi riset (hanya di Colab/Kaggle/PC lokal, JANGAN di Fly.io)
pip install -r research/requirements-research.txt

# 2. (Opsional) Backfill OHLCV 5 tahun & sinyal historis v1 ke alpha.db lokal
cd backend && python -c "
from alpha.market_data import refresh_universe
from idx_universe import IDX_UNIVERSE
tickers = [t for t, m in IDX_UNIVERSE.items() if m.get('isSyariah')][:120]
print(refresh_universe(tickers, period='5y', sleep_s=0.3))
" && cd ..

# 3. Latih Meta-Labeler + evaluasi Purged CV & Promotion Gate
python -m research.train_meta_model \
  --db backend/data/alpha.db \
  --out research/artifacts/shadow_v2 \
  --splits 5 \
  --threshold 0.55
```

## Aturan Promosi ke Shadow Mode (Fase 2)
Model hanya boleh dipasang di router shadow Fly.io apabila `manifest.json -> promotion_gate.passed == true` (RankIC OOS ≥ 0.05, Brier Score mengalahkan baseline v1, Net Expectancy mengalahkan v1, dan PBO < 25%).
