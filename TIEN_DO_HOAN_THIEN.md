# Chốt đợt hoàn thiện Eatzy

Cập nhật **29/11/2026** · Nhánh `work/from-main` · **Đã commit local**: FE`44ae165`, backend`0aa9ef3` và tài liệu cập nhật tiếp theo. **Chưa push/deploy**.

**Đã kết thúc đợt hoàn thiện demo: C01–C06 và C08 đạt; C07 tạm gác theo yêu cầu. Không còn mục chức năng đang code dở trong gói đã chốt.** Đây là file theo dõi chính; bằng chứng kỹ thuật ở `build/review` local.

| Mục | Đã làm | Kết luận |
| --- | --- | --- |
| C01 — Rating | API ID/slug khớp DB; số review và bucket đúng; bỏ số giả ở trang quán/khách. Đã có test, image và browser. | **Đạt** |
| C02 — CRUD, hồ sơ, phiên | Browser CRUD món/options/danh mục khớp MariaDB; đăng ký/OTP, KYC phiên bản, voucher và logout đã thử. Hồ sơ cuối: 6 regression FE và 200 test backend đạt; API POST/PUT/đăng nhập lại và chống đổi chủ/quyền đạt. Browser tài khoản48 đã lưu lần đầu tên/ngày sinh/quê quán, reload giữ đúng, sửa lần hai thành công; logout rồi login18 không dùng lại hồ sơ48. | **Đạt** — đã chạy UI trên image customer29/11 với Auth mới. |
| C03 — Đơn/Saga và rating | COD/WALLET, hủy/từ chối, replay và quyết toán đã thử. UI giao66 đến cuối, đánh giá quán/tài xế4 sao, driver offline được dù revision2 chờ duyệt. Đơn67 timeout và68 hủy UI đều REFUNDED. Sau giao:25/25 bất biến DB đạt, không Saga pending. Rating quán tự cập nhật UI sau tạo/sửa/xóa:1,803/1,808/1,348giây. | **Đạt trong phạm vi demo**. Đã sửa thanh kéo chuyển bước, hiển thị Saga pending và thu nhập theo snapshot thay vì cấu hình hiện tại. |
| C04 — Realtime | Fixture STOMP/fanout hai replica, inbox, ownership, broker phục hồi và thu hồi phiên có bằng chứng. Browser customer/driver đã chat hai chiều, reload lịch sử, giữ bản nháp khi Communication dừng, reconnect/gửi lại và thay phiên driver không ảnh hưởng customer. Tọa độ giả lập đi qua Gateway và xuất hiện ở listener bản đồ customer. Đã sửa CONNECT đọc bù lịch sử và chống response cũ đè tin mới; browser nhận được tin sau lần kết nối mới. | **Đạt trong phạm vi demo**. Publish chưa phải server ACK; không tự phát lại tin; GPS dùng tọa độ mô phỏng, chưa nghiệm thu GPS thiết bị thật. |
| C05 — Báo cáo | UI và CSV11 dòng khớp DB:4 DELIVERED/7 REJECTED, GMV214.500đ, COD7/WALLET4; doanh thu món140.000đ/net112.000đ. Tỷ lệ hoàn thành36,4%/hủy63,6% đúng. Gỡ tăng trưởng giả. Dừng/khôi phục Interaction: lỗi/Thử lại hoạt động. 10 test report/export đạt. | **Đạt trong phạm vi demo**. Nguyên nhân504 cũ chưa xác định; AI không trong màn demo. |
| C06 — Seed và D6 | Seed8schema/8đơn có lịch sử hợp lệ; bỏ session/OTP/GPS, driverOFFLINE. Fresh import, backup/restore/restart và25bất biến đạt. Đã bổ sung3race: tranh driver, hủy/nhận, hủy/READY. README hướng dẫn nhập/chạy đã cập nhật. | **Đạt:** bộ OrderTransaction22/22 và ProfileOwnership10/10 tại mốc bổ sung race. Các số này **không bao gồm** thay đổi hồ sơ cá nhân cuối lượt. |
| C07 — Tải/điểm nghẽn | Có số đo và kết quả chưa đạt được giữ nguyên. | **Tạm gác theo yêu cầu**, không chạy thêm, không chứng nhận100/1.000người dùng. |
| C08 — Chốt bàn giao | Trước commit đã chạy đủ22script FE:139/139test đạt; typecheck5app và2 test mới OrderMapper đạt ở mốc nghiệm thu. Auth200 test liên quan ở mốc hồ sơ. Image/JAR đã chạy, checksum Order khớp; API66–68/CSV cuối đạt. Bản tổng hợp cho mobile ở`docs/FRONTEND_MOBILE_HANDOFF.md`. | **Đạt trong phạm vi demo**, đã commit local. Không tính đây là lần chạy mới toàn bộ Java suite hoặc audit sạch. Chưa push/deploy. |

## Kết quả cuối và môi trường

- Địa chỉ demo ở mốc nghiệm thu: FE customer3000/driver3001/restaurant3002; Gateway18880; MariaDB13327; Mailpit18025. Khi nghiệm thu stack đã healthy; trạng thái bật/tắt hiện tại tùy phiên chạy. Volume được giữ nguyên, không import/reset DB. Máy mới làm theo `README.md`; script`.ps1` dùng cho Windows.
- Đơn66: `DELIVERED/COMPLETED/PAID`, tổng53.000đ; tài xế15.300đ, quán28.000đ, nền tảng9.700đ. Driver17 có4trip, OFFLINE; món1 còn196. Đơn67/68 đã hủy và hoàn tiền; ví khách18 là1.938.500đ.
- Sửa cuối: API trả thu nhập từ snapshot ngay trước quyết toán; giữ URL/field hiện có. Bộ2test mapper, API66–68 và checksum JAR chạy thật đã đối chiếu.
- Máy từng thiếu RAM khi build2app cùng stack, Docker trả500. Đã phục hồi engine và build tuần tự khi stack demo dừng. Ubuntu WSL integration vẫn chưa dùng được Docker CLI ở lần kiểm tra cuối; PowerShell Docker hoạt động. Đây là vấn đề môi trường local riêng, không đánh dấu đã sửa integration.
- Không chạy helper khôi phục theo ID cũ; kiểm tra container/cổng thực tế trước khi test, không suy luận8080 luôn đang bật. Không còn bước nghiệm thu C02–C05 chờ duyệt công cụ.

Gói chuyển máy29/11 giữ riêng DB primary/demo/load và3volume Redis trong`build/database-transfer` (ngoài Git). Cả3dump đã import thử đủ8schema/64bảng và khớp mọi fingerprint dòng; Redis archive nạp thử được. Bản primary2.731dòng, demo5.266dòng, load10.154dòng; không nhập chồng các môi trường. README/script khôi phục nằm trong ZIP chuyển máy.

## Giới hạn giữ nguyên

VNPay/provider thật, mobile, HA và vận hành production thuộc đợt riêng. Node audit còn1high Zod3 (đường collection bị cảnh báo chưa được dùng trong form hiện tại); fullTrivyJavaDB từng timeout. Không tuyên bố audit sạch hoặc chứng nhận chịu tải. Seed lịch sử chỉ nhập vào DB demo riêng/trống, chứa DROP DATABASE cho8schema; không ghi đè DB hiện có.
