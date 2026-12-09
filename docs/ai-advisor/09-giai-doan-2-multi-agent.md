# 09 — Giai đoạn 2: Hệ đa tác tử (multi-agent) tham mưu cho chủ quán

## 1. Multi-agent là gì, và vì sao dùng ở đây

**Agent** là một vòng lặp: LLM đọc yêu cầu, tự chọn công cụ để gọi (hàm Python), đọc kết quả, rồi gọi tiếp hoặc trả lời. **Multi-agent** gồm nhiều agent, mỗi agent có vai trò, prompt và **bộ công cụ riêng**; một agent điều phối chia việc và gom kết quả.

Ở Eatzy Advisor, bốn module của giai đoạn 1 tạo ra bốn "phòng ban" dữ liệu khác nhau: review, dự báo và kho, giá, thực đơn. Một câu hỏi như *"Tuần sau mưa nhiều, tôi nên chuẩn bị và khuyến mãi gì?"* cần cả bốn. Một agent duy nhất nắm hết mọi công cụ sẽ có prompt dài, dễ nhầm và khó kiểm soát. Chia agent thì mỗi agent gọn, kiểm thử được, chạy song song được, và có thể thêm một agent **phản biện** độc lập.

Tuy vậy, multi-agent tốn token và chậm hơn. Vì thế giai đoạn 2 **bắt buộc đo** xem nó có thật sự tốt hơn không (CH4, mục 8).

## 2. Các agent

| Agent | Vai trò | Công cụ (chỉ đọc) | Model |
|---|---|---|---|
| **Planner** | Hiểu yêu cầu, tách thành nhiệm vụ con, chọn agent cần gọi, đặt khung thời gian | không | flash |
| **Router** | Phân loại câu hỏi `LOOKUP` / `ANALYSIS` / `PLANNING` / `STRATEGY`; `LOOKUP` đi thẳng agent tra cứu (file 17, mục 4) | không | flash-lite |
| **Review Analyst** | Ý kiến khách: vấn đề, điểm mạnh, xu hướng, hành động sửa lỗi | `aspect_stats`, `review_alerts`, `search_reviews`, `dish_feedback`, `issue_actions`, `outcome_status` | flash-lite |
| **Demand & Ops Analyst** | Dự báo, tồn, nguyên liệu, nhân sự, thời tiết, sự kiện, giờ mở cửa | `weather_outlook`, `events_outlook`, `demand_forecast`, `intraday_outlook`, `prep_plan`, `ingredient_plan`, `ingredient_stock`, `stockout_history`, `staffing_plan`, `opening_hours_analysis`, `ops_metrics` | flash-lite |
| **Pricing & Menu Analyst** | Co giãn giá, khuyến mãi, ma trận thực đơn, combo, xu hướng khu vực | `elasticity`, `promo_candidates`, `promo_performance`, `menu_matrix`, `combo_rules`, `market_trends`, `dish_opportunities` | flash-lite |
| **Strategist** | Gộp phát hiện thành 1–5 phương án hành động có ưu tiên | `simulate_promo` (tính ΔProfit), `compare_periods` | flash |
| **Critic** | Kiểm tra số liệu, trích dẫn, nhân quả, ràng buộc; trả về đạt hoặc danh sách lỗi | `verify_numbers`, `verify_citations`, `check_constraints` | flash (khác prompt và nhiệt độ) |
| **Writer** | Viết câu trả lời hoặc bản tin bằng tiếng Việt, đúng định dạng giao diện | không | flash |

Ngoài ra mọi agent phân tích đều có `query_metric` (danh mục chỉ số, file 17 mục 4.2) và `restaurant_facts` (giờ mở cửa, chính sách, tri thức quán).

Mọi công cụ là hàm Python gọi vào các bảng và mô hình của giai đoạn 1. **Không có text-to-SQL.** `restaurant_id` được inject từ phiên đăng nhập, không phải tham số LLM điền.

### Ví dụ chữ ký công cụ

