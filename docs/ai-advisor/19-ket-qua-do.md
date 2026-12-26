# 19. Kết quả đo (trên dữ liệu mô phỏng)

Lệnh: `docker exec eatzy-ai-service python -m eval.run_eval` (khoảng 40 phút trên máy hiện tại, vì có nhiều lần huấn luyện LightGBM). Kết quả ghi ở `eatzy-ai-service/eval/results.json`. Mọi con số đo trên **dữ liệu mô phỏng**, không phải dữ liệu thật.

## 0. Cấu hình đo và điều đã đổi so với lần đo trước (10/12/2026)

- **Dữ liệu đã sinh lại** ngày 23/12/2026 (cùng seed 2026, cùng 15 quán, 96 món, 2.000 khách, 60 tài xế, 01/09–08/12) vì cài thêm kịch bản S10 (bóng đá). Cùng một seed nhưng luồng số ngẫu nhiên đổi, nên **mọi số liệu đổi theo**, kể cả các hạng mục không liên quan S10. Bản sao lưu dữ liệu cũ: `.local/backup/sim-before-s10-*.sql`.
- Số lượng trước và sau khi sinh lại:

| Đại lượng | Trước | Sau |
|---|---|---|
| Đơn hàng | 64.448 | 64.800 |
| Dòng món trong đơn | 99.583 | 100.055 |
| Đánh giá | 6.978 | 6.903 |
| Giao dịch kho | 16.585 | 16.567 |
| Quán, món | 15, 96 | 15, 96 |
| Kịch bản ghi ở `sim_scenario` | 12 dòng | 16 dòng (thêm S10 cho 4 quán) |
| Sự kiện ở `eatzy_ai_db.event` | không có | 23 trận |

- Dự báo có thêm đặc trưng `match_imp` (độ lớn trận bóng trong ngày, 0 nếu không có). Do đó các số dự báo mới **không thể quy riêng** cho việc sinh lại dữ liệu hay cho đặc trưng mới; mục 3 đã tách riêng tác động của đặc trưng này bằng thí nghiệm có và không có.
- Phát hiện hao hụt đổi từ "hai kỳ kiểm kê gần nhất cùng cao" sang **CUSUM một phía** (mục 2). Tham số CUSUM chọn trên dữ liệu sinh lần trước, rồi đo lại trên dữ liệu sinh lại (cùng kịch bản S9, nhiễu khác).

## 1. Bảng tổng hợp

| Hạng mục | Trước (10/12) | Sau (23/12) | Đọc thế nào |
|---|---|---|---|
| Dự báo nhu cầu (WAPE, 15 quán, 14 ngày cuối) | mô hình 0,354; TB 7 ngày 0,358; cùng thứ 0,360 | mô hình 0,311; TB 7 ngày 0,326; cùng thứ 0,334 | Mô hình tốt hơn mốc đơn giản khoảng 4,6% so với TB 7 ngày (trước đây 1,1%). Không quy được cho một nguyên nhân (dữ liệu mới và đặc trưng bóng đá lẫn nhau) |
| Khoảng dự báo 80% | phủ 81,6% | phủ 87,0% | Khoảng hơi rộng (thừa tin cậy) |
| Chính sách chuẩn bị (newsvendor) | lãi +0,16%; bán 15.413 so với 15.135 phần | lãi **−1,17%**; bán 15.376 so với 15.036 phần | Bán thêm khoảng 2% số phần nhưng lãi kém hơn chính sách baseline. Không có bằng chứng chính sách này lợi hơn trên dữ liệu mô phỏng |
| Phát hiện sự cố qua đánh giá | S1 trễ 5 ngày, S3 6, S14 3; báo nhầm 3/150 quán-tuần | S1 trễ **9** ngày, S3 6, S14 4; báo nhầm 2/150 | S1 chậm hơn rõ do nhiễu của dữ liệu mới. Cỡ mẫu nhỏ (3 sự cố), không kết luận về xu hướng |
| Độ co giãn giá | 8/96 món đủ tin cậy (MAE 0,33); 50 món ước lượng được MAE 1,68 | 4/96 đủ tin cậy (MAE 0,075; CI 90% phủ 100% của 4 món); 50 món ước lượng được MAE 1,27 | Rất ít món đủ tin cậy, 4 món là mẫu quá nhỏ để nói về độ chính xác |
| Trích vấn đề từ đánh giá | 5.881 câu: P 1,00, R 0,91, F1 0,95 | 5.812 câu: P 1,00, R 0,89, F1 0,94 | Văn bản do mẫu sinh ra nên là cận trên |
| Thời tiết có giúp dự báo? | không cải thiện đo được (tốt hơn 0,12%; 6/15 quán) | WAPE 0,3253 so với 0,3339: tốt hơn **2,59%** (CI 95% 0,48–4,9; 8/15 quán) | Cải thiện nhỏ, không đều; chi tiết ở mục 1b |

