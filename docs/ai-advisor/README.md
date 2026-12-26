# Eatzy Advisor — bộ tài liệu đồ án 2

**Tên đề tài (đề xuất):** *Eatzy Advisor: Hệ hỗ trợ ra quyết định cho chủ cửa hàng ăn uống, kết hợp phân tích đánh giá khách hàng, dự báo nhu cầu theo thời tiết và kiến trúc đa tác tử (multi-agent).*

Bộ tài liệu này là **bản thiết kế để làm theo**. Mỗi file trả lời một câu hỏi: làm gì, vì sao, làm thế nào, đo bằng gì, khi nào là xong. Code nằm trên nhánh `feat/ai-review-insights` của `eatzy_microservices`; phần giao diện nằm trong `eatzy_frontend/apps/restaurant` (nhánh `main`).

## Đọc theo thứ tự này

| # | File | Nội dung | Ai cần đọc kỹ |
|---|------|----------|---------------|
| 01 | [01-de-tai-va-pham-vi.md](01-de-tai-va-pham-vi.md) | Bài toán, mục tiêu, phạm vi, câu hỏi nghiên cứu, đóng góp | Cả nhóm, giảng viên |
| 02 | [02-hien-trang-va-quyet-dinh.md](02-hien-trang-va-quyet-dinh.md) | Code đang có, các quyết định kiến trúc (ADR) và lý do | Người viết backend |
| 03 | [03-du-lieu-va-mo-phong.md](03-du-lieu-va-mo-phong.md) | Nguồn dữ liệu thật (thời tiết, lễ), bộ mô phỏng dữ liệu từ 01/09/2026, cách nạp vào CSDL | Người làm dữ liệu |
| 04 | [04-kien-truc-he-thong.md](04-kien-truc-he-thong.md) | Thành phần, CSDL `eatzy_ai_db`, Kafka, lịch chạy, bảo mật | Người viết backend |
| 05 | [05-module-review-intelligence.md](05-module-review-intelligence.md) | Trục 1: phân tích đánh giá theo khía cạnh | Backend + AI |
| 06 | [06-module-du-bao-nhu-cau-va-kho.md](06-module-du-bao-nhu-cau-va-kho.md) | Trục 2: dự báo nhu cầu theo thời tiết, đề xuất số phần chuẩn bị, nhân sự | Backend + AI |
| 07 | [07-module-gia-va-khuyen-mai.md](07-module-gia-va-khuyen-mai.md) | Trục 3: độ co giãn giá, đề xuất khuyến mãi theo thời tiết | Backend + AI |
| 08 | [08-module-menu-engineering.md](08-module-menu-engineering.md) | Trục 4: ma trận thực đơn, combo, cải tiến món | Backend + AI |
| 09 | [09-giai-doan-2-multi-agent.md](09-giai-doan-2-multi-agent.md) | Giai đoạn 2: hệ đa tác tử, bản tin sáng, duyệt hành động | Backend + AI |
| 10 | [10-api-va-giao-dien.md](10-api-va-giao-dien.md) | Toàn bộ endpoint và màn hình trong app chủ quán | Frontend + backend |
| 11 | [11-danh-gia-thuc-nghiem.md](11-danh-gia-thuc-nghiem.md) | Kế hoạch thực nghiệm, chỉ số, bảng kết quả để điền | Cả nhóm |
| 12 | [12-lo-trinh-va-checklist.md](12-lo-trinh-va-checklist.md) | Lộ trình 18 tuần theo 3 làn, checklist từng tuần, thứ tự cắt | Cả nhóm |
| 13 | [13-rui-ro-trinh-bay-va-bao-cao.md](13-rui-ro-trinh-bay-va-bao-cao.md) | Rủi ro, cách trình bày dữ liệu, dàn ý báo cáo, kịch bản demo | Cả nhóm |
| 14 | [14-thay-doi-he-thong-hien-tai.md](14-thay-doi-he-thong-hien-tai.md) | Những gì phải sửa, thêm ở các service Java và frontend hiện có | Backend Java, frontend |
| 15 | [15-nguyen-lieu-va-nhap-hang.md](15-nguyen-lieu-va-nhap-hang.md) | Kho nguyên liệu, hao hụt, danh sách nhập hàng, dự báo "tối nay" | Backend + AI |
| 16 | [16-xu-huong-su-kien-gio-mo-cua.md](16-xu-huong-su-kien-gio-mo-cua.md) | Xu hướng loại món trong khu, gợi ý thay món, sự kiện (bóng đá), giờ mở cửa | Backend + AI |
| 17 | [17-tri-thuc-quan-phan-hoi-hoi-dap.md](17-tri-thuc-quan-phan-hoi-hoi-dap.md) | Tri thức về quán, từ ý kiến đến hành động, phản hồi theo giọng quán, hỏi đáp về quán | Backend + AI |
| 18 | [18-quy-uoc-code-test-va-chay-local.md](18-quy-uoc-code-test-va-chay-local.md) | Nhánh, môi trường, dựng từ đầu, quy ước code, kiểm thử, ngân sách LLM | Cả nhóm, đọc trước khi code |
| 20 | [20-llm-va-da-tac-tu.md](20-llm-va-da-tac-tu.md) | LLM Gemini: trích xuất đánh giá (CH3), đa tác tử có phản biện (CH4), cách đo, nhãn do mô hình gán | Backend + AI |

