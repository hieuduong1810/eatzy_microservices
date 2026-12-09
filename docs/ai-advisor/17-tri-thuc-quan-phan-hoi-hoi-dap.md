# 17 — Tri thức về quán: từ ý kiến đến hành động, phản hồi theo phong cách quán, hỏi đáp về quán

Ba tính năng trong file này dùng chung một nền: **tri thức về quán**. Đó là những gì Advisor "biết" về quán ngoài con số: giọng điệu, chính sách, công thức, thói quen của chủ quán.

1. **Từ ý kiến đến hành động:** "Nhiều khách chê món mặn, bạn nên giảm khoảng 10% nước mắm trong sốt" (mục 2).
2. **Phản hồi thông minh:** nháp trả lời đúng giọng quán, đúng vấn đề khách gặp, không hứa sai chính sách (mục 3).
3. **Hỏi đáp về quán:** "Còn bao nhiêu ức gà?", "Mai cần đặt vỏ bánh lúc mấy giờ?", "Tuần này món nào lãi nhất?" (mục 4).

## 1. Tri thức về quán

### 1.1 Gồm những gì, lưu ở đâu

| Loại | Ví dụ | Lưu ở | Ghi chú |
|---|---|---|---|
| Hồ sơ giọng điệu | Xưng "quán – bạn"; thân thiện; có emoji; ký tên "Bếp Gà Mập" | `restaurant_profile` (JSON có schema) | |
| Chính sách | Món lỗi thì làm lại hoặc voucher xin lỗi tối đa 20.000đ; không hoàn tiền qua chat | `restaurant_profile.policies` | Dùng để **chặn** hứa hẹn sai |
| Sự thật về quán | Giờ mở cửa, địa chỉ, món đặc trưng, món chay, món có đậu phộng | **Đọc trực tiếp** từ restaurant-service (R1–R3) | Không chép vào kho vector, tránh dữ liệu cũ |
| Công thức rút gọn (tùy chọn) | Sốt cay: 1L nền, 30ml nước mắm, 40g đường, 25g ớt bột | `recipe_card` | Giúp đề xuất sửa công thức có số cụ thể |
| Ghi chú tự do, câu hỏi thường gặp | "Quán không nhận đơn trên 30 phần", "Có chỗ để xe" | `kb_document` + ChromaDB `kb_{restaurant_id}` | Chia đoạn ~300 từ |
| Câu trả lời cũ của chủ quán | Lịch sử `reply` trong interaction-service | `reply_example` + ChromaDB | Làm ví dụ văn phong |
| Sở thích đã biết | "Không giảm giá món đặc trưng", "không thích combo trà sữa" | `owner_preference` (từ lý do từ chối, file 09) | |

### 1.2 Khởi tạo nhanh (onboarding)

Màn hình **Cài đặt Trợ lý → Tri thức về quán** có trình hướng dẫn 5 bước, mỗi bước có sẵn bản nháp do AI soạn:

1. **Giọng điệu:** LLM đọc 20 câu trả lời gần nhất của chủ quán (nếu có) và đề xuất hồ sơ. Nếu chưa có thì cho chọn 1 trong 4 mẫu.
2. **Chính sách bồi thường:** chọn từ danh sách (làm lại món, voucher xin lỗi tối đa X, liên hệ hotline), có ô tự viết.
3. **Câu hỏi thường gặp:** gợi ý từ những gì khách hay hỏi trong review.
4. **Công thức rút gọn** cho 3–5 món bán chạy (tùy chọn; có thể bỏ qua).
5. **Xem thử:** AI viết nháp trả lời cho 3 review gần nhất để chủ quán thấy ngay kết quả.

Mô phỏng tạo sẵn tri thức cho 15 quán: giọng điệu khác nhau theo loại quán, chính sách, công thức cho 2–3 món mỗi quán.

## 2. Từ ý kiến đến hành động cụ thể

### 2.1 Thêm mã vấn đề chi tiết (`issue_code`)

Khía cạnh (file 05) cho biết "vị bị chê", nhưng chưa đủ để biết phải làm gì. Thêm một tầng **mã vấn đề** vào schema trích xuất:

```python
class Aspect(BaseModel):
    aspect: AspectCode
    issue_code: IssueCode | None     # chỉ khi polarity = negative
    polarity: Literal["positive","negative","neutral"]
    dish_id: int | None
    evidence: str
    severity: int = Field(ge=0, le=3)
```

