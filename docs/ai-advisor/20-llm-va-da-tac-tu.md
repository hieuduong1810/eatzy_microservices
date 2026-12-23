# 20. LLM và đa tác tử (CH3, CH4): thiết kế, cách đo, kết quả

Tài liệu này mô tả phần dùng LLM (Gemini) của Eatzy Advisor: trích xuất khía cạnh từ đánh giá (CH3) và hệ đa tác tử có phản biện (CH4). Mọi thứ chạy được và kiểm thử được bằng client giả; số đo thật chỉ có khi đặt khóa API và chạy `eval.run_llm_eval`.

## 1. Trạng thái đo (đọc trước)

| Hạng mục | Trạng thái |
|---|---|
| Mã nguồn, route, kiểm thử bằng client giả (39 kiểm thử) | Xong, đạt |
| Nhãn 400 đánh giá | Có, nhưng **do mô hình (Claude) gán, không phải người** (mục 4) |
| F1 của bộ từ điển so với bộ nhãn đó | Đã đo (mục 6.1) |
| F1 của Gemini (zero-shot, few-shot) so với bộ nhãn đó | Đã đo (mục 6.2): 0,987 và 0,985, là cận trên |
| Độ đúng số liệu đa tác tử so với một tác tử (CH4) | **Chưa đầy đủ**: chỉ có cấu hình một tác tử (mục 6.4); đa tác tử chưa đo xong |

Khi đã chạy, con số nằm ở `eval/llm_eval.json` (nguồn sự thật). Không số nào trong tài liệu này được ước đoán hay lấy từ client giả.

## 2. Cấu trúc mã

```
advisor/llm/
  client.py   GeminiClient (REST, httpx đồng bộ): timeout, thử lại có lùi dần, hạn mức, ghi token và chi phí ước tính theo từng bước
  fake.py     FakeClient cho kiểm thử, không gọi mạng
  extract.py  CH3: schema JSON chặt, 13 mã vấn đề, kiểm tra trích dẫn, fallback từ điển
  tools.py    9 công cụ chỉ đọc bọc các bộ phân tích có sẵn (forecast, inventory, reviews, pricing, menu, hours, doanh thu/đơn)
  critic.py   Phản biện bằng code: đối chiếu mọi con số với kết quả công cụ
  agents.py   Đa tác tử (điều phối -> chuyên gia -> người viết -> phản biện) và chế độ một tác tử
advisor/routes_llm.py   POST /api/v1/ai/advisor/chat/llm, POST /api/v1/ai/advisor/reviews/extract-llm
eval/run_llm_eval.py    đo CH3 và CH4, ghi eval/llm_eval.json
eval/labeling/          bộ mẫu 400, nhãn, hướng dẫn, chấm F1 và kappa
tests/test_llm.py       39 kiểm thử bằng client giả và httpx.MockTransport
```

Không thêm dependency: dùng `httpx` đã có trong `requirements.txt`. `main.py` chỉ thêm một dòng `include_router`.

## 3. Thiết kế

### 3.1 Client Gemini
- Gọi `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`, khóa ở header `x-goog-api-key` (không bao giờ ghi vào log hay phản hồi lỗi).
- Timeout 45 giây (biến `LLM_TIMEOUT_S`), tối đa 3 lần thử lại cho 408/429/5xx và lỗi mạng, lùi dần có nhiễu. 400/401/403 không thử lại.
- Hạn mức mỗi lượt (`Budget`): số lần gọi và tổng token. Vượt thì ném `BudgetExceeded`; trích xuất rơi về từ điển, hỏi đáp rơi về bộ quy tắc `chat.answer`.
- Chi phí: token vào/ra lấy từ `usageMetadata` (token "suy nghĩ" tính như token ra); USD = token × đơn giá. Đơn giá mặc định 0,30 và 2,50 USD cho 1 triệu token là **ước tính**, đặt lại bằng `LLM_PRICE_IN_PER_M` và `LLM_PRICE_OUT_PER_M` theo bảng giá hiện hành của mô hình đang dùng. Sổ chi phí tách theo bước (`router`, `select_*`, `finding_*`, `writer`, `fix`, `extract_*`).
- `GEMINI_THINKING_BUDGET` (tùy chọn) gửi `thinkingConfig.thinkingBudget` để giảm token suy nghĩ ở mô hình hỗ trợ.