```python
@tool
def demand_forecast(dish_ids: list[int] | None, date_from: date, date_to: date) -> list[ForecastRow]:
    """Dự báo phân vị P10/P50/P90 theo món theo ngày, kèm 3 yếu tố đóng góp (SHAP)."""

@tool
def aspect_stats(period: Literal["7d","28d","week"], aspect: Aspect | None = None) -> AspectStats:
    """Tỷ lệ tiêu cực theo khía cạnh, so với baseline, kèm số mẫu."""

@tool
def simulate_promo(dish_ids: list[int], discount: float, window: TimeWindow) -> PromoSim:
    """Lợi nhuận tăng thêm kỳ vọng (thấp/vừa/cao) theo độ co giãn và dự báo."""
```

Mỗi kết quả công cụ có `evidence_id` (ví dụ `fc:301:2026-12-10`, `rv:1054`, `st:PACKAGING:2026-W49`). Câu trả lời cuối chỉ được trích các `evidence_id` đã xuất hiện trong trạng thái (state).

## 3. Đồ thị LangGraph

```mermaid
flowchart TD
  U[Yêu cầu: câu hỏi, lịch 6:00 hoặc 14:00] --> RT{Router}
  RT -- LOOKUP --> LK[Agent tra cứu] --> W
  RT -- còn lại --> P[Planner]
  P -->|song song| R[Review Analyst]
  P -->|song song| D[Demand & Ops Analyst]
  P -->|song song| M[Pricing & Menu Analyst]
  R & D & M --> S[Strategist]
  S --> C{Critic}
  C -- "lỗi, vòng < 2" --> S
  C -- "đạt" --> W[Writer]
  W --> O[Trả lời + danh sách đề xuất]
  O --> H{{Chủ quán duyệt từng đề xuất}}
  H -- duyệt --> X[Thực thi qua actions/]
  H -- từ chối + lý do --> L[Lưu sở thích]
```

### State (rút gọn)

```python
class AdvisorState(TypedDict):
    restaurant_id: int                     # do server gán
    request: str
    mode: Literal["chat", "daily_briefing", "intraday", "weekly_review"]
    route: Literal["LOOKUP", "ANALYSIS", "PLANNING", "STRATEGY"]
    plan: list[SubTask]
    findings: Annotated[list[Finding], operator.add]   # mỗi Finding có evidence_ids
    proposals: list[Proposal]
    critique: list[Issue]
    loops: int
    answer: str | None
    budget: Budget                         # token, số lần gọi công cụ còn lại
```

### Giới hạn cứng

- Tối đa 12 lần gọi công cụ mỗi agent; tối đa 2 vòng Critic, sau đó Writer ghi rõ phần chưa xác minh.
- Ngân sách token mỗi lượt (ví dụ 60k). Vượt thì dừng, trả kết quả tốt nhất hiện có.
- Timeout 60 giây cho chat; bản tin sáng chạy nền không giới hạn chặt.

### Checkpoint và duyệt (human-in-the-loop)

- Dùng `interrupt` của LangGraph tại bước duyệt. State lưu bằng checkpointer: Redis (đã có trong compose) qua `langgraph-checkpoint-redis` nếu phiên bản tương thích; nếu không thì SQLite trên volume. **Kiểm tra phiên bản khi cài.**
- Đề xuất được lưu vào `action_proposal` độc lập với checkpoint, để giao diện liệt kê và duyệt sau nhiều giờ.

## 4. Critic kiểm tra những gì

| Kiểm tra | Cách | Bằng code hay LLM |
|---|---|---|
| Con số | Mọi số trong đề xuất phải khớp output công cụ (cho phép làm tròn) | Code |
| Trích dẫn | Mọi `evidence_id` có trong state và thuộc quán | Code |
| Ràng buộc | Mức giảm, biên lợi nhuận, số khuyến mãi đồng thời, món cấm giảm | Code |
| Năng lực | Đề xuất làm tăng nhu cầu không vượt công suất hay tồn | Code |
| Nhân quả | Câu khẳng định "do", "vì" phải có bằng chứng đủ mạnh; nếu không thì phải ghi "có liên quan" | LLM |
| Mâu thuẫn | Ví dụ vừa khuyên giảm chuẩn bị vừa khuyên khuyến mãi cùng món | LLM |
| Đủ ý | Có trả lời đúng câu hỏi không | LLM |

