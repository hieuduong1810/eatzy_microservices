# 10 — API và giao diện cho app chủ quán

## 1. Quy ước API

- Tiền tố `/api/v1/ai`, đi qua API Gateway (thêm route cho `eatzy-ai-service` nếu chưa có).
- Xác thực JWT. `restaurant_id` lấy từ token theo cách ở file 04, mục 5. **Không có tham số `restaurantId` trong URL** (trừ API admin).
- Định dạng phản hồi giống các service Spring đang dùng (bọc `data`, `message`, `statusCode`). Kiểm tra định dạng thực tế trước khi viết.
- Ngày theo `YYYY-MM-DD`, giờ Việt Nam. Tiền là số nguyên VND.
- Mọi phản hồi có số liệu thì kèm `generated_at`, `model_version` (nếu có) và `evidence` khi phù hợp.

## 2. Danh sách endpoint

### Tổng quan và bản tin

| Method | Path | Mô tả | LLM |
|---|---|---|---|
| GET | `/briefing/today` | Bản tin sáng hôm nay | không (đã sinh lúc 6:00) |
| GET | `/briefing?date=` | Bản tin ngày bất kỳ | không |
| GET | `/overview?from=&to=` | KPI: đơn, doanh thu, rating, tỷ lệ tiêu cực, độ chính xác dự báo | không |

### Review Intelligence

| Method | Path | Mô tả |
|---|---|---|
| GET | `/reviews/aspects?from=&to=&granularity=week` | Chuỗi tỷ lệ tiêu cực theo khía cạnh |
| GET | `/reviews/alerts?status=open` | Cảnh báo nổi lên |
| GET | `/reviews?aspect=&polarity=&dishId=&from=&to=&page=` | Review kèm khía cạnh và đoạn trích |
| GET | `/reviews/dishes?from=&to=` | Cảm xúc theo món |
| GET | `/reports/weekly?week=` | Báo cáo tuần |
| POST | `/reports/weekly/regenerate` | Sinh lại (giới hạn 3 lần mỗi ngày) |
| GET | `/reviews/{id}/reply-drafts` | Hai nháp trả lời (ngắn, đầy đủ) đã sinh sẵn, kèm kết quả kiểm tra |
| POST | `/reviews/{id}/reply-drafts/regenerate` | Sinh lại, có thể kèm chỉ dẫn ("ngắn hơn", "không emoji") |
| POST | `/reviews/{id}/reply` | Gửi bản cuối (qua interaction-service bằng token chủ quán), lưu `edit_ratio` |

### Dự báo và kho

| Method | Path | Mô tả |
|---|---|---|
| GET | `/forecast/dishes?from=&to=` | P10/P50/P90 theo món theo ngày, kèm yếu tố đóng góp |
| GET | `/forecast/hourly?date=` | Đơn theo giờ (P50, P80) |
| GET | `/prep-plan?date=` | Số phần nên chuẩn bị so với cách cũ, chi phí kỳ vọng |
| GET | `/stock/alerts` | Cảnh báo sắp hết món (hôm nay) |
| GET | `/staffing?date=` | Nhân sự theo giờ |
| GET | `/weather?days=7` | Dự báo thời tiết theo khung giờ |
| GET | `/forecast/accuracy?from=&to=` | Dự báo so với thực tế |
| GET | `/forecast/intraday` | Dự báo phần còn lại của ngày (bản 10:00 hoặc 14:00) so với buổi sáng |
| GET | `/events?days=14` | Sự kiện sắp tới và ảnh hưởng ước tính |
| PUT | `/settings/forecast` | Mức ưu tiên không hết hàng, chi phí cố định theo giờ |

Giá vốn, mẻ nấu, công suất, ca nhân viên **không** có API ở AI service: chúng thuộc restaurant-service (file 14, R1 và R4). AI chỉ đọc.

### Nguyên liệu và nhập hàng (file 15)

| Method | Path | Mô tả |
|---|---|---|
| GET | `/inventory/plan?date=` | Danh sách nhập hàng theo NCC, giờ chốt, lý do |
| GET | `/inventory/alerts` | `INGREDIENT_LOW`, `INGREDIENT_VARIANCE` |
| GET | `/inventory/variance?from=&to=` | Hao hụt theo nguyên liệu, đề xuất hiệu chỉnh định mức |
| GET | `/inventory/tracking-suggestions` | Nguyên liệu nên theo dõi (ABC) |

CRUD nguyên liệu, định mức, nhập, kiểm kê, hủy nằm ở restaurant-service (`/api/v1/restaurants/my/inventory/...`).

### Thị trường và giờ mở cửa (file 16)

| Method | Path | Mô tả |
|---|---|---|
| GET | `/market/trends?radiusKm=3&weeks=8` | Loại món tăng, giảm trong khu (tổng hợp ≥ 5 quán) |
| GET | `/market/opportunities` | Gợi ý thay, thêm món, Δdoanh thu P10–P90, giả định |
| GET | `/market/position` | Phân vị của quán trong khu theo vài chỉ số |
| GET | `/hours/analysis` | Khung giờ nên mở thêm hoặc nghỉ, lợi nhuận P10–P90 |
| PUT | `/dishes/{id}/dish-type` | Chủ quán sửa loại món do AI gán |