### 3.2 Trích xuất (CH3)
- Đầu ra theo `responseSchema`: mỗi đánh giá có `sentiment` (positive, negative, neutral, mixed), `issues` (mã trong đúng 13 mã của `playbook.ISSUES`, kèm `quote`), `aspects` (khía cạnh và cảm xúc).
- Kiểm tra bằng code, không tin LLM: mã lạ hoặc sai schema thì bỏ cả phần tử; `quote` phải xuất hiện nguyên văn (sau khi bỏ dấu và chuẩn hóa) trong đánh giá, nếu không thì vấn đề đó bị loại và đếm vào `dropped_unsupported`.
- Lỗi mạng, JSON hỏng, thiếu id hoặc hết hạn mức: phần tử đó dùng `reviews.analyze_text` (đánh dấu `source: dictionary_fallback`).
- Chống chèn lệnh: đánh giá nằm trong thẻ `<review>` được mô tả là dữ liệu không tin cậy; ký tự `<` trong đánh giá bị thay để không đóng thẻ giả.
- Hai chế độ: zero-shot và few-shot. Ba ví dụ few-shot do nhóm tự viết, không lấy từ bộ 400 đánh giá cần chấm.

### 3.3 Đa tác tử (CH4)
```
câu hỏi -> Điều phối (chọn 1-3 chuyên gia)
        -> Chuyên gia review | demand_ops | pricing_menu:
             mỗi chuyên gia chỉ được gọi công cụ của mình (vi phạm bị ghi vào `violations`),
             tối đa 4 lần gọi công cụ, rồi viết "phát hiện"
        -> Người viết gộp thành câu trả lời có trích nguồn [tên_công_cụ]
        -> Phản biện (code): mọi số phải có trong kết quả công cụ
             sai -> yêu cầu viết lại (tối đa 2 vòng) -> còn sai -> lược bỏ câu chứa số sai
```
- Công cụ là hàm Python gọi đúng bộ phân tích có sẵn; `restaurant_id` lấy từ JWT, không phải tham số LLM điền; tham số số nguyên bị kẹp trong khoảng cho phép; không có text-to-SQL.
- **Phản biện** (`critic.verify`): rút mọi số trong câu trả lời, hiểu cách viết Việt (`12.345.678`, `3,5`, `25%`). Số hợp lệ nếu khớp theo độ làm tròn đang hiển thị một giá trị trong kết quả công cụ, hoặc số phần tử của danh sách, hoặc dạng phần trăm (x100), hoặc nghìn/triệu, hoặc có trong câu hỏi. Ngày tháng trong kết quả công cụ cũng được tính. Danh sách đánh số đầu dòng không bị tính. Trích dẫn `[tên]` phải là công cụ đã chạy.
- **Một tác tử**: một lượt chọn công cụ trong toàn bộ 9 công cụ rồi một lượt viết; phản biện bật hoặc tắt được. Bốn cấu hình đo: A một tác tử, B một tác tử có phản biện, C đa tác tử, D đa tác tử có phản biện (rút từ mục 8.2 của file 09; chưa làm cấu hình E).
- Nếu LLM hỏng giữa chừng (`LLMError`), câu trả lời rơi về bộ quy tắc `chat.answer` và ghi `fallback: true`.
- Giới hạn của phản biện: nó kiểm tra **con số và nguồn trích dẫn**, không kiểm tra nhân quả hay chất lượng diễn đạt; câu có số nhưng sai ngữ cảnh (số đúng nhưng gán nhầm món) vẫn lọt. Đo độ đúng nghĩa cần người chấm.

### 3.4 Route
Cả hai route xác thực JWT như các route cũ (`auth.current_restaurant`), lấy quán từ token.

| Route | Nội dung |
|---|---|
| `POST /api/v1/ai/advisor/chat/llm` | Body `{message, mode: "multi"\|"single", critic: bool}`. Mặc định `multi` có phản biện. Trả `answer`, `agents`, `tools`, `critic`, `trace`, `usage`, `fallback`. |
| `POST /api/v1/ai/advisor/reviews/extract-llm` | Body `{review_ids?, limit?, few_shot?}` (tối đa 50). Chỉ đọc đánh giá **của quán trong token**; không nhận văn bản tự do (tránh thành cổng gọi LLM miễn phí). |