**Đọc nhanh theo vai trò:** người mới vào nhóm đọc README → 01 → 18 → 12. Người làm service Java đọc 14. Người làm từng module đọc file module, rồi mục tương ứng ở 10 và 11.

## Bức tranh trong một đoạn

Chủ quán nhỏ có rất nhiều dữ liệu (đơn, đánh giá, tồn món) nhưng không có thời gian và kỹ năng phân tích. Eatzy Advisor làm bốn việc, mỗi việc là một module có thuật toán rõ ràng và đo được:

1. **Review Intelligence**: mỗi đánh giá được tách thành các khía cạnh (vị, đóng gói, giao hàng…) có cảm xúc và đoạn trích. Từ đó thống kê theo tuần và phát hiện vấn đề nổi lên.
2. **Dự báo nhu cầu và kho**: dự báo số phần bán của từng món trong 1–7 ngày tới, có dùng dự báo thời tiết thật (Open-Meteo) và lịch lễ. Từ đó đề xuất số phần nên chuẩn bị theo mô hình newsvendor, cảnh báo sắp hết món, và gợi ý số nhân viên theo giờ.
3. **Giá và khuyến mãi**: ước lượng độ co giãn giá theo món và nhóm món, rồi đề xuất khuyến mãi có lợi nhuận kỳ vọng dương. Ví dụ: ngày nắng nóng đẩy combo đồ uống, không giảm giá vào ngày mưa vì nhu cầu đã cao.
4. **Menu engineering**: xếp món vào ma trận Kasavana–Smith (Star, Plowhorse, Puzzle, Dog), kết hợp cảm xúc của khách và luật kết hợp để gợi ý combo.

Quanh bốn module là các phần mở rộng để trả lời đủ câu hỏi của một "cố vấn kinh doanh":

- **Nguyên liệu và nhập hàng** (15): mai cần đặt gì, bao nhiêu, trước mấy giờ; hao hụt; cập nhật dự báo "tối nay" lúc 14:00.
- **Xu hướng, sự kiện, giờ mở cửa** (16): loại món đang lên hay nguội trong khu, gợi ý thay món có khoảng ước tính; trận bóng đá trong dự báo; nên mở thêm hay nghỉ khung giờ nào.
- **Tri thức về quán** (17): từ lời chê đến hành động cụ thể ("giảm khoảng 10% nước mắm trong sốt") và đo lại; nháp trả lời đúng giọng và chính sách của quán; hỏi đáp về kho, doanh số, khách.
- **Sửa hệ thống hiện có** (14): thêm dữ liệu còn thiếu (giá vốn, kho nguyên liệu, giờ mở cửa, ca nhân viên, sự kiện đơn).

**Giai đoạn 2** đặt bốn module này làm công cụ cho một hệ đa tác tử (LangGraph). Hệ này có Planner, các agent chuyên môn, agent Chiến lược, agent Phản biện, và bước chủ quán duyệt trước mọi hành động. Đầu ra chính là **bản tin sáng** mỗi ngày và **trợ lý hỏi đáp** có trích dẫn.

## Nguyên tắc xuyên suốt

- **Con số do code tính, LLM chỉ diễn giải.** Mọi con số hiển thị phải truy ngược được về SQL hoặc output của mô hình.
- **Mọi nhận định có bằng chứng.** Đó là review id, chuỗi số liệu, hoặc dự báo kèm khoảng tin cậy.
- **AI đề xuất, chủ quán quyết.** Không hành động nào tự chạy khi chưa được duyệt.
- **Dữ liệu được nói rõ nguồn gốc.** Thời tiết, ngày lễ và lịch thi đấu là dữ liệu thật. Đơn hàng, đánh giá, tồn kho, nguyên liệu và lượt xem là dữ liệu mô phỏng có hiệu chỉnh, có ghi chép đầy đủ. Xem mục 3 và mục 13.
- **Không ngại sửa hệ thống cũ.** Thiếu dữ liệu thì bổ sung ở service gốc (file 14), không đoán bù trong AI.
- **Dữ liệu quán khác chỉ dùng ở dạng tổng hợp** (≥ 5 quán), không bao giờ nêu tên hay số liệu riêng của quán khác.
- **Đo trước khi khẳng định.** Báo cáo chỉ ghi số đã chạy được, kèm cấu hình và ngày chạy.

## Quy ước

- Ngày giờ lưu UTC trong CSDL, hiển thị theo `Asia/Ho_Chi_Minh`.
- Mốc dữ liệu: **01/09/2026 → hiện tại**, sau đó mô phỏng tiếp hằng ngày.
- Mã khía cạnh, tên bảng, tên endpoint viết tiếng Anh; nội dung hiển thị viết tiếng Việt.
- Mỗi quyết định thiết kế quan trọng có mã `ADR-xx` trong file 02.