| Khía cạnh | Mã vấn đề |
|---|---|
| `TASTE` | `TOO_SALTY`, `TOO_SWEET`, `TOO_SPICY`, `NOT_SPICY_ENOUGH`, `BLAND`, `TOO_OILY`, `TOO_SOUR`, `OFF_SMELL`, `INCONSISTENT` |
| `PORTION` | `SMALL_PORTION`, `LITTLE_PROTEIN`, `LITTLE_SAUCE` |
| `FRESHNESS` | `COLD_ON_ARRIVAL`, `SOGGY`, `NOT_FRESH`, `UNDERCOOKED`, `OVERCOOKED` |
| `PACKAGING` | `SPILLED`, `DAMAGED_BOX`, `SAUCE_MIXED`, `NOT_SEALED` |
| `ACCURACY` | `MISSING_ITEM`, `WRONG_ITEM`, `MISSING_UTENSILS`, `IGNORED_NOTE` |
| `DELIVERY` | `LATE`, `RUDE_DRIVER`, `WRONG_ADDRESS` |
| `PRICE` | `OVERPRICED`, `HIDDEN_FEE` |
| `HYGIENE` | `FOREIGN_OBJECT`, `FOOD_POISONING`, `DIRTY_PACKAGING` |
| `SERVICE` | `NO_RESPONSE`, `RUDE_STAFF`, `SLOW_CONFIRM` |

Mỗi mã có 3–5 ví dụ trong hướng dẫn gán nhãn (`annotation/guideline.md`). Đo F1 cho cặp (khía cạnh, mã vấn đề) riêng với F1 khía cạnh. Mã vấn đề khó hơn, nên mục tiêu thấp hơn (ví dụ ≥ 0,6).

### 2.2 Sổ tay hành động (`playbook/issues.yaml`)

Hành động **không** do LLM nghĩ tự do. Mỗi mã vấn đề có một mục trong sổ tay do nhóm viết (có thể tham khảo tài liệu nghiệp vụ bếp, ghi nguồn):

```yaml
TOO_SALTY:
  owner_role: Bếp
  actions:
    - id: reduce_salt
      template: "Giảm {ingredient} trong {component} khoảng {pct}%; nếm lại mỗi mẻ trong 3 ngày đầu."
      params:
        pct: {by_share: [[0.15, 5], [0.30, 10]], max: 15}
      requires: [no_conflict: BLAND]
    - id: standardize
      template: "Đong định lượng {ingredient} bằng dụng cụ cố định thay vì nêm tay."
      when: conflict_with: BLAND          # vừa có người chê mặn vừa có người chê nhạt
  verify: {metric: issue_rate, issue: TOO_SALTY, dish: same, window_days: 14}
  reply_hint: "Xin lỗi, nói rõ quán đã điều chỉnh độ mặn, mời khách thử lại."
SPILLED:
  owner_role: Đóng gói
  actions:
    - id: separate_sauce
      template: "Đựng {component} trong hũ riêng có nắp vặn cho {dish}."
    - id: seal
      template: "Dán tem niêm phong miệng hộp; xếp hộp nằm ngang trong túi."
  verify: {metric: issue_rate, issue: SPILLED, window_days: 14}
```

**Chọn hành động và tham số bằng code:**

- `share` = số lượt `TOO_SALTY` của món / số lượt nhắc `TASTE` của món, trong 28 ngày.
- Nếu `BLAND` của cùng món cũng ≥ 15% thì vấn đề là **không đều tay** → chọn `standardize`, không chọn giảm muối.
- Nếu có `recipe_card`, lấy `{ingredient}` và `{component}` từ đó và tính luôn số mới: "nước mắm 30ml → 27ml mỗi lít sốt". Không có thì viết dạng chung: "nước mắm trong sốt".
- Cần tối thiểu 5 lượt nhắc mới đề xuất (như ngưỡng cảnh báo ở file 05).

LLM chỉ làm hai việc: viết câu tự nhiên từ template đã điền, và tóm tắt bằng chứng. Critic (code) kiểm tra tham số nằm trong khoảng cho phép.

Thông điệp mẫu:

> **Sườn nướng bị chê mặn tăng** — 11/38 lượt nhắc vị trong 28 ngày (29%), từ 09/11; trước đó 4%. Ví dụ: "sườn mặn chát" [#2231], "mặn quá uống 2 ly nước" [#2260].
> **Đề xuất:** giảm nước mắm trong nước ướp khoảng **10%** (30ml → 27ml mỗi kg thịt), nếm lại mỗi mẻ 3 ngày đầu. Hệ thống sẽ theo dõi tỷ lệ chê mặn trong 14 ngày.
> *Thời điểm trùng với lúc đổi nhà cung cấp nước mắm (theo phiếu nhập 08/11). Có liên quan, chưa chắc là nguyên nhân.*

Câu cuối cho thấy giá trị của việc **nối dữ liệu**: phiếu nhập kho (file 15) giải thích một vấn đề vị.

### 2.3 Đóng vòng: theo dõi hiệu quả

- Khi chủ quán bấm **"Đã áp dụng"** (ngày D), tạo bản ghi `decision_outcome`.
- Sau `window_days`, so tỷ lệ vấn đề 14 ngày sau D với 28 ngày trước D bằng kiểm định tỷ lệ hai mẫu (Fisher exact khi mẫu nhỏ).
- Kết quả: `IMPROVED`, `NO_CHANGE`, `WORSE`, `INSUFFICIENT_DATA`. Hiện trong bản tin sáng: "Sau khi giảm muối, tỷ lệ chê mặn giảm từ 29% xuống 7%."

### 2.4 Mô phỏng: hành động có tác dụng thật

- **S14 – Sườn mặn:** Cơm tấm B đổi nước mắm ngày 08/11 (có phiếu nhập NCC mới). Sinh review `TOO_SALTY` tăng từ 09/11.
- Khi chạy `sim daily` (sau khi nạp lịch sử), bộ mô phỏng **đọc `action_audit`**. Nếu chủ quán đã duyệt một hành động có tác dụng trong mô phỏng (giảm muối, đựng sốt riêng, thêm người đóng gói…), thì từ 1–3 ngày sau, xác suất sinh vấn đề tương ứng giảm theo bảng tác dụng ẩn (`world.yaml: action_effects`).
- Nhờ vậy, demo đi trọn vòng: **phát hiện → đề xuất → duyệt → vấn đề giảm thật → hệ thống báo "đã cải thiện"**.

## 3. Phản hồi thông minh

### 3.1 Luồng

```
review mới (≤ 3 sao có chữ, hoặc severity ≥ 2, hoặc 5 sao có chữ)
  → lấy: trích xuất (khía cạnh, mã vấn đề), dữ kiện đơn, hồ sơ quán, chính sách
  → lấy 3 câu trả lời cũ gần nghĩa nhất của chủ quán (vector, cùng loại vấn đề)
  → LLM sinh 2 nháp (ngắn, đầy đủ) theo schema
  → kiểm tra bằng code
  → lưu reply_draft, hiện trong tab "Cần trả lời"
```

**Dữ kiện đơn** (tính bằng code, đưa vào prompt dưới dạng bảng): món trong đơn, giờ đặt, thời gian giao thực tế so với thường lệ, đơn có bị trễ không (dựa trên các mốc thời gian O2), khách đã đặt bao nhiêu lần. Nhờ vậy nháp nói đúng sự thật ("đơn của bạn hôm đó giao mất 52 phút, lâu hơn thường lệ") thay vì xin lỗi chung chung, và không đổ lỗi sai (không nói "do tài xế" nếu dữ liệu cho thấy bếp làm chậm).

### 3.2 Schema đầu ra

```python
class ReplyDraft(BaseModel):
    variant: Literal["short", "full"]
    text: str
    addressed_issues: list[IssueCode]       # phải ⊆ mã vấn đề trích xuất được
    facts_used: list[str]                   # khóa dữ kiện đã dùng, ví dụ "delivery_minutes"
    promises: list[Literal["REMAKE", "APOLOGY_VOUCHER", "CONTACT_PRIVATELY", "RECIPE_FIXED", "NONE"]]
```

### 3.3 Kiểm tra bằng code

| Kiểm tra | Nếu sai |
|---|---|
| `promises` ⊆ chính sách quán cho phép; giá trị voucher ≤ trần | Sinh lại, kèm lỗi |
| `RECIPE_FIXED` chỉ khi có `decision_outcome` đã áp dụng cho vấn đề đó | Bỏ câu đó |
| Mọi `addressed_issues` có trong trích xuất | Sinh lại |
| Mọi `facts_used` có trong dữ kiện đơn đã cấp | Sinh lại |
| Xưng hô đúng hồ sơ (regex các đại từ) | Sinh lại |
| Độ dài 1–5 câu; không chứa số điện thoại, email, tên đầy đủ của khách | Cắt hoặc sinh lại |
| `HYGIENE` severity 3 | Dùng mẫu cố định đã duyệt sẵn, mời khách liên hệ riêng; **cảnh báo chủ quán** gọi lại; không sinh tự do |

### 3.4 Học từ chỉnh sửa

- Khi chủ quán gửi, lưu cả nháp và bản cuối; tính `edit_ratio` (khoảng cách Levenshtein chuẩn hóa).
- Bản cuối thành `reply_example` mới, được ưu tiên làm ví dụ văn phong lần sau.
- Mỗi tuần, nếu nhiều bản sửa cùng một kiểu (ví dụ luôn xóa emoji), LLM đề xuất **cập nhật hồ sơ giọng điệu**; chủ quán duyệt.

### 3.5 Đánh giá (E-RP)

- 120 review (60 từ tập vàng người viết, 60 từ mô phỏng có đủ dữ kiện đơn).
- So 3 cấu hình: (a) prompt chung chung, (b) + hồ sơ và chính sách, (c) đầy đủ: + dữ kiện đơn + ví dụ văn phong + kiểm tra.
- 3 người chấm mù, thang 1–5: đúng vấn đề, đúng giọng quán, không hứa sai, tự nhiên. Đo độ đồng thuận (Krippendorff's α).
- Tỷ lệ vi phạm chính sách do code phát hiện (trước khi sửa).
- Trong demo: `edit_ratio` trung bình và tỷ lệ chủ quán gửi gần như nguyên văn (`edit_ratio` < 0,2).

## 4. Hỏi đáp về quán

### 4.1 Những câu chủ quán hay hỏi

| Nhóm | Ví dụ | Công cụ |
|---|---|---|
| Kho | "Còn bao nhiêu ức gà?", "Nguyên liệu nào sắp hết?", "Tháng này hao hụt gà bao nhiêu?" | `ingredient_stock`, `ingredient_alerts`, `ingredient_variance` |
| Món còn | "Gà sốt cay còn mấy phần?", "Món nào có thể hết trước 7h tối?" | `dish_stock`, `stock_alerts` |
| Nhập hàng | "Mai cần đặt gì?", "Bao giờ phải đặt vỏ bánh?" | `ingredient_plan` |
| Bán hàng | "Hôm qua bán bao nhiêu?", "So tuần này với tuần trước", "Giờ nào đông nhất?" | `query_metric` |
| Lãi | "Món nào lãi nhất tháng này?", "Biên lợi nhuận trà đào?" | `menu_matrix`, `query_metric` |
| Khách | "Bao nhiêu % khách quay lại?", "Khách mới tuần này?" | `query_metric` (`repeat_rate`, `new_customers`) |
| Ý kiến | "Tuần này khách chê gì?", "Ai khen món sườn?" | `aspect_stats`, `search_reviews` |
| Dự báo | "Mai mưa không?", "Tối nay cần mấy người?" | `weather_outlook`, `intraday_outlook`, `staffing_plan` |
| Khuyến mãi | "Voucher đang chạy có lời không?" | `promo_performance` |
| Vị trí trong khu | "Quán mình bán chạy so với khu thế nào?" | `market_position` (chỉ trả phân vị, tổng hợp ≥ 5 quán) |

### 4.2 Lớp chỉ số có kiểm soát (không text-to-SQL)

Thay vì cho LLM viết SQL, định nghĩa **danh mục chỉ số** trong `app/metrics/metrics.yaml`:

```yaml
revenue:
  sql: "SUM(net_revenue)"
  source: fact_order
  grains: [hour, day, week, month]
  dims: [dish_id, category, channel_hour_bucket, weekday]
  unit: VND
orders:
  sql: "COUNT(*)"
  source: fact_order
  ...
repeat_rate:
  sql: "..."  # khách có ≥ 2 đơn trong 60 ngày / khách có đơn
  grains: [week, month]
```

Công cụ duy nhất `query_metric(metric, period, grain?, group_by?, filters?, compare_to?)`:

- chỉ nhận tên chỉ số, chiều, bộ lọc có trong danh mục (Pydantic `Literal` sinh từ YAML);
- code dựng SQL tham số hóa, luôn gắn `restaurant_id` từ phiên đăng nhập;
- trả về bảng kèm `evidence_id` (ví dụ `mt:revenue:2026-W49`).

Cách này linh hoạt gần bằng text-to-SQL nhưng an toàn và kiểm thử được. Đây là một điểm nên viết trong báo cáo.

### 4.3 Dữ liệu "sống" và dữ liệu ETL

- Tồn món, tồn nguyên liệu, đơn đang chạy: đọc **trực tiếp** từ CSDL nguồn bằng user chỉ đọc `ai_ro` (file 04), vì ETL trễ vài phút.
- Còn lại đọc từ bảng `fact_*` trong `eatzy_ai_db`.
- Câu trả lời luôn ghi "cập nhật lúc HH:mm".

### 4.4 Luồng và phân tầng chi phí

- **Giai đoạn 1 (tuần 12):** một agent đơn (vòng gọi công cụ của Gemini, tối đa 6 lần gọi) với khoảng 20 công cụ ở trên. Đủ cho tra cứu.
- **Giai đoạn 2:** bộ định tuyến phân loại câu hỏi:
  - `LOOKUP` (tra cứu một hai con số) → agent đơn, nhanh, rẻ;
  - `ANALYSIS`, `PLANNING`, `STRATEGY` → hệ đa tác tử ở file 09.

  Đo độ chính xác của bộ định tuyến và chi phí tiết kiệm được so với luôn chạy đa tác tử.
- **Hỏi lại khi mơ hồ:** "gà" khớp nhiều nguyên liệu thì hỏi lại "Ức gà hay đùi gà?". Câu ngoài phạm vi thì nói rõ không làm được.

### 4.5 Đánh giá (E-QA)

- 150 câu hỏi trên dữ liệu mô phỏng, đáp án tính bằng script SQL độc lập (`eval/qa/gold.py`).
- Chỉ số:
  - đúng số (khớp đáp án, cho phép làm tròn);
  - chọn đúng công cụ;
  - hỏi lại đúng lúc (trên 15 câu cố tình mơ hồ);
  - từ chối đúng (10 câu ngoài phạm vi, 10 câu hỏi dữ liệu quán khác);
  - độ trễ p50, p95 (mục tiêu p95 < 6 giây cho `LOOKUP`), chi phí mỗi câu.

## 5. Bảng mới trong `eatzy_ai_db`

| Bảng | Cột chính |
|---|---|
| `restaurant_profile` | `restaurant_id`, `voice` (JSON), `policies` (JSON), `updated_at`, `updated_by` |
| `recipe_card` | `restaurant_id`, `dish_id`, `component`, `ingredient`, `amount`, `unit`, `per` |
| `kb_document` | `id`, `restaurant_id`, `title`, `body`, `updated_at` (đồng bộ sang ChromaDB) |
| `reply_example` | `id`, `restaurant_id`, `review_id`, `text`, `issue_codes`, `source` (`HISTORY`, `EDITED_DRAFT`) |
| `reply_draft` | `id`, `review_id`, `variant`, `text`, `checks` (JSON), `status`, `final_text`, `edit_ratio`, `created_at`, `sent_at` |
| `decision_outcome` | `id`, `restaurant_id`, `source_type` (`ISSUE_ACTION`, `PROMO`, `MENU_CHANGE`, `HOURS`), `source_id`, `applied_at`, `metric`, `before`, `after`, `test`, `p_value`, `verdict`, `evaluated_at` |
| `owner_preference` | `id`, `restaurant_id`, `text`, `source_action_id`, `active` |

## 6. Định nghĩa "xong"

- [ ] Trình khởi tạo tri thức 5 bước chạy; mô phỏng có tri thức cho 15 quán.
- [ ] `issue_code` trong trích xuất; F1 (khía cạnh, mã) đã đo.
- [ ] `playbook/issues.yaml` phủ mọi mã; chọn tham số bằng code; S14 sinh đúng đề xuất.
- [ ] Vòng `decision_outcome` chạy; `sim daily` áp tác dụng của hành động đã duyệt.
- [ ] Nháp trả lời qua đủ các kiểm tra ở mục 3.3; E-RP đã chạy.
- [ ] `metrics.yaml` có ≥ 25 chỉ số; `query_metric` có test cách ly quán; E-QA đã chạy.