Chưa đặt khóa: 503 với thông báo "Chức năng LLM chưa bật: chưa cấu hình GOOGLE_API_KEY...". Nhà cung cấp lỗi: 502. Mỗi request một client riêng nên hạn mức (24 lần gọi, 80.000 token) và sổ chi phí tách biệt. `GET /status` đã có trường `llm` cho biết có khóa hay chưa.

## 4. Bộ nhãn và vì sao gọi là "nhãn do mô hình gán"

`eval/labeling/reviews_400.csv` là 400 đánh giá lấy từ cột `comment` của DB đánh giá **mô phỏng**, phân tầng theo số sao (1 sao chỉ có 11 đánh giá có chữ nên phần thiếu chuyển sang tầng 2 sao) và quán, tối đa 2 đánh giá trùng nguyên văn, hạt giống cố định. Tệp không chứa đáp án của bộ mô phỏng, kết quả của từ điển, hay của LLM.

`eval/labeling/labels_claude.csv` là nhãn **do mô hình Claude gán** (cột `annotator=claude`): mô hình đọc từng đánh giá và gán nhãn theo `huong-dan-gan-nhan.md`, độc lập với từ điển và với Gemini (không xem đầu ra của hai bộ này trước khi gán). Đây **không phải nhãn người**. Mọi tên cột, tệp và số liệu giữ cách gọi này. Nếu sau này có người gán, đặt vào `labels_human.csv` cùng định dạng và chạy lại `score_labels` để so với nhãn mô hình (Cohen kappa giữa hai người gán) trước khi coi là bộ vàng.

Lượt 2: 50 mẫu (mỗi mẫu thứ 8) được mô hình gán lại để đo độ nhất quán của chính nó. Lượt 2 làm trong cùng phiên với lượt 1 nên **không hoàn toàn độc lập**; kappa 1,0 trên 50 mẫu chủ yếu cho thấy quy ước gán rõ ràng, không chứng minh nhãn đúng.

Hạn chế khi diễn giải:
- Văn bản đánh giá do mẫu câu sinh ra, nên mọi F1 là **cận trên**; không suy ra độ chính xác trên đánh giá người thật.
- F1 so với nhãn mô hình là độ đồng thuận với một bộ gán là mô hình. Quy ước của người gán ảnh hưởng kết quả (ví dụ "mùi lạ" được gán `NOT_FRESH`, "bình thường thôi" không có mã nào).

## 5. Cách chạy

Đặt khóa **chỉ bằng biến môi trường**, không ghi vào tệp được commit:

```
# Trong thư mục eatzy_microservices; .local/gemini.env nằm trong .gitignore, dạng
#   GOOGLE_API_KEY=...        GEMINI_MODEL=gemini-3.5-flash-lite
docker run --rm -v "$PWD/eatzy-ai-service:/app" -w /app --env-file .local/gemini.env \
  --add-host host.docker.internal:host-gateway -e ADVISOR_DB_URL=... -e ADVISOR_TODAY=2026-12-09 \
  --entrypoint python eatzy-ai-merged -m eval.run_llm_eval            # CH3 và CH4 -> eval/llm_eval.json
# --ch3 | --ch4 | --restaurant-id N | --limit N (chạy thử rẻ) | --selftest (client giả, không mạng, không ghi kết quả)
```
Dịch vụ thật đọc cùng biến (`GOOGLE_API_KEY` hoặc `GEMINI_API_KEY`, `GEMINI_MODEL`). Mô hình `gemini-2.5-flash` đã bị khóa với tài khoản mới nên mặc định trong `advisor/config.py` là `gemini-3.5-flash-lite`.

Lệnh chấm nhãn (không cần khóa): `python -m eval.labeling.score_labels` (kappa lượt 1 so với lượt 2, F1 của từ điển so với nhãn). Dựng lại nhãn từ tệp thô: `python -m eval.labeling.build_labels`. Sinh lại mẫu: `python -m eval.labeling.make_sample`.