## 1b. Thời tiết (CH1), đo lại ngày 24/12/2026

Lệnh: `python -m eval.run_weather_ablation --workers 3` (khoảng 8 phút, chạy song song theo quán). Ba khoảng 14 ngày cuối, 15 quán, hai mô hình chỉ khác 4 cột thời tiết. Khoảng tin cậy bootstrap theo quán.

| Nhóm | Dòng | Có thời tiết | Không có | Cải thiện |
|---|---|---|---|---|
| Tất cả | 4.032 | 0,3253 | 0,3339 | 2,59% (CI 95% 0,48–4,9) |
| Ngày khô (< 1 mm) | 1.536 | 0,3241 | 0,3297 | 1,68% |
| Ngày mưa (≥ 5 mm) | 672 | 0,3334 | 0,3406 | 2,10% |
| 24/11–08/12 | | 0,2968 | 0,3138 | 5,41% |
| 10/11–24/11 | | 0,3407 | 0,3412 | 0,17% |
| 27/10–10/11 | | 0,3385 | 0,3469 | 2,44% |

Đọc thế nào: có cải thiện nhưng nhỏ, chỉ 8/15 quán tốt lên và dao động mạnh giữa ba khoảng. Phép đo dùng thời tiết **đã xảy ra**, không phải dự báo thời tiết, nên là cận trên. Không có ngày nào từ 34°C trở lên. Kết luận khác với bộ dữ liệu cũ (0,12%), tức nhạy với bộ dữ liệu.

## 2. Hao hụt kho (S9): CUSUM so với luật hai kỳ

Kịch bản S9: Gà rán A thất thoát 8% đùi gà và ức gà ngoài định mức từ thứ Hai 23/11. Kiểm kê mỗi Chủ nhật, nên mốc kiểm kê đầu tiên có dấu hiệu là 29/11 (trễ tối thiểu 6 ngày).

Phương pháp mới (`advisor/inventory.py`, hàm `cusum`): với mỗi nguyên liệu, lấy tỷ lệ hao hụt từng kỳ giữa hai lần kiểm kê; mức nền và độ lệch chuẩn của kỳ i là trung vị và MAD (nhân 1,4826) của các kỳ trước nó; cộng dồn `C = max(0, C + z − 0,5)`; báo khi `C > 5` và kỳ cuối cao hơn mức nền ít nhất 3 điểm phần trăm. Có 6 kỳ khởi động, sàn độ lệch chuẩn 0,01. Luật cũ vẫn giữ (`method="two_period"`) để so sánh.

| Chỉ số | Luật hai kỳ (cũ) | CUSUM (mới) |
|---|---|---|
| Đùi gà báo lần đầu | 06/12 (trễ 13 ngày) | **29/11 (trễ 6 ngày)** |
| Ức gà (cũng bị thất thoát) | không báo | không báo |
| Báo nhầm, quét mọi Chủ nhật 18/10–06/12, 708 chuỗi-tuần | 3 (com_g/Trứng, pizza_e/Hộp giấy, pizza_e/Phô mai) | 1 (com_a/Nước mắm) |
| Số cờ ở quán khác vào 08/12 (trạng thái cuối, như lần đo đầu) | 0 | 0 |