## 5. Bản tin sáng (đầu ra chính của giai đoạn 2)

Chạy lúc 6:00, lưu `daily_briefing`, hiển thị ở trang chủ app chủ quán và gửi thông báo:

1. **Hôm nay thế nào:** dự báo đơn (khoảng), thời tiết theo khung giờ, khác gì so với thường.
2. **Chuẩn bị:** 3–5 món cần làm khác thường nhất (tăng hoặc giảm), kèm số phần.
3. **Nhập hàng:** nguyên liệu cần đặt hôm nay, gộp theo nhà cung cấp, kèm giờ chốt (file 15).
4. **Nhân sự:** giờ cần thêm người; sự kiện trong ngày (trận bóng…).
5. **Khách nói gì:** cảnh báo mới, hành động sửa lỗi đề xuất, review cần trả lời (kèm nháp).
6. **Cơ hội:** 0–2 đề xuất khuyến mãi, combo, thay món, giờ mở cửa có lợi nhuận kỳ vọng dương. Mục thay món và giờ mở cửa chỉ xuất hiện thứ Hai.
7. **Hôm qua đã đúng chưa:** dự báo so với thực tế; kết quả các đề xuất đã áp dụng (`decision_outcome`). Mục này giúp chủ quán dần tin hệ thống.

**Thông báo "tối nay" (14:00):** chế độ `intraday`, ngắn hơn, chỉ gửi khi dự báo tối lệch đủ lớn so với buổi sáng (file 15, mục 5).

Mỗi mục có nút **Duyệt / Sửa / Bỏ qua** nếu là hành động.

## 6. Hành động và vòng duyệt

| Loại (`action_type`) | Thực thi bằng | Giới hạn an toàn |
|---|---|---|
| `REPLY_REVIEW` | API reply của interaction-service | Chủ quán đọc trước khi gửi |
| `CREATE_VOUCHER_DRAFT` | payment-service (voucher `status=DRAFT`, chủ quán bật; file 14 P1) | Trần mức giảm, số lượng |
| `ADJUST_STOCK` | cập nhật `availabilityQuantity` qua restaurant-service | Chỉ tăng hoặc giảm trong ±50% |
| `TOGGLE_DISH` | tạm ẩn hoặc hiện món | Tự bật lại sau 24 giờ nếu không xác nhận |
| `CREATE_PURCHASE_LIST` | phiếu đặt hàng nháp theo NCC, văn bản để gửi; ghi `onOrder` (file 15) | Không tự gửi cho NCC |
| `ISSUE_FIX` | ghi nhận hành động sửa lỗi từ sổ tay; chủ quán bấm "Đã áp dụng" để bắt đầu đo (file 17) | Tham số trong khoảng của sổ tay |
| `RECIPE_CARD_UPDATE` | sửa `recipe_card` (ví dụ nước mắm 30 → 27ml) | Chỉ khi chủ quán đã có công thức |
| `MENU_CHANGE_TRIAL` | đánh dấu thử thay/thêm món từ ngày D; không tự tạo món | Đo lại sau 2 tuần |
| `OPENING_HOURS_TRIAL` | nháp giờ mới; chủ quán xác nhận ở màn hình Giờ mở cửa (file 16) | Có ngày tự đánh giá |
| `STAFFING_NOTE` | ghi chú nội bộ (bảng mới trong `eatzy_ai_db`) | Không có |
| `PRICE_CHANGE_ADVICE` | **không thực thi**, chỉ là báo cáo phân tích | |

Mọi hành động có thể đo lại thì khi được áp dụng sẽ tạo `decision_outcome` (file 17, mục 2.3), và kết quả hiện ở mục "Hôm qua đã đúng chưa" của bản tin.

Trạng thái: `DRAFT → APPROVED | REJECTED | EXPIRED → EXECUTED | FAILED`.

