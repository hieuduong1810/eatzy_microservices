# eatzy-sim — bộ mô phỏng dữ liệu cho Eatzy Advisor

Sinh dữ liệu thống nhất cho 15 quán, 2.000 khách, 60 tài xế từ 01/09/2026 đến hôm qua, ghi thẳng vào các CSDL của Eatzy
(tên cột đọc từ `information_schema`). Thiết kế: `docs/ai-advisor/03-du-lieu-va-mo-phong.md`.

```powershell
./run.ps1 backfill                       # dựng lại toàn bộ (xóa dữ liệu cũ trong các DB local)
./run.ps1 backfill --from 2026-09-01 --to 2026-09-07
./run.ps1 reset --confirm
```

Cần: Docker, MariaDB local (cổng 3307) đã được Flyway tạo bảng (mỗi service Java tự chạy migration khi khởi động trên DB trống). Python chạy trong container.

**An toàn:** lệnh `backfill` và `reset` xóa toàn bộ dữ liệu Eatzy trên máy chủ DB đó, nên chỉ chạy khi máy chủ có schema rỗng `eatzy_demo_marker`.
Với DB demo riêng của bạn, tạo dấu này một lần: `CREATE DATABASE eatzy_demo_marker;`. Không bao giờ tạo dấu này trên DB thật.

Trên macOS/Linux, `demo.sh` dựng cả backend trên một DB demo riêng (cổng 13337), không đụng tới DB trong `.env`:

```bash
tools/eatzy-sim/demo.sh build            # dựng image từ code hiện tại
tools/eatzy-sim/demo.sh generate live    # dữ liệu tới hôm qua, Cố vấn dùng ngày thật
tools/eatzy-sim/demo.sh generate report  # đúng khoảng ngày trong báo cáo, "hôm nay" của Cố vấn là 09/12/2026
tools/eatzy-sim/demo.sh check            # kiểm tra lại các quy tắc tiền và đơn
tools/eatzy-sim/demo.sh real             # quay về DB trong .env
```

Bộ dữ liệu trong báo cáo (64.800 đơn, 6.903 đánh giá) là khoảng 01/09 đến 08/12/2026:

```powershell
./run.ps1 backfill --from 2026-09-01 --to 2026-12-08
```

Ngày kết thúc phải khớp `ADVISOR_TODAY` (2026-12-09) trong `docker-compose.local.yml`. Số đơn phụ thuộc từng giờ thời tiết: Open-Meteo sửa lại số liệu cũ
thì số đơn cũng đổi. Muốn ra đúng con số trong báo cáo, cần tệp thời tiết của lần chạy đó, đặt vào thư mục `weather/` (xem `eatzy_sim/weather.py`).

**Nghiệp vụ ghép thêm sau khi mô phỏng** (`business.py`, `money.py`), không đổi số đơn, món, đánh giá hay doanh thu mà Cố vấn đọc:

- Phí giao tính theo đúng công thức của order-service; hoa hồng đọc từ `system_configuration` (`RESTAURANT_COMMISSION_RATE`, `DRIVER_COMMISSION_RATE`).
- Thanh toán COD, ví và VNPAY; mỗi đơn có đủ bút toán ví của khách, tài xế, quán và sàn như payment-service, kể cả nạp tiền, rút tiền và hoàn tiền.
- Mỗi đơn đã giao có một tài xế rảnh thật; tài xế đủ hồ sơ để bật nhận đơn; có đánh giá tài xế.
- Hai mã giảm giá còn hạn để đặt thử: `EATZY20` và `FREESHIP15`. Mười khách và mười tài xế đầu tiên có sẵn tiền trong ví.

`check` đếm số dòng sai của từng quy tắc; mọi dòng phải là 0.

**Đã làm:** quán/món/giá/giá vốn, thời tiết thật Open-Meteo, lịch (lễ, rằm, thi), nhu cầu NegBin theo giờ × thứ × thời tiết × uy tín × khuyến mãi,
chọn món logit có độ co giãn, hết hàng và nhu cầu bị che, vận hành (chế biến, tài xế, giao, hủy), voucher, review có khía cạnh đáp án,
trả lời của chủ quán, kho nguyên liệu (định mức khai báo lệch định mức thật ±10%, nhập hàng, kiểm kê, hủy, thất thoát), giờ mở cửa, ca nhân viên,
lượt xem theo giờ (kể cả lúc đóng cửa), kịch bản S1–S14 (S10: lịch bóng đá tự đặt, 23 trận, nạp vào `eatzy_ai_db.event` như dữ liệu công khai). Đáp án ẩn ở schema `eatzy_sim_db`.

**Chưa làm / khác thiết kế:** văn bản review sinh bằng mẫu (không gọi LLM); chưa có 25 quán nền; lịch bóng đá S10 là lịch tự đặt (không phải lịch thật); S11 chỉ Gà rán A bán hai loại món có xu hướng; lịch rằm/mùng 1 là xấp xỉ;
chưa có `counterfactual`, `sim daily/live`; tiêu hao nguyên liệu ghi gộp theo ngày (không theo từng đơn).