Độ nhạy khi **cộng giả** thêm hao hụt vào 81 chuỗi của các quán khác từ kỳ thứ 9 (tỷ lệ bắt được; số kỳ kiểm kê trễ trung bình):

| Hao hụt thêm | Luật hai kỳ | CUSUM |
|---|---|---|
| +4% | 56,8%; trễ 1,33 kỳ | 85,2%; trễ 1,43 kỳ |
| +6% | 100%; trễ 0,98 | 93,8%; trễ 0,59 |
| +8% | 100%; trễ 0,95 | 95,1%; trễ 0,30 |
| +12% | 100%; trễ 0,94 | 97,5%; trễ 0,11 |

Đọc thế nào, kể cả điểm không có lợi:
- CUSUM rút độ trễ S9 từ 13 xuống 6 ngày và giảm báo nhầm, nhưng **chỉ bắt được 1 trong 2 nguyên liệu** bị thất thoát. Ức gà có tỷ lệ hao hụt nền thấp và mức tăng chỉ khoảng 2,6 điểm phần trăm, thấp hơn ngưỡng ý nghĩa thực tế 3 điểm. Hạ ngưỡng xuống 2 điểm với sàn nhiễu 0,004–0,006 bắt được ức gà nhưng báo nhầm tăng từ 1 lên 6–16 trên 609 chuỗi-tuần.
- Ở mức hao hụt 6% trở lên luật hai kỳ cũ bắt được 100% chuỗi, còn CUSUM 94–98%. CUSUM chỉ hơn rõ ở mức 4% và về độ trễ.
- Chu kỳ kiểm kê hằng tuần quyết định độ trễ tối thiểu. Chưa thử kiểm kê dày hơn trong mô phỏng (kiểm kê hằng ngày không thực tế với quán nhỏ).
- Tham số `h` và ngưỡng chênh được chọn bằng lưới (h 4–6, sàn nhiễu, ngưỡng chênh) trên dữ liệu lần sinh trước; kết quả trên dữ liệu sinh lại (1 báo nhầm, bắt Đùi gà ở kỳ đầu) cho thấy lựa chọn không quá khớp riêng một mẫu, nhưng vẫn chỉ là một kịch bản S9.

## 3. Sự kiện bóng đá (S10)

Kịch bản: lịch bóng đá **tự đặt** (không lấy được lịch thật từ football-data.org vì không có khóa), 23 trận gồm tối thứ Bảy 20:00, Chủ nhật 19:30 và 4 trận ngày thường, độ lớn 1–3. Hiệu ứng ẩn: Gà rán A, Pizza, Ăn vặt Cổng Trường, Bánh tráng Út Mập có đơn tăng 20/27/35% trong khung [−60, +120] phút quanh giờ đá, giảm còn 90% trong 15 phút trước giờ đá; Cơm văn phòng và các quán khác không đổi. Lịch trận nạp vào `eatzy_ai_db.event` (source `SIMULATED`); mô hình chỉ thấy lịch, không thấy mức tăng.

Thí nghiệm có và không có đặc trưng `match_imp` (WAPE, 3 khoảng 14 ngày cuối, mô hình giống hệt, chỉ khác cột này):

| Nhóm quán | Dòng | WAPE có sự kiện | WAPE không có | Cải thiện tương đối |
|---|---|---|---|---|
| 4 quán chịu ảnh hưởng, mọi ngày | 1.008 | 0,3499 | 0,3526 | 0,76% |
| 4 quán chịu ảnh hưởng, ngày có trận | 264 | 0,3394 | 0,3410 | 0,46% |
| 4 quán chịu ảnh hưởng, ngày không trận | 744 | 0,3546 | 0,3578 | 0,89% |
| 11 quán khác, mọi ngày | 3.024 | 0,3163 | 0,3160 | −0,09% |