- Ghi `action_audit`: ai duyệt, lúc nào, nội dung trước và sau khi sửa, kết quả gọi API.
- Thực thi bằng token của chính chủ quán (được chuyển tiếp), không dùng quyền hệ thống.
- **Lý do từ chối** được lưu và đưa vào ngữ cảnh lần sau (bộ nhớ sở thích), ví dụ "không giảm giá món đặc trưng", "không muốn combo có trà sữa".

## 7. Giao tiếp với frontend

- `POST /api/v1/ai/advisor/chat`: trả về `run_id`, rồi stream **SSE** các sự kiện: `plan`, `agent_start`, `tool_call` (tên công cụ, tóm tắt), `finding`, `critique`, `answer_delta`, `proposals`, `done`.
- Giao diện hiện tiến trình kiểu "Đang xem dự báo thời tiết… Đang đọc 214 đánh giá tuần này…". Chủ quán không phải nhìn màn hình trắng, và đây cũng là phần demo ấn tượng.
- `GET /api/v1/ai/advisor/runs/{run_id}`: xem lại toàn bộ trace.

## 8. Đánh giá giai đoạn 2

### 8.1 Bộ câu hỏi chuẩn

80 câu, chia 4 nhóm, viết trên dữ liệu mô phỏng nên **biết đáp án**:

| Nhóm | Ví dụ | Đáp án gồm |
|---|---|---|
| Tra cứu | "Tuần 2/11 món nào bị chê vị nhiều nhất?" | món, số lượt, review id |
| Chẩn đoán | "Vì sao giữa tháng 10 đơn của tôi giảm?" | S1 đóng gói; khoảng thời gian; bằng chứng |
| Dự báo, kế hoạch | "Mai mưa, tôi nên chuẩn bị gì?" | món cần tăng; khoảng số phần hợp lý |
| Chiến lược | "Có nên giảm giá trà đào chiều nóng không?", "Có nên thay món gà rán truyền thống không?", "Có nên mở đến 23h?" | có hoặc không, mức hợp lý, ΔProfit dương; khớp phản thực tế của mô phỏng |

Phân bổ 80 câu: tra cứu 20 (kể cả kho, nguyên liệu), chẩn đoán 20 (S1, S3, S9, S14…), dự báo và kế hoạch 20 (có mưa, có trận bóng, nhập hàng), chiến lược 20 (khuyến mãi, combo, thay món, giờ mở cửa).

Mỗi câu có danh sách **sự kiện bắt buộc** (`must_include`) và **sự kiện cấm** (`must_not`, ví dụ khẳng định nhân quả không có căn cứ).

### 8.2 Cấu hình so sánh

| Mã | Cấu hình |
|---|---|
| A | 1 agent, có mọi công cụ, không Critic |
| B | A + Critic |
| C | Multi-agent, không Critic |
| D | Multi-agent + Critic (đầy đủ) |
| E | D nhưng Critic chỉ kiểm tra bằng code (không có phần LLM) |

### 8.3 Chỉ số

- **Độ đúng số liệu:** tỷ lệ con số khớp đáp án.
- **Độ phủ sự kiện:** tỷ lệ `must_include` có mặt.
- **Vi phạm:** tỷ lệ câu có `must_not`.
- **Trích dẫn hợp lệ:** tỷ lệ.
- **Chất lượng:** 2–3 người chấm mù (không biết cấu hình), thang 1–5 về đúng, hữu ích, làm được. Đo độ đồng thuận.
- **Chi phí:** token và USD mỗi câu; độ trễ p50, p95; số lần gọi công cụ.
- Kiểm định thống kê: so cặp D với A bằng Wilcoxon signed-rank trên điểm từng câu.

## 9. Định nghĩa "xong"

- [ ] Đồ thị chạy được cả 4 chế độ: chat, bản tin sáng, "tối nay", review tuần; Router đo được độ chính xác.
- [ ] SSE hiển thị tiến trình trên giao diện.
- [ ] Mọi loại hành động ở mục 6 thực thi được sau khi duyệt, có audit; `decision_outcome` chạy cho các loại đo được.
- [ ] Bộ 80 câu hỏi và script chấm tự động nằm trong `eval/`.
- [ ] Kết quả A–E ở file 11 đã điền, kèm chi phí.
