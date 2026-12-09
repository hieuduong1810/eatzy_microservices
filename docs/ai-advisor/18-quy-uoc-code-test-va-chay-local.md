# 18 — Quy ước code, kiểm thử, và cách chạy trên máy

File này để ai trong nhóm cũng dựng được môi trường và viết code giống nhau. Đọc trước khi viết dòng code đầu tiên.

## 1. Nhánh và commit

- Nhánh tích hợp của đề tài: `feat/ai-review-insights` (eatzy_microservices). Mỗi việc tách nhánh con từ đây: `ai/<tuần>-<việc>`, ví dụ `ai/w02-weather-client`, `ai/w04-review-extract`.
- Thay đổi ở service Java (file 14) cũng đi trên nhánh con, merge vào `feat/ai-review-insights`, **không** sửa thẳng `main`.
- Frontend: `eatzy_frontend` làm trên `main` theo quyết định của nhóm; mỗi trang một nhánh ngắn hạn nếu nhiều người cùng sửa.
- Commit theo dạng `ai(review): trích xuất issue_code` / `restaurant(inventory): trừ kho theo định mức`. Một commit một ý.
- PR vào `feat/ai-review-insights` cần: test xanh, checklist "xong" của mục tương ứng được đánh dấu, ảnh chụp nếu có giao diện.
- Cuối mỗi giai đoạn (tuần 3, 10, 16), merge `feat/ai-review-insights` vào `main` sau khi cả nhóm xem.

## 2. Môi trường trên máy

### 2.1 Thành phần

| Thành phần | Cách chạy | Ghi chú |
|---|---|---|
| MariaDB | Đang chạy ngoài compose, trên máy, cổng **3307** (`LOCAL_DB_HOST`, `LOCAL_DB_PORT` trong `docker-compose.yml`) | Mỗi người dùng **CSDL riêng trên máy mình**. Không nạp mô phỏng vào CSDL dùng chung hay production. |
| Kafka, Redis, Eureka, config, các service Java | `docker compose up -d` như hiện tại | |
| `eatzy-ai-service` (api) | Docker, hoặc `uvicorn app.main:app --reload --port 8089` khi đang code | |
| `eatzy-ai-worker` | `python -m app.worker` | Thêm vào compose ở tuần 1 |
| ChromaDB | Container `chromadb/chroma`, có volume | Thêm vào compose |
| Bộ mô phỏng | `python -m eatzy_sim ...` trong `tools/eatzy-sim` | Chạy tay, không chạy trong compose |

### 2.2 Python

- Python **3.12** (đúng như `Dockerfile` hiện có). Trên Windows cài từ python.org, **không** dùng bản Microsoft Store (lệnh `python` có thể bị trỏ nhầm).
- Môi trường ảo: `python -m venv .venv`, sau đó `.venv\Scripts\activate` (Windows) hoặc `source .venv/bin/activate`.
- Phụ thuộc: chuyển sang `pyproject.toml` có ghim phiên bản (hoặc `requirements.txt` + `requirements-dev.txt`). Tách: `ai-service` và `eatzy-sim` có phụ thuộc riêng.
- Công cụ: `ruff` (lint và format), `mypy` (kiểm kiểu, chế độ vừa phải), `pytest`, `pytest-asyncio`, `pre-commit`.

### 2.3 Tạo CSDL và user

Script `scripts/ai/init_db.sql` (viết ở tuần 1):

```sql
CREATE DATABASE IF NOT EXISTS eatzy_ai_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS eatzy_sim_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'ai_rw'@'%' IDENTIFIED BY '...';
CREATE USER IF NOT EXISTS 'ai_ro'@'%' IDENTIFIED BY '...';
CREATE USER IF NOT EXISTS 'sim_rw'@'%' IDENTIFIED BY '...';
GRANT ALL ON eatzy_ai_db.* TO 'ai_rw'@'%';
GRANT SELECT ON eatzy_restaurant_db.* TO 'ai_ro'@'%';   -- lặp cho các DB nguồn
GRANT ALL ON eatzy_sim_db.* TO 'sim_rw'@'%';
-- sim_rw cần INSERT/UPDATE/DELETE trên các DB nguồn để nạp dữ liệu; chỉ cấp trên máy dev
```

