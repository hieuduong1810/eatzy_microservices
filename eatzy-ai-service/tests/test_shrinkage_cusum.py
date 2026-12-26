"""CUSUM trên tỷ lệ hao hụt (advisor/inventory.py): bắt bước nhảy ngay kỳ đầu, không báo khi chỉ nhiễu."""
import numpy as np

from advisor import inventory


def _noise(n, sd=0.01, seed=1):
    return list(np.random.default_rng(seed).normal(0.03, sd, n))


def test_cusum_quiet_series_not_flagged():
    assert inventory.cusum(_noise(14))["active"] is False


def test_cusum_detects_step_in_first_period():
    base = _noise(10)
    out = inventory.cusum(base + [0.03 + 0.08])
    assert out["active"] is True


def test_cusum_ignores_small_shift_below_practical_threshold():
    base = _noise(10)
    assert inventory.cusum(base + [0.03 + 0.02] * 3)["active"] is False


def test_cusum_needs_warmup():
    assert inventory.cusum([0.03, 0.03, 0.2])["active"] is False