Kiểm thử: `python -m pytest tests/test_llm.py` (cần `pip install pytest`, image chưa có sẵn; các kiểm thử cũ dùng `unittest` nên cũng chạy được bằng `python -m unittest`).

## 6. Cách đo và kết quả

### 6.1 CH3: từ điển so với nhãn mô hình (đã đo, 400 đánh giá, không cần khóa)
Lệnh `score_labels`. Micro trên 13 mã vấn đề: precision 0,916, recall 0,980, F1 0,947 (197 đúng, 18 dư, 4 sót).

Lỗi đáng chú ý: `COLD_FOOD` precision 0,581 (13 dư) và `TOO_SALTY` precision 0,625 (3 dư). Nguyên nhân khả dĩ (chưa kiểm từng dòng): mẫu `nguoi` của `COLD_FOOD` khớp "nguội" trong tên món "thịt nguội" và cả "người" trong "(1 người)" sau khi bỏ dấu, còn `TOO_SALTY` khớp "mặn" trong tên món "xôi mặn". `reviews.load` loại tên món trước khi dò, nhưng bộ đo này gọi `analyze_text` không truyền tên món để so công bằng với LLM (LLM cũng không được cho danh sách tên món). Vì vậy 0,947 là F1 của từ điển **không có danh sách tên món**.

### 6.2 CH3: Gemini so với nhãn do mô hình gán (đã chạy)
Chạy `gemini-3.5-flash-lite`, 400 đánh giá, lô 10 đánh giá mỗi lần gọi, nhiệt độ 0, lần chạy 23/12/2026 (`eval/llm_eval.json`, khối `ch3`). Không có phần tử nào phải rơi về từ điển và không có vấn đề nào bị loại vì thiếu trích dẫn trong lần chạy cuối.

| Bộ trích xuất | Mã vấn đề: P / R / F1 (micro) | F1 cặp (khía cạnh, cảm xúc) | Độ chính xác cảm xúc | Khớp tuyệt đối tập mã |
|---|---|---|---|---|
| Từ điển (không có tên món) | 0,916 / 0,980 / 0,947 | 0,967 | 0,915 | 0,950 |
| Gemini zero-shot | 0,995 / 0,980 / 0,987 | 0,935 | 0,965 | 0,988 |
| Gemini few-shot | 1,000 / 0,970 / 0,985 | 0,939 | 0,958 | 0,985 |

Chi phí zero-shot: 40 lần gọi, 65.340 token (33.484 vào, 31.856 ra), ước tính 0,09 USD theo đơn giá mặc định (chưa đối chiếu bảng giá của mô hình này). Few-shot: 74.236 token.

Đọc kết quả:
- Đây là độ đồng thuận với **một bộ gán là mô hình khác** (Claude), trên văn bản do mẫu câu sinh ra. Hai mô hình cùng có xu hướng hiểu câu như nhau và văn bản rất sạch, nên F1 gần 1 là **cận trên**, không nói về đánh giá người thật. Few-shot không tốt hơn zero-shot một cách đo được (chênh 0,002, trong sai số của 4 trường hợp).
- Cả Gemini và từ điển đều có recall 0,97-0,98 (sót 4-6 vấn đề trên 201 vấn đề trong nhãn); chưa phân tích từng trường hợp sót. Lợi thế của LLM so với từ điển ở đây là **precision** (0,995 so với 0,916; từ điển bị tên món và "(1 người)" đánh lừa vì không được truyền tên món) và cảm xúc.
- F1 cặp (khía cạnh, cảm xúc) của LLM thấp hơn từ điển (0,935 so với 0,967) với precision cặp chỉ 0,897: LLM nêu nhiều cặp hơn nhãn; chưa phân tích nguyên nhân (có thể do quy ước gán khía cạnh khen).
- Chi tiết từng mã nằm trong `eval/llm_eval.json`.
### 6.3 CH4: đa tác tử so với một tác tử
36 câu hỏi (12 mẫu × 3 cách hỏi; tra cứu, chẩn đoán, dự báo, chiến lược, tổng hợp) trên một quán. Đáp án là kết quả công cụ **chạy trực tiếp** (độc lập với vết của tác tử). Chỉ số mỗi cấu hình A–D:
- Độ đúng số liệu: tỉ lệ con số trong câu trả lời khớp kết quả công cụ tham chiếu; tỉ lệ câu có mọi số đúng.
- Độ phủ số liệu chính: tỉ lệ số liệu then chốt của câu hỏi có mặt trong câu trả lời.
- Tỉ lệ gọi đúng công cụ tham chiếu.
- Số câu phản biện sửa, số vòng sửa, số ý bị lược, số số sai ban đầu (trước phản biện).
- Token, USD, số lần gọi LLM và độ trễ p50, p95 mỗi câu.
- So cặp theo câu D với A, B với A, D với C bằng Wilcoxon signed-rank (`scipy`).
Chỉ đo số liệu, **chưa đo chất lượng diễn đạt và tính hữu ích** (cần người chấm mù như mục 8.3 của file 09). Bộ 36 câu nhỏ hơn 80 câu trong kế hoạch; câu hỏi sinh theo mẫu nên đa dạng hạn chế.

