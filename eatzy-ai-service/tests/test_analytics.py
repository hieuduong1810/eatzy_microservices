"""Kiểm thử các hàm phân tích thuần: chính sách chuẩn bị (newsvendor), khuyến mãi, gợi ý nhập và lời bản tin. Không cần cơ sở dữ liệu.
Chạy: docker exec eatzy-ai-service python -m unittest tests.test_analytics -v"""
import unittest
from datetime import date
from unittest import mock

import pandas as pd

from advisor import briefing, config, data, forecast, hours, inventory, pricing
from advisor.llm import LLMError
from advisor.llm.fake import FakeClient


class Newsvendor(unittest.TestCase):
    def test_ti_le_toi_han(self):
        _, cu, co, cr = forecast.newsvendor(20, 0.1, price=50_000, cost=20_000, salvage=0.5)
        self.assertEqual((30_000, 10_000), (cu, co))
        self.assertAlmostEqual(0.75, cr)

    def test_lai_cao_thi_chuan_bi_nhieu_hon_trung_vi(self):
        cao, *_ = forecast.newsvendor(20, 0.1, price=50_000, cost=15_000, salvage=0)
        thap, *_ = forecast.newsvendor(20, 0.1, price=50_000, cost=40_000, salvage=0)
        self.assertGreater(cao, 20)
        self.assertLess(thap, 20)

    def test_ban_lo_khong_chia_cho_khong(self):
        q, cu, _co, cr = forecast.newsvendor(20, 0.1, price=10_000, cost=30_000, salvage=1)
        self.assertEqual(1.0, cu)
        self.assertTrue(0 < cr < 1)
        self.assertGreaterEqual(q, 0)

    def test_dung_phan_vi_cua_phan_phoi_da_du_bao(self):
        """Gà sốt cay: P10/P50/P90 = 14/24/37, tỷ lệ tới hạn 0,69. Nội suy thẳng giữa ba mức cho 31 phần; phân vị đúng thấp hơn."""
        q, _cu, _co, cr = forecast.newsvendor(25, 0.1, price=65_000, cost=20_200, salvage=0)
        self.assertEqual([14, 24, 37], [forecast._nb_ppf(a, 25, 0.1) for a in forecast.QS])
        self.assertAlmostEqual(0.69, cr, places=2)
        self.assertEqual(29, q)


class DemandTable(unittest.TestCase):
    def test_don_cua_hom_nay_khong_lam_lech_du_bao(self):
        """Bán 20 phần hôm qua, mới 1 phần sáng nay: bảng nhu cầu chỉ có hôm qua."""
        d1, d2 = date(2026, 12, 8), date(2026, 12, 9)
        sales = pd.DataFrame(dict(day=[d1, d2], dish_id=[1, 1], qty=[20, 1], price=[50_000, 50_000], orders=[18, 1]))
        snaps = pd.DataFrame(dict(day=[d1], dish_id=[1], open_qty=[20], sold_qty=[20], soldout_hour=[18], close_qty=[0]))
        hdr = pd.DataFrame(dict(day=[d1, d1, d2], order_status=["DELIVERED"] * 3, hour=[11, 18, 23]))
        ds = pd.DataFrame(dict(dish_id=[1], name=["Gà"], price=[50_000], cost_price=[20_000], perishability=["HIGH"], salvage_rate=[0], dish_type=["ga"]))
        with mock.patch.object(config, "TODAY", "2026-12-09"), mock.patch.object(data, "daily_sales", return_value=sales), \
                mock.patch.object(data, "snapshots", return_value=snaps), mock.patch.object(data, "order_headers", return_value=hdr), \
                mock.patch.object(data, "dishes", return_value=ds):
            t = data.demand_table(1)
        self.assertEqual([d1], list(t["day"]))
        # hết hàng lúc 18h: hôm qua đã qua 3/4 lượng đơn trong ngày; đơn 23h của hôm nay không được đổi tỷ lệ này
        self.assertAlmostEqual(20 / 0.75, float(t["demand"].iloc[0]))


class ShiftCost(unittest.TestCase):
    def test_chi_tinh_ca_dang_truc(self):
        ca = pd.DataFrame([dict(start_time="10:30", end_time="14:00", headcount=2, hourly_wage=28_000)] * 7
                          + [dict(start_time="17:00", end_time="22:00", headcount=1, hourly_wage=24_000)] * 7)
        c = hours.shift_cost_by_hour(ca)
        self.assertAlmostEqual(28_000, c[10])   # trực nửa giờ
        self.assertAlmostEqual(56_000, c[12])
        self.assertAlmostEqual(24_000, c[18])
        self.assertNotIn(15, c)                 # giữa hai ca: không có ai trực

    def test_ca_qua_dem(self):
        c = hours.shift_cost_by_hour(pd.DataFrame([dict(start_time="22:00", end_time="00:30", headcount=1, hourly_wage=20_000)] * 7))
        self.assertAlmostEqual(20_000, c[23])
        self.assertAlmostEqual(10_000, c[0])