Kết luận trung thực: đặc trưng sự kiện **không cải thiện dự báo một cách đo được** (dưới 1%, ngay cả ở ngày không có trận cũng "tốt hơn" 0,89%, nghĩa là chênh lệch này là nhiễu). Lý do hợp lý: hiệu ứng nằm ở 3 giờ buổi tối còn dự báo tính theo ngày, nên mức tăng trên cả ngày chỉ khoảng 5–8%, nhỏ so với sai số 31–35%.

Hiệu ứng thực nhận được trong số đơn của khung [giờ đá−1h, giờ đá+2h], so với cùng khung giờ và cùng thứ ở các tối không có trận (trong ±6 tuần):

| Độ lớn | Số trận | 4 quán chịu ảnh hưởng | Số trận | 2 quán đối chứng (com_g, com_b) | Kỳ vọng từ đáp án ẩn |
|---|---|---|---|---|---|
| 1 | 20 | 0,96 | 10 | 0,90 | khoảng 1,14 |
| 2 | 32 | 1,15 | 16 | 0,71 | khoảng 1,20 |
| 3 | 16 | 1,24 | 8 | 1,12 | khoảng 1,25 |

Chỉ độ lớn 3 khôi phục đúng mức tăng ẩn. Độ lớn 1 và 2 bị lấn át bởi nhiễu: quán đối chứng (không có hiệu ứng) dao động từ 0,71 đến 1,12, nên chưa thể dùng các tỷ lệ này để kết luận độ lớn hiệu ứng. Đề xuất phân tích hiệu ứng theo giờ với khoảng tin cậy bootstrap (doc 16 mục 2.2) chưa làm.

## 4. Bù nhu cầu bị che do hết hàng (S4)

So sánh nhu cầu ước lượng có bù và không bù (doanh số thô) với nhu cầu thật = bán + nhu cầu bị mất (`sim_lost_demand`). Chỉ xét các ô (ngày, món) có hết hàng trong ngày.

| Phạm vi | Số ô | Sai số tuyệt đối mỗi ô (không bù → có bù) | Lệch so với nhu cầu thật (không bù → có bù) |
|---|---|---|---|
| Cả 15 quán | 5.055 | 3,98 → **2,57** | −24,0% → +6,3% |
| Trà sữa Mây Xanh, hai đợt nắng nóng S4 | 75 | 5,59 → **2,42** | −20,8% → −1,7% |

Dự báo huấn luyện trên nhu cầu có bù và không bù, chấm với nhu cầu thật (WAPE):

| Tập chấm | Không bù | Có bù | Thay đổi |
|---|---|---|---|
| Mọi dòng, 3 khoảng 14 ngày, 15 quán | 0,3279 | **0,3041** | tốt hơn 7,2% |
| Chỉ các dòng có hết hàng | 0,3622 | **0,2543** | tốt hơn 29,8% |
| Trà sữa Mây Xanh, tuần nắng nóng 12–18/10 (huấn luyện đến 11/10) | **0,1823** | 0,2278 | **kém hơn 25%** |

Đọc thế nào: bù nhu cầu sửa được độ lệch âm 24% của doanh số thô và giúp dự báo nhất quán trên toàn bộ dữ liệu. Nhưng ở đúng tuần S4 của Trà sữa Mây Xanh, mô hình có bù lại kém hơn mô hình không bù. Đây là một quán, một tuần (96 dòng), nên không đủ để kết luận; có thể do mô hình huấn luyện trên chuỗi đã bù của đợt nắng nóng tháng 9 chưa kịp hiệu chuẩn lại. Giới hạn của phép đo: khách gặp món hết có thể đổi sang món khác nên nhu cầu thật từng món là cận trên nhẹ.

## 5. Xu hướng loại món (S11)