Tên DB nguồn kiểm tra lại trong `application.yml` từng service (dạng `eatzy_*_db`).

### 2.4 Trình tự dựng từ đầu (người mới vào nhóm)

```powershell
# 1. Service Java chạy lần đầu để Hibernate tạo bảng (kể cả bảng mới ở file 14)
docker compose up -d
# 2. Tạo DB AI và user
mysql -h 127.0.0.1 -P 3307 -u root -p < scripts/ai/init_db.sql
# 3. Migration eatzy_ai_db
cd eatzy-ai-service; alembic upgrade head
# 4. Tải thời tiết thật từ 01/09 và lịch
python -m app.cli weather backfill --since 2026-09-01
python -m app.cli calendar build --year 2026 --year 2027
# 5. Sinh và nạp dữ liệu mô phỏng (dừng các service Java đang ghi trước khi nạp)
cd ../tools/eatzy-sim; python -m eatzy_sim init --config world.yaml --seed 42
python -m eatzy_sim backfill --until yesterday
# 6. Dựng dữ liệu AI
cd ../../eatzy-ai-service; python -m app.cli etl full; python -m app.cli reviews backfill
python -m app.cli forecast train; python -m app.cli forecast predict
```

Sau bước 6, đăng nhập app chủ quán bằng tài khoản quán mô phỏng (danh sách in ra ở bước 5, lưu trong `tools/eatzy-sim/DEMO_ACCOUNTS.md`, file này nằm trong `.gitignore`; mật khẩu chỉ là giá trị thử nghiệm của máy dev).

Có lệnh gộp `scripts/ai/bootstrap.ps1` và `bootstrap.sh` chạy cả 6 bước.

### 2.5 Ảnh chụp dữ liệu cho cả nhóm

Sinh mô phỏng và chạy LLM cho 10.000 review tốn thời gian và tiền. Sau khi một người chạy xong:

- `mysqldump` các DB nguồn, `eatzy_ai_db`, `eatzy_sim_db` thành `snapshot-YYYYMMDD.sql.gz`;
- lưu ở nơi lưu trữ chung của nhóm (không commit vào git);
- người khác chỉ cần nạp lại, bỏ qua bước 5 và `reviews backfill`.

Ghi `sim_run_id`, `seed` và phiên bản prompt trong `snapshot-YYYYMMDD.md` đi kèm.

## 3. Quy ước code Python

- Cấu trúc thư mục theo file 04. Mỗi module có `service.py` (logic), `repo.py` (truy vấn), `schemas.py` (Pydantic), `jobs.py` (lịch), `router.py` (API).
- **Mọi truy vấn** nhận `restaurant_id` làm tham số bắt buộc đầu tiên. Không có hàm repository nào đọc "toàn bộ".
- Mọi câu SQL đọc DB của service khác nằm trong `app/etl/sources.py` (một chỗ, dễ sửa khi schema Java đổi).
- Tiền: `int` (VND). Tỷ lệ: `float` 0–1, hiển thị mới đổi sang %.
- Thời gian: `datetime` có múi giờ (UTC) trong code; `biz_date` là `date` theo giờ Việt Nam. Hàm tiện ích duy nhất `app/core/time.py`.
- LLM: chỉ gọi qua `app/llm/client.py`. Prompt là file `.md` có số phiên bản trong tên (`review_extract_v3.md`). Mỗi lời gọi ghi `llm_call`.
- Mô hình học máy: lưu file mô hình ở `models/<tên>/<model_version>/` (volume), kèm `metadata.json` (feature, tham số, dữ liệu train đến ngày nào, chỉ số validation).
- Không dùng `print`; dùng logger có cấu trúc.

