"""Kiểm thử không cần cơ sở dữ liệu.  Chạy: docker exec eatzy-ai-service python -m unittest discover -s tests -v"""
import unittest
from unittest import mock

import pandas as pd
from fastapi import HTTPException

from advisor import auth, menu, reviews


class AnalyzeText(unittest.TestCase):
    def issues(self, text, rating=3, dishes=()):
        return reviews.analyze_text(text, rating, dishes)[0]

    def test_dat_mon_khong_phai_gia_dat(self):
        for text in ("Gia đình mình đặt khá thường xuyên.", "Gà phô mai thiếu món mình đặt"):
            self.assertNotIn("EXPENSIVE", self.issues(text), text)

    def test_gia_dat(self):
        for text in ("giá hơi cao", "món này hơi đắt", "mắc quá"):
            self.assertIn("EXPENSIVE", self.issues(text), text)

    def test_phu_dinh(self):
        self.assertNotIn("TOO_SALTY", self.issues("canh không mặn, vừa miệng", 5))

    def test_ten_mon_khong_phai_loi_che(self):
        self.assertNotIn("TOO_SALTY", self.issues("xôi mặn ngon", 5, ("xoi man",)))

    def test_sot_do(self):
        self.assertIn("SAUCE_SPILL", self.issues("mở ra thấy sốt đổ lem nhem"))


class Combos(unittest.TestCase):
    def run_combos(self, baskets):
        items = pd.DataFrame([dict(order_id=o, dish_id=d) for o, basket in enumerate(baskets) for d in basket])
        dishes = pd.DataFrame(dict(dish_id=[1, 2, 3], name=["A", "B", "C"]))
        with mock.patch.object(menu.data, "order_items", return_value=items), mock.patch.object(menu.data, "dishes", return_value=dishes):
            return menu.combos(1)

    def test_chi_goi_y_cap_that_su_di_cung_nhau(self):
        out = self.run_combos([[1, 2]] * 5 + [[3]] * 5)
        self.assertEqual([["A", "B"]], [c["items"] for c in out])

    def test_bo_cap_lift_thap(self):
        # A và B đều phổ biến nhưng đi cùng nhau đúng bằng ngẫu nhiên (lift = 1)
        self.assertEqual([], self.run_combos([[1, 2], [1], [2], [3]]))


class TenantIsolation(unittest.TestCase):
    def test_thieu_token(self):
        with self.assertRaises(HTTPException) as e:
            auth.current_restaurant(None)
        self.assertEqual(401, e.exception.status_code)

    def test_quan_lay_theo_chu_so_huu_trong_token(self):
        rows = pd.DataFrame([dict(id=7, name="Quán A")])
        with mock.patch.object(auth, "current_user", return_value={"user": {"id": 42}}), \
                mock.patch.object(auth.db, "q", return_value=rows) as q:
            self.assertEqual(7, auth.current_restaurant("Bearer x")["restaurant_id"])
        self.assertEqual({"u": 42}, q.call_args.kwargs)

    def test_quan_ly_dung_co_van_cua_quan_minh(self):
        rows = pd.DataFrame([dict(id=7, name="Quán A")])
        with mock.patch.object(auth, "current_user", return_value={"user": {"id": 42}}), \
                mock.patch.object(auth.db, "q", side_effect=[pd.DataFrame(), rows]) as q:
            self.assertEqual(7, auth.current_restaurant("Bearer x")["restaurant_id"])
        self.assertIn("s.active=1 and s.role='MANAGER'", q.call_args.args[0])

    def test_khong_so_huu_quan(self):
        with mock.patch.object(auth, "current_user", return_value={"user": {"id": 1}}), \
                mock.patch.object(auth.db, "q", return_value=pd.DataFrame()):
            with self.assertRaises(HTTPException) as e:
                auth.current_restaurant("Bearer x")
        self.assertEqual(403, e.exception.status_code)


if __name__ == "__main__":
    unittest.main()