Kịch bản: từ 26/10, độ hấp dẫn (logit) của `ga_sot_cay` tăng dần +0,5 và `ga_ran_truyen_thong` giảm dần −0,4 trong 6 tuần. **Chỉ Gà rán A bán hai loại này**, nên "toàn khu" thực chất là một quán, và chưa có hai quán nền bắt đầu bán gà sốt cay ngày 02/11 như thiết kế. Phân tích mới ở `advisor/trends.py`: tỷ trọng theo tuần của từng loại món, hồi quy trọng số trên 6 tuần, nhãn RISING hoặc DECLINING khi |z| ≥ 3 và thay đổi tương đối ≥ 15%.

| Chỉ số | Kết quả |
|---|---|
| `ga_sot_cay` gắn RISING lần đầu | Chủ nhật 06/12 (tuần thứ 6 sau khi bắt đầu; z = 3,68, tỷ trọng +43%) |
| `ga_ran_truyen_thong` gắn DECLINING lần đầu | Chủ nhật 22/11 (tuần thứ 4; z = −3,08) |
| Nhãn sai trước khi có xu hướng | `ga_ran_truyen_thong` bị gắn RISING nhầm ở 11/10 và 18/10 (z 3,5 và 3,8) |
| Nhãn sai ở các loại khác (26 loại đủ dữ liệu, 10 mốc cuối tuần) | 10 nhãn sai ở 6 mốc đầu (drink, tra_trai_cay, combo, xien, pho, them); **0 nhãn sai từ 15/11** |

Ma trận thực đơn (Kasavana-Smith) của Gà rán A, cửa sổ 28 ngày:

| Ngày | Gà rán truyền thống | Gà sốt cay |
|---|---|---|
| 25/10 (trước xu hướng) | Star, tỷ trọng 19,0% | Star, 18,0% |
| 06/12 (sau 6 tuần) | Star, 12,9% | Star, 20,9% |

Ma trận **không đổi lớp** của hai món (cả hai vẫn là Star vì cùng lãi cao và bán chạy), nên chỉ riêng ma trận không phát hiện được xu hướng; cần phân tích tỷ trọng theo thời gian như trên. Nhãn chậm (4–6 tuần, vì xu hướng thật cũng chỉ tăng dần trong 6 tuần) và có nhãn nhầm ở các mốc đầu khi cửa sổ còn ít tuần ổn định. Phân tích đã nối vào `GET /menu` (trường `area_trends`), chỉ trả loại món có từ 3 quán bán để không lộ doanh số của một quán; vì vậy hai loại gà của S11 (một quán bán) không hiện. Chưa đưa vào bản tin và giao diện.

## 6. Giờ mở cửa (S12, S13)

Hàm `advisor/hours.py`. Trong lần đo này đã sửa một lỗi: phần "giờ mở nhưng lỗ" trước đây chỉ xét những giờ có ít nhất 0,2 đơn mỗi ngày, nên **bỏ sót đúng những giờ gần như không có đơn**. Sau sửa, xét mọi giờ trong khung mở cửa.

| Kịch bản | Kỳ vọng | Kết quả |
|---|---|---|
| S12 Cơm tấm Cô Ba, đóng 21:00 nhưng khách vẫn tìm | khung 21–23 giờ thứ Sáu và thứ Bảy | Báo 2 ô: thứ Sáu 21h (khoảng 2,2 đơn/tuần, lãi khoảng 99 nghìn/tuần) và thứ Bảy 21h (1,8 đơn/tuần, khoảng 82 nghìn). Cả hai đúng. **Không báo 22h và 23h** vì đường cong đơn nền của loại quán cơm bằng 0 ở các giờ này nên tỷ lệ chuyển đổi gần 0 |
| S13 Cơm Hương Quê, 14–16h gần như không có đơn | giờ 14 và 15 | Hạng 1 và 2 đúng là **giờ 15 (0 đơn) và giờ 14 (0,02 đơn/ngày)**, tiếp theo giờ 16 (0,07), 20 và 10. Trước khi sửa: hoàn toàn không báo 14–15 |