## 4. Kiểm thử

| Loại | Công cụ | Bắt buộc cho |
|---|---|---|
| Unit | `pytest` | Mọi công thức: newsvendor, copula, ΔProfit, Kasavana–Smith, kiểm định nhị thức, chọn tham số playbook, kiểm tra trích dẫn |
| Cách ly dữ liệu | `pytest` + CSDL test | Mọi endpoint và công cụ agent: quán A gọi không thấy dữ liệu quán B (test sinh tự động từ danh sách router) |
| Hợp đồng sự kiện | file JSON mẫu ở `docs/ai-advisor/contracts/` | Consumer Python đọc đúng payload; producer Java có test tương ứng (file 14, mục 9) |
| LLM | Ghi lại phản hồi (cassette) bằng `vcrpy` hoặc mock `llm/client.py` | Test pipeline không gọi API thật; chạy thật chỉ trong `eval/` |
| Mô hình | Test "khói" trên dữ liệu nhỏ có seed cố định | Train và predict chạy hết, đầu ra đúng schema, phân vị không cắt nhau |
| Mô phỏng | Test thống kê với seed | Tổng đơn trong khoảng kỳ vọng; hiệu ứng mưa đúng dấu; không có đơn khi quán đóng cửa; số liệu khớp giữa các bảng |
| Java | JUnit, `@EmbeddedKafka` | File 14 |

CSDL test: MariaDB container riêng (Testcontainers cho Python, hoặc compose `docker-compose.test.yml`). Không dùng SQLite cho test liên quan SQL, vì khác cú pháp.

CI: thêm job Python vào `.github/workflows/cicd.yml`, chạy `ruff`, `mypy`, `pytest` cho `eatzy-ai-service` và `tools/eatzy-sim`. Job `eval/` **không** chạy trong CI (tốn tiền); chạy tay và lưu kết quả.

## 5. Thực nghiệm có thể lặp lại

- Mỗi thí nghiệm là một file cấu hình `eval/configs/E*.yaml` và một lệnh: `python -m eval.run E3`.
- Kết quả lưu `eval/results/E3/<ngày>-<git_sha>/` gồm: `metrics.json`, bảng CSV, hình, `config.yaml` đã dùng, `seed`.
- Bảng trong file 11 chỉ được điền từ các thư mục kết quả này, ghi kèm đường dẫn.
- Thí nghiệm có gọi LLM ghi tổng token và chi phí.

## 6. Ngân sách LLM

Ước tính để chủ động (kiểm tra bảng giá Gemini tại thời điểm làm, giá có thể đổi):

| Việc | Số lời gọi | Ghi chú |
|---|---|---|
| Sinh văn bản review mô phỏng | ~10.000 review, lô 20 → ~500 lời gọi | Flash-Lite |
| Trích xuất review (backfill) | ~10.000 review, lô 15 → ~700 lời gọi; nhân số phiên bản prompt thử | Flash-Lite |
| Thí nghiệm trích xuất | vài nghìn review × 4–6 cấu hình | |
| Đánh giá giai đoạn 2 | 80 câu × 5 cấu hình × 2–3 lần chạy | Tốn nhất; chạy khi đã ổn định |
| Vận hành hằng ngày | bản tin 15 quán, nháp trả lời, chat demo | Nhỏ |

Quy tắc: luôn thử trên 50 mẫu trước khi chạy toàn bộ; cache theo khóa `(prompt_version, input_hash)`; đặt `LLM_DAILY_BUDGET_USD`.

## 7. Định nghĩa "xong" chung cho mọi việc

- [ ] Code có test; test xanh trên máy và CI.
- [ ] Chạy được trên dữ liệu mô phỏng đầy đủ, không chỉ dữ liệu nhỏ.
- [ ] Có log và `job_run` (nếu là job).
- [ ] Tài liệu tương ứng trong `docs/ai-advisor/` đã cập nhật nếu thiết kế thay đổi khi làm (ghi ngắn lý do).