class PromoIdeas(unittest.TestCase):
    def ideas(self, eps, lo, hi, reliable=True, q50=20.0, price=50_000, cost=15_000):
        el = pd.DataFrame([dict(dish_id=1, name="A", epsilon=eps, ci_low=lo, ci_high=hi, reliable=reliable, method="own")])
        fc = pd.DataFrame([dict(dish_id=1, name="A", date=date(2026, 12, 9), q50=q50, price=price, cost=cost, perishability="HIGH")])
        hist = pd.DataFrame([dict(dish_id=1, day=date(2026, 11, d), demand=20.0) for d in range(1, 29)])
        with mock.patch.object(pricing, "elasticities", return_value=el), mock.patch.object(pricing.data, "demand_table", return_value=hist):
            return pricing.promo_ideas(1, fc)

    def test_cau_co_gian_manh_thi_de_xuat_va_khong_lo_o_truong_hop_xau(self):
        out = self.ideas(-3.0, -3.4, -2.6)
        self.assertEqual(1, len(out))
        self.assertGreater(out[0]["delta_profit"], 0)
        self.assertGreaterEqual(out[0]["delta_profit_worst"], 0)

    def test_cau_it_co_gian_thi_khong_giam_gia(self):
        self.assertEqual([], self.ideas(-0.6, -0.9, -0.3))

    def test_khoang_tin_cay_rong_thi_khong_de_xuat(self):
        self.assertEqual([], self.ideas(-3.0, -5.0, -0.5))  # cận ít co giãn nhất làm lỗ

    def test_chua_du_du_lieu_thi_khong_de_xuat(self):
        self.assertEqual([], self.ideas(-3.0, -3.4, -2.6, reliable=False))

    def test_nhu_cau_dang_cao_thi_giu_gia(self):
        self.assertEqual([], self.ideas(-3.0, -3.4, -2.6, q50=30.0))


class Purchasing(unittest.TestCase):
    def plan(self, on_hand, **kw):
        ing = dict(ingredient_id=5, name="Gà", unit="g", unit_cost=100, shelf_life_days=3, pack_size=1000, min_order_qty=2000, safety_days=1, supplier="NCC", lead_time_days=1,
                   order_cutoff_time="20:00", on_hand=on_hand) | kw
        bom = pd.DataFrame([dict(dish_id=1, ingredient_id=5, qty_per_portion=100, waste_pct=0.0)])
        fc = pd.DataFrame([dict(date=date(2026, 12, d), dish_id=1, recommended_qty=10.0, q50=9.0) for d in (9, 10, 11)])
        with mock.patch.object(inventory, "ingredients", return_value=pd.DataFrame([ing])), mock.patch.object(inventory, "bom", return_value=bom):
            return inventory.purchasing(1, fc)["items"][0]

    def test_dat_theo_goi_va_du_muc_tieu(self):
        it = self.plan(on_hand=500)  # cần 1.000 g/ngày x 3 ngày = 3.000, thiếu 2.500, làm tròn lên gói 1.000
        self.assertEqual((1000.0, 3000.0, 0.5, True), (it["daily_need"], it["suggest_order_qty"], it["days_left"], it["urgent"]))
        self.assertEqual(300_000, it["est_cost"])

    def test_dat_khong_duoi_muc_toi_thieu(self):
        self.assertEqual(2000.0, self.plan(on_hand=2800)["suggest_order_qty"])

    def test_du_hang_thi_khong_dat_va_bao_ton_du(self):
        it = self.plan(on_hand=9000)
        self.assertEqual((0.0, False, True), (it["suggest_order_qty"], it["urgent"], it["overstock_risk"]))


class Narrate(unittest.TestCase):
    B = dict(headline="2 việc cần xem, ưu tiên: Đặt thêm Gà", weather="Dự báo hôm nay: tối đa 31°C, mưa 0.0 mm.", actions=[dict(title="Đặt thêm Gà", detail="Tồn 500 g đủ khoảng 0.5 ngày.")])

    def test_khong_co_khoa_thi_dung_cau_dung_san(self):
        with mock.patch.object(config, "GEMINI_KEY", None):
            self.assertEqual(self.B["headline"] + ".", briefing.narrate(self.B))

    def test_loi_llm_dung_so_thi_giu(self):
        self.assertEqual("Gà chỉ còn 500 g, bạn nên đặt thêm sớm.", briefing.narrate(self.B, FakeClient(["Gà chỉ còn 500 g, bạn nên đặt thêm sớm."])))

    def test_llm_bia_so_thi_bo(self):
        self.assertEqual(self.B["headline"] + ".", briefing.narrate(self.B, FakeClient(["Hôm nay bạn sẽ lãi thêm 700.000đ."])))

    def test_llm_loi_thi_khong_lam_hong_ban_tin(self):
        class Loi:
            def generate(self, *a, **k):
                raise LLMError("x")
        self.assertEqual(self.B["headline"] + ".", briefing.narrate(self.B, Loi()))


if __name__ == "__main__":
    unittest.main()