Quán khác không có đáp án về giờ lỗ nên không chấm đúng sai: sau khi sửa, hầu hết quán cũng có giờ 14–16 hoặc giờ đầu mở cửa trong danh sách lỗ (ví dụ com_a: 16, 15, 14, 20, 10), vì khung chiều thật sự vắng trên đường cong mô phỏng. Số cảnh báo là 4–6 giờ mỗi quán, khá ồn, và chưa tính phần đơn bị dời giờ.

## 7. Lưu ý chung

- Văn bản đánh giá do mẫu sinh ra, nên F1 là cận trên; precision 1,00 chỉ có vì mẫu câu và từ điển cùng do nhóm viết.
- Hỏi đáp có hai đường: quy tắc (luôn chạy) và LLM đa tác tử (cần khóa); kết quả đo LLM ở tài liệu 20. Nháp phản hồi vẫn dùng mẫu câu.
- Kiểm thử tự động của AI service ngày 24/12/2026: 88 đạt, 2 bỏ qua (cần Redis cách ly). Java: thanh toán 121 (23/12), đơn hàng 743 và nhà hàng 210 (24/12, mỗi dịch vụ 2 bỏ qua), còn lại đạt hết.

## Chưa làm so với kế hoạch
Trả lời dạng dòng chảy (SSE) cho hỏi đáp, quán nền (25 quán) và hai quán nền bán gà sốt cay từ 02/11, phản thực (counterfactual) và đo hiệu quả gợi ý thay món, mô phỏng chạy hằng ngày và nạp qua Kafka, thông báo AI, lịch bóng đá thật, đưa xu hướng món vào bản tin, phát hiện ức gà trong S9.

## Kiểm thử chức năng đã chạy (10/12/2026)
- 10 kiểm thử tự động của AI service (trích đánh giá, combo, cách ly dữ liệu giữa quán) đều đạt.
- Tự trừ kho đầu cuối: một đơn thử đi qua sẵn sàng → lấy hàng → đến nơi → đã giao; kho trừ đúng định mức ở cả 6 nguyên liệu. Đơn thử đã được xóa sau khi kiểm tra.
- Trên trình duyệt: khai nguyên liệu (trang Kho và màn sửa món), ca làm, ngày nghỉ, hỏi đáp, bỏ qua đề xuất.
- Lúc đó chưa có kiểm thử tự động cho phần Advisor ở Java và giao diện.

## Kiểm thử toàn tuyến sau khi gộp `main` (24/12/2026)
CSDL trống do Flyway tạo, nạp dữ liệu mô phỏng, chạy các dịch vụ Java, AI và ứng dụng chủ quán.
- Khách đặt đơn qua API, quán nhận, tài xế giao xong: đơn DELIVERED, PAID; 6 nguyên liệu giảm đúng định mức, một lần. Bước ghép tài xế đặt bằng SQL vì cần vị trí trong Redis.
- **Lỗi tìm ra và đã sửa:** bước giao hàng đã chuyển sang Saga nên không còn phát `order_status_events_topic`; đơn hoàn tất mà kho không giảm, mốc `accepted_at/ready_at/picked_up_at` trống. Sửa ở `OrderStatusEvents` (gọi từ `OrderFulfillmentCommands` và `OrderSagaService`), có kiểm thử. Saga cũng ghi `cancelled_by`, `cancelled_at`, `rejected_at`.
- Bộ nghe trừ kho không còn nuốt lỗi: thử lại 4 lần rồi sang `order_status_events_topic.DLT`. Thay đổi này có kiểm thử đơn vị, chưa chạy lại toàn tuyến.
- Bộ nạp mô phỏng ghi thêm `reviews.target_id` và `version = 0`; thiếu hai cột này thì gửi phản hồi bị 403 rồi 500.
- Giao diện vẫn chưa có kiểm thử tự động.
