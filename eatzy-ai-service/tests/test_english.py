"""Bản tiếng Anh của Advisor: đủ mã vấn đề, câu chữ dựng từ số liệu, và không còn chữ Việt ngoài tên riêng."""
import re
import unittest
from unittest import mock

from advisor import chat, english, menu, playbook
from advisor.llm import critic

VIETNAMESE = re.compile(r"[ăâđêôơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]", re.I)
ALERT = dict(code="LATE", label="Giao trễ", severity="high", recent_rate=0.2, baseline_rate=0.05, n_recent=40, n_mentions=8, first_seen="2026-12-01", causes=[], actions=["Chuẩn bị sẵn"], check=[])
ORDER = dict(ingredient_id=5, name="Ga", unit="g", on_hand=1500.0, days_left=0.5, lead_time_days=1, order_cutoff="20:00", suggest_order_qty=3000.0, est_cost=300000, supplier="NCC")
ACTIONS = [
    dict(key="review:LATE", title="x", detail="x", facts={k: ALERT[k] for k in ("n_mentions", "n_recent", "recent_rate", "baseline_rate", "first_seen")}, suggestions=[], checks=[]),
    dict(key="variance:5", title="x", detail="x", facts=dict(name="Ga", avg_rate_last2=0.09, baseline_rate=0.03), evidence=[], suggestions=[]),
    dict(key="order:5", title="x", detail="x", evidence=ORDER, suggestions=[]),
    dict(key="promo:1", title="x", detail="x", evidence=dict(name="Bun", discount_pct=10, epsilon=-2.1, ci=[-2.8, -1.4], delta_profit=62000, delta_profit_worst=18000, date="2026-12-09"), suggestions=[]),
    dict(key="hours:6:11", title="x", detail="x", evidence=dict(dow=6, hour=11, views_per_week=124, est_orders_per_week=10.8, est_profit_per_week=286000), suggestions=[]),
    dict(key="menu:1", title="x", detail="x", facts=dict(name="Bun", qty=1124, contribution_margin=19800, avg_cm=25400), suggestions=[]),
]


class EnglishTests(unittest.TestCase):
    def test_du_ma_va_du_goi_y_nhu_so_tay(self):
        self.assertEqual(set(playbook.ISSUES), set(english.ISSUES))
        for code, w in english.ISSUES.items():
            for part in ("causes", "actions", "check"):
                self.assertEqual(len(playbook.ISSUES[code][part]), len(w[part]), (code, part))
            self.assertIsNone(VIETNAMESE.search(str(w)), code)

    def test_viec_can_lam(self):
        for a in ACTIONS:
            e = english.action(a)
            text = " ".join([e["title"], e["detail"], *e["suggestions"]]).replace("0đ", "0")
            self.assertNotEqual("x", e["title"], a["key"])
            self.assertIsNone(VIETNAMESE.search(text), text)
        self.assertEqual("1,500 g are left, enough for about 0.5 days. A delivery takes 1 days, order before 20:00. Suggested order: 3,000 g (~300,000đ).", english.action(ACTIONS[2])["detail"])
        self.assertEqual("x", ACTIONS[0]["title"])  # bản gốc giữ nguyên

    def test_ban_tin(self):
        b = dict(headline="x", narration="x", weather="x", weather_facts=dict(tmax=31.0, rain_mm=0.0), actions=ACTIONS, reviews=dict(summary={}, alerts=[ALERT], drafts=[dict(draft="Quán xin lỗi")]),
                 menu=dict(items=[dict(cls="Star", tip="x")]), hours=dict(missed=[], assumptions="x"), data_notes=[])
        e = english.briefing(b)
        self.assertEqual("6 things to look at, first: More reviews mention: late delivery", e["headline"])
        self.assertEqual("Forecast for today: up to 31°C, 0.0 mm of rain.", e["weather"])
        self.assertEqual("Late delivery", e["reviews"]["alerts"][0]["label"])
        self.assertEqual("Quán xin lỗi", e["reviews"]["drafts"][0]["draft"])  # khách đọc tiếng Việt
        self.assertEqual("x", b["menu"]["items"][0]["tip"])
        self.assertIsNone(english.briefing(dict(b, weather_facts=None))["weather"])

    def test_cau_hoi(self):
        ask = english.question
        self.assertEqual("chuan bi hom qua", ask("How many portions should we prepare today?"))
        self.assertEqual("chuan bi ngay mai", ask("What do I cook tomorrow?"))
        self.assertEqual("danh gia", ask("What are customers complaining about?"))
        self.assertTrue(ask("Which ingredients are running out?").startswith("nguyen lieu"))
        self.assertEqual("doanh thu tuan", ask("How is revenue this week, and what should we do?"))
        self.assertEqual("doanh thu thang", ask("How many orders last month?"))
        self.assertEqual("Doanh thu tuần này?", ask("Doanh thu tuần này?"))

    def test_tra_loi_theo_quy_tac(self):
        rows = iter([("a", dict(v=1234567, n=20), "2026-12-02 đến 2026-12-08"), ("b", dict(v=22, rejected=2), "2026-12-02 đến 2026-12-08")])
        with mock.patch.object(chat, "metric", side_effect=lambda *a: next(rows)):
            r = chat.answer(1, "A", "How is revenue this week?", "en")
        self.assertEqual("2026-12-02 to 2026-12-08: 1,234,567đ of revenue from 20 delivered orders; 22 orders in all, 2 declined or cancelled.", r["answer"])
        with mock.patch.object(chat.reviews, "alerts", return_value=[ALERT]), mock.patch.object(chat.reviews, "summary", return_value=dict(n=126, avg_rating=4.3, reply_rate=0.64)):
            r = chat.answer(1, "A", "What are customers complaining about?", "en")
        self.assertIn("126 reviews in the last 28 days, 4.3 stars on average, 64% answered.\n- Late delivery is mentioned more (20%, 5% before)", r["answer"])

    def test_phan_bien_hieu_don_vi_tieng_anh(self):
        facts = {"revenue_orders": {"revenue_vnd": 45231000, "rate": 0.24}}
        self.assertTrue(critic.verify("Revenue is about 45.2 million, 24 percent more", facts)["ok"])
        self.assertFalse(critic.verify("Revenue is about 46.2 million", facts)["ok"])
        self.assertTrue(critic.redact("Good.\nIt grew by 7%.", ["7"], [], english.REDACTED)[0].endswith(english.REDACTED))

    def test_goi_y_thuc_don(self):
        self.assertEqual({"Star", "Plowhorse", "Puzzle", "Dog"}, set(english.TIPS))
        self.assertTrue(callable(menu.matrix))

    def test_nguyen_lieu_chua_mon_nao_ban_thi_khong_ghi_so_ngay(self):
        new = dict(ORDER, name="Nam", days_left=None, suggest_order_qty=0.0)
        with mock.patch.object(chat.inventory, "purchasing", return_value=dict(items=[new])):
            self.assertEqual("- Nam: tồn 1.500 g", chat.answer(5, "Q", "tồn kho Nam")["answer"])
            self.assertNotIn("None", chat.answer(5, "Q", "How much Nam is in stock?", lang="en")["answer"])


if __name__ == "__main__":
    unittest.main()