### Tri thức quán, hành động sửa lỗi, hỏi đáp (file 17)

| Method | Path | Mô tả |
|---|---|---|
| GET/PUT | `/knowledge/profile` | Giọng điệu, chính sách |
| POST | `/knowledge/profile/draft` | AI đề xuất hồ sơ từ các câu trả lời cũ |
| GET/PUT | `/knowledge/recipes` | Công thức rút gọn |
| GET/POST/PUT/DELETE | `/knowledge/documents` | Ghi chú, câu hỏi thường gặp |
| GET | `/reviews/issue-actions` | Hành động sửa lỗi theo mã vấn đề, có bằng chứng |
| POST | `/outcomes/{sourceType}/{id}/applied` | Đánh dấu "Đã áp dụng" để bắt đầu đo |
| GET | `/outcomes?status=` | Kết quả đo lại các đề xuất |
| POST | `/ask` | Hỏi đáp tra cứu (agent đơn, giai đoạn 1); giai đoạn 2 chuyển sang `/advisor/chat` qua Router |

### Giá, khuyến mãi, thực đơn

| Method | Path | Mô tả |
|---|---|---|
| GET | `/pricing/elasticity` | Độ co giãn theo món, có khoảng tin cậy |
| GET | `/promotions/recommendations?status=draft` | Đề xuất khuyến mãi |
| POST | `/promotions/simulate` | Tự thử: món, mức giảm, khung giờ → ΔProfit |
| GET | `/promotions/performance` | Hiệu quả khuyến mãi đang chạy |
| GET | `/menu/matrix?window=28` | Ma trận 4 góc |
| GET | `/menu/combos` | Combo đề xuất |
| GET | `/menu/dishes/{id}/insights` | Gợi ý cải tiến món |
| PUT | `/settings/pricing-rules` | Biên tối thiểu, mức giảm tối đa, món cấm giảm |

### Advisor (giai đoạn 2) và hành động

| Method | Path | Mô tả |
|---|---|---|
| POST | `/advisor/chat` | Mở lượt chat, trả `run_id` |
| GET | `/advisor/runs/{runId}/stream` | SSE tiến trình |
| GET | `/advisor/runs/{runId}` | Trace đầy đủ |
| GET | `/actions?status=draft` | Hàng đợi duyệt |
| POST | `/actions/{id}/approve` | Duyệt (có thể kèm nội dung đã sửa) |
| POST | `/actions/{id}/reject` | Từ chối kèm lý do |

### Quản trị (vai trò admin)

| Method | Path | Mô tả |
|---|---|---|
| POST | `/admin/jobs/{name}/run` | Chạy job ngay (demo) |
| GET | `/admin/jobs` | Lịch sử job |
| GET | `/admin/llm-usage?from=&to=` | Token, chi phí |

## 3. Giao diện trong `eatzy_frontend/apps/restaurant`

Thêm mục điều hướng **"Trợ lý AI"** gồm 8 trang (3.1–3.8 và 3.9 Cài đặt). Các màn hình nghiệp vụ mới không thuộc AI (Kho nguyên liệu, Giờ mở cửa, Nhân sự, nhóm "Chi phí và vận hành" khi sửa món) nằm ở các mục quản lý quán hiện có (file 14, mục 7). Dùng thư viện biểu đồ và thành phần UI đang có trong app (kiểm tra `package.json` của app để dùng đúng thư viện).

### 3.1 Bản tin hôm nay (trang mặc định của mục)

- Đầu trang: một câu tóm tắt cùng ba số (đơn dự báo kèm khoảng, thời tiết chính, số việc cần làm).
- Thẻ "Chuẩn bị hôm nay": bảng món, gồm số phần đề xuất, số phần thường làm, lý do ngắn, và nút "Áp dụng vào tồn" (tạo `ADJUST_STOCK`).
- Thẻ "Nhân sự": biểu đồ cột theo giờ, đơn P50 và P80, đường số người hiện có; giờ thiếu người tô màu.
- Thẻ "Khách nói gì": cảnh báo mới, review cần trả lời.
- Thẻ "Cơ hội": đề xuất khuyến mãi hoặc combo, nút Duyệt, Sửa, Bỏ qua.
- Thẻ "Hôm qua dự báo đúng không": dự báo so với thực tế của 5 món chính.

### 3.2 Phân tích đánh giá

- Biểu đồ đường tỷ lệ tiêu cực theo khía cạnh (8–12 tuần), bật tắt từng khía cạnh.
- Danh sách cảnh báo; bấm vào thì mở ngăn bên phải với các review bằng chứng, đoạn trích được tô sáng.
- Bảng món: số review, sao trung bình, khía cạnh bị chê nhiều nhất.
- Tab báo cáo tuần: các `[#id]` là link mở review.
- Tab "Cần trả lời": danh sách review tiêu cực chưa trả lời, mỗi review có nháp để sửa và gửi.

### 3.3 Dự báo và chuẩn bị