### 6.4 Kết quả CH4 đã chạy (CHƯA ĐẦY ĐỦ)
Lần chạy 23/12/2026 với `gemini-3.5-flash-lite`, 36 câu hỏi, một quán, `LLM_MIN_INTERVAL_S=2`. Mạng và Docker trên máy chạy không ổn định (nhiều lỗi 429 và `ConnectError`, Docker Desktop phải khởi động lại giữa chừng), nên **chỉ hai cấu hình một tác tử hoàn tất**; hai cấu hình đa tác tử (C, D) chạy rất chậm và chưa có số khi viết tài liệu này. Số dưới đây lấy từ dòng tóm tắt in ra khi chạy (chưa có tệp chi tiết từng câu), và **chưa kết luận được đa tác tử có hơn một tác tử hay không**.

| Cấu hình | Số liệu đúng | Phủ số liệu chính | Token/câu | USD/câu (ước tính) |
|---|---|---|---|---|
| A: một tác tử, không phản biện | 0,981 | 0,833 | 1.127 | 0,0008 |
| B: một tác tử, có phản biện | 0,944 | 0,786 | 1.145 | 0,0008 |
| C: đa tác tử, không phản biện | chưa có | chưa có | chưa có | chưa có |
| D: đa tác tử, có phản biện | chưa có | chưa có | chưa có | chưa có |

Cách đọc A so với B (đừng hiểu là phản biện làm xấu đi): "số đúng" ở đây so với kết quả công cụ **tham chiếu do script chạy với tham số cố định** (ví dụ 7 ngày). Tác tử tự chọn tham số (ví dụ 30 ngày) cho ra số đúng nhưng khác tham chiếu, bị tính là sai. Phản biện trong B chỉ bảo đảm số khớp với **kết quả công cụ mà tác tử đã gọi**, không bảo đảm khớp tham chiếu. Hai cấu hình cũng dùng hai lần gọi LLM độc lập (nhiệt độ 0,2) nên chênh lệch 0,037 trên 36 câu nằm trong dao động ngẫu nhiên. Cần so theo từng câu (`paired_*` trong `llm_eval.json` khi chạy xong) trước khi kết luận.

Muốn có số đầy đủ: chạy lại `python -m eval.run_llm_eval --ch4` khi mạng ổn định (ước 1-2 giờ với giãn nhịp 2 giây; có thể giảm bằng `--limit 12`). Nếu lần chạy ngày 23/12 đã kết thúc sau khi tài liệu này được viết, `eval/llm_eval.json` sẽ có khối `ch4` đầy đủ và khối đó mới là nguồn sự thật.

## 7. Việc cần người dùng làm
1. Giữ khóa trong `.local/gemini.env` hoặc biến môi trường của container; **không commit**. Khóa đã từng được dán vào cuộc trò chuyện nên nên xem xét đổi khóa sau đồ án.
2. Nếu muốn nhãn người: gán `reviews_400.csv` theo `huong-dan-gan-nhan.md` (ít nhất 100 mẫu bởi hai người), điền `labels_human.csv`, chạy `score_labels --gold eval/labeling/labels_human.csv`.
3. Chất lượng diễn đạt của hỏi đáp cần người chấm mù; chưa có.