- Bộ chọn ngày (hôm nay đến +6). Dải thời tiết theo khung giờ ở trên.
- Biểu đồ "fan chart" từng món: lịch sử thực tế, dự báo P50, vùng P10–P90; đánh dấu ngày hết hàng.
- Bảng kế hoạch chuẩn bị; chỉnh mức "ưu tiên không hết hàng" thì số phần thay đổi ngay.
- Trang con "Độ chính xác": WAPE 4 tuần, theo món.

### 3.4 Giá và khuyến mãi

- Bảng độ co giãn có thanh khoảng tin cậy; món chưa đủ dữ liệu thì làm mờ.
- Danh sách đề xuất kèm ΔProfit (thấp, vừa, cao) và lý do (thời tiết, dự báo thấp, combo).
- Công cụ "Thử khuyến mãi": chọn món, mức giảm, khung giờ, rồi xem số phần dự kiến và lợi nhuận.
- Hiệu quả khuyến mãi đang chạy: thực tế so với counterfactual.

### 3.5 Thực đơn

- Biểu đồ phân tán 4 góc (MM theo trục x, CM theo trục y), mỗi chấm một món, màu theo lớp, mũi tên từ vị trí tuần trước.
- Bảng gợi ý theo lớp. Thẻ combo đề xuất.
- Trang món: cảm xúc theo khía cạnh, các cụm ý kiến, gợi ý cải tiến.

### 3.6a Nhập hàng

- Thẻ theo nhà cung cấp: nguyên liệu, số lượng đặt (đã làm tròn xấp), tồn lý thuyết, giờ chốt (đếm ngược), lý do ngắn ("trận bóng tối nay +18%").
- Nút "Tạo phiếu đặt" (hành động `CREATE_PURCHASE_LIST`) → văn bản sao chép được; "Đã nhận" khi hàng về.
- Tab "Hao hụt": chênh lệch kiểm kê theo nguyên liệu, đề xuất sửa định mức.

### 3.6b Thị trường và giờ mở cửa

- Danh sách loại món đang lên, đang nguội trong khu (mũi tên, % thay đổi, số quán); ghi rõ "số liệu tổng hợp từ ≥ 5 quán".
- Thẻ gợi ý thay hoặc thêm món: khoảng Δdoanh thu, giả định, nguyên liệu dùng chung, nút "Thử 2 tuần".
- Biểu đồ theo giờ trong tuần: đơn của quán, lượt xem khi đóng cửa, nhu cầu khu; khung giờ đề xuất mở thêm hoặc nghỉ, nút "Tạo nháp giờ mới".

### 3.7 Hỏi đáp và trợ lý (giai đoạn 1: tra cứu; giai đoạn 2: đa tác tử)

- Khung chat toàn trang, các câu gợi ý sẵn.
- Khi chạy: dòng tiến trình theo từng agent (SSE). Khi xong: câu trả lời có trích dẫn bấm được, và các thẻ đề xuất để duyệt ngay trong chat.
- Nút "Xem cách AI suy luận": hiện trace (agent, công cụ, kết quả tóm tắt, phản biện).

### 3.8 Phân tích đánh giá: bổ sung

- Thẻ "Nên làm gì": hành động từ sổ tay theo mã vấn đề, kèm bằng chứng; nút "Đã áp dụng"; trạng thái đo lại (đang đo, đã cải thiện, chưa rõ).
- Tab "Cần trả lời": hai nháp, nhãn kiểm tra (đúng chính sách, đúng xưng hô), nút gửi.

### 3.9 Cài đặt Trợ lý AI

- Tri thức về quán (trình khởi tạo 5 bước, file 17 mục 1.2): giọng điệu, chính sách, công thức, ghi chú.
- Quy tắc giá, mức ưu tiên không hết hàng, chi phí cố định theo giờ, mức phục vụ nguyên liệu.
- Bật tắt từng loại thông báo (bản tin sáng, "tối nay", cảnh báo kho, cảnh báo review).
- Sở thích đã ghi nhận (từ lý do từ chối), xóa được.

## 4. Trạng thái rỗng và lỗi

- Quán mới (< 14 ngày dữ liệu): ghi "Đang học dữ liệu của quán, dự báo sẽ có sau X ngày"; dùng dự báo theo nhóm, nhãn "độ tin cậy thấp".
- Chưa nhập giá vốn: menu matrix và khuyến mãi hiện lời nhắc kèm nút nhập; dùng giá vốn mặc định 35% (ghi rõ).
- Chưa khai định mức: trang Nhập hàng hiện "chưa theo dõi nguyên liệu nào" và nút dùng định mức mẫu.
- Khu có < 5 quán cùng loại: phần thị trường ghi "chưa đủ dữ liệu khu vực" thay vì số.
- Chưa có tri thức quán: nháp trả lời dùng giọng mặc định lịch sự, có nhãn "chưa cá nhân hóa".
- LLM lỗi: các phần số liệu vẫn hiển thị (không phụ thuộc LLM), phần lời văn hiện "Tạm thời không tạo được diễn giải".
- Mọi khuyến nghị có nhãn nhỏ "AI đề xuất — bạn quyết định".
