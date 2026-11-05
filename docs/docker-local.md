# Chạy Eatzy bằng Docker trên máy phát triển

Người mới nhận repo: bắt đầu ở [README hướng dẫn đầy đủ](../README.md), gồm MariaDB, seed toàn bộ DB, khởi tạo `.env`/JWT, Redis, tài khoản và kiểm thử luồng. Tài liệu bên dưới giữ các ghi chú vận hành chi tiết.

Chạy từ thư mục root `eatzy-microservices`.

<a id="team-handoff-20261102"></a>
## Nhận bản backend cho team — 02/11/2026

Các thay đổi nghiệp vụ đã có thể kiểm thử trên DB giả lập mới, nhưng checkout source chưa thay cho chuẩn bị môi trường:

1. Giữ cấu hình DB/SMTP/JWT/provider hiện có trong `.env` riêng. Bổ sung các biến trong [mẫu biến mới](../config/backend-handoff.env.example); mẫu cố ý để trống, không chứa secret dùng chung. Compose dùng `INTERNAL_<SERVICE>_TOKEN` để ánh xạ đồng nhất token gửi/nhận. Mỗi token cần ít nhất 32 ký tự ngẫu nhiên, còn `OTP_DELIVERY_KEY` phải là Base64 của đúng 32 byte.
2. Tạo **một giá trị mới cho từng biến** bằng đoạn PowerShell dưới đây, lưu vào `.env` và phân phối riêng cho các replica cần dùng. Không tạo lại OTP key mỗi lần khởi động; không commit `.env` hoặc keystore.
3. Keystore RSA phải có khóa ít nhất 2048 bit, alias `eatzy`; đường dẫn/mật khẩu phải khớp `JWT_KEYSTORE_FILE`/`JWT_KEYSTORE_PASSWORD`. Đăng nhập lại nếu dùng phiên cũ chưa có session ID.
4. Với DB đang có dữ liệu, chạy preflight và thử migration trên bản restore trước. DB chưa có Flyway history không được tự baseline để vượt lỗi. DB mới còn cần dữ liệu vai trò nghiệp vụ, tài khoản quản trị do người vận hành tạo và các cấu hình phí bắt buộc; migration schema không tự cấp tài khoản quản trị hoặc đoán cấu hình kinh doanh.
5. Dùng cả thay đổi web đi kèm cho checkout, phân trang, KYC và hợp đồng API. Sau khi cấu hình xong, chạy `docker compose config --quiet`, rồi `scripts/start-local.ps1`. Chưa triển khai bản này lên server thật.

```powershell
$taskSecretBytes = New-Object byte[] 32
$taskRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $taskRandom.GetBytes($taskSecretBytes)
    [Convert]::ToBase64String($taskSecretBytes)
} finally {
    $taskRandom.Dispose()
}
```

Trong môi trường local ngày 02/11, đã bổ sung tám key còn thiếu vào `.env` bị Git bỏ qua và kiểm tra keystore RSA 2048 bit. Sau đó, theo phê duyệt của owner, đã nâng cả tám schema local qua bước backup/restore-test, bảo toàn các cột dữ liệu cũ ở 35 bảng / 2.675 dòng. Auth, Gateway và proxy frontend đã hết lỗi 503 trong phép thử đăng nhập sai có chủ đích. Secret và DB không đi theo commit: môi trường team/production vẫn cần cấu hình và adoption riêng. Ba đơn lịch sử chưa có Saga cùng một review thiếu target ID được giữ nguyên để đối soát riêng.

Auth cần `OTP_DELIVERY_KEY` riêng, Base64 của 32 byte ngẫu nhiên; giữ ổn định giữa các lần chạy/replica để đọc được job mail đang chờ. Không dùng key JWT hay commit key vào Git. Đăng ký thành công nghĩa là user/challenge/job gửi OTP đã commit; SMTP được worker gửi sau đó, có retry hữu hạn.

Compose local mặc định tắt riêng SMTP health probe để `/actuator/health` không chờ máy chủ email bên ngoài. Gửi email vẫn dùng cấu hình SMTP bình thường; health `UP` không chứng minh gửi OTP thành công. Đặt `LOCAL_MAIL_HEALTH_ENABLED=true` nếu cần bật lại probe này.

Từ bộ migration mới, DB trống được Flyway tạo bằng `V1__initial_schema.sql`; Hibernate chỉ `validate`. DB đã có bảng nhưng chưa có Flyway history sẽ bị từ chối. Không bật `baseline-on-migrate` để vượt lỗi. Kiểm chứng trên DB tạm bằng `scripts/verify-schema-migrations.ps1`; kiểm tra dữ liệu cũ trên bản restore bằng `scripts/sql/legacy-preflight.sql`, rồi lập migration/adoption theo schema thực tế.

## Lệnh chạy hằng ngày

Tại root backend, mở Docker Desktop rồi chạy:

```powershell
docker compose up -d --build
```

Compose local dùng `Dockerfile.local`: Java 17 và Gradle wrapper chạy trong build stage, tự build 11 JAR từ source. Không cần chạy `prepareDockerArtifacts` trên Windows trước. Lần đầu cần mạng để tải image/Gradle/dependency; các lần sau dùng cache. JAR cũ trong `docker-artifacts/` trên host không được dùng cho cách build local này. Dockerfile của pipeline release vẫn giữ cơ chế dùng JAR do CI chuẩn bị.

Đợi `eatzy-auth-service` và `eatzy-api-gateway` healthy trước khi thử đăng nhập:

Auth được phép khởi động tối đa 10 phút trước khi bắt đầu tính các lần healthcheck thất bại (`LOCAL_AUTH_START_PERIOD`, mặc định `600s`). Khi bật đồng thời toàn bộ stack, đã quan sát Auth mất khoảng 320 giây. Probe vẫn chạy trong thời gian này và chuyển healthy ngay khi service sẵn sàng; đây không phải tối ưu tốc độ khởi động. Nếu Compose đã dừng vì dependency nhưng Auth sau đó healthy, chạy lại `docker compose up -d` để bật Gateway còn chờ.

```powershell
docker compose ps
```

Nếu muốn script tự chờ healthcheck, vẫn có thể dùng:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-local.ps1
```

`-SkipBuild` chỉ dùng khi image đã có và chưa sửa source. Java trên host chỉ cần cho các lệnh Gradle/test chạy ngoài Docker, không phải điều kiện của lệnh Compose ở trên.

Tại root frontend, với dependency workspace đã cài:

```powershell
npm run dev
```

Đây là lệnh chạy script hiện có `turbo run dev`; không phải `npm dev`. Khi cần cài dependency, repo vẫn dùng `pnpm install --frozen-lockfile`, giữ nguyên pnpm lockfile. Development mặc định gọi backend `http://127.0.0.1:8080`; Socket dùng `http://localhost:8080/ws`. Nếu có env override thì đặt về local và khởi động lại frontend.

Nếu đăng nhập trả **503**, đọc log Auth/Gateway. Lỗi `Found non-empty schema ... but no schema history table` nghĩa là DB cũ chưa được adopt vào Flyway; build lại image không tự giải quyết được. Không tự bật `baseline-on-migrate` để bỏ qua. Cần backup, thử nâng schema trên bản restore, kiểm chứng dữ liệu rồi mới áp dụng một lần theo kế hoạch được duyệt.

## Dịch vụ và dữ liệu local

- `docker-compose.yml` là cấu hình dùng trên máy phát triển.
- MariaDB dùng bản đang có trên máy host, mặc định cổng 3307; không tạo DB container mới.
- Có thể đổi host/cổng local bằng `LOCAL_DB_HOST` và `LOCAL_DB_PORT` trong `.env`.
- Username/password database lấy từ `.env`.
- Redis local chạy trong Compose, dùng volume `eatzy-redis-data` và mật khẩu `REDIS_PASSWORD`.
- Các container dùng `redis:6379`, không dùng địa chỉ Redis remote trong `.env`.
- Redis không mở cổng ra máy host; các ứng dụng trong mạng Compose truy cập trực tiếp.
- Kafka/Zookeeper nằm trong Compose.
- Auth mount file `eatzy-auth-service/src/main/resources/eatzy.jks`.
  Có thể đổi bằng `JWT_KEYSTORE_FILE`; file phải tồn tại thật.
- Flyway quản lý schema; Hibernate chỉ validate. DB cũ cần bước adoption đã kiểm chứng, không được để Hibernate tự sửa bảng.

Các JVM local mặc định dùng heap tối đa 384 MB; có thể đổi qua `LOCAL_JAVA_TOOL_OPTIONS`.
Đây là cấu hình cho Docker local, không đổi JVM production.

## Production

`docker-compose.prod.yml` dùng địa chỉ DB/Redis trong `.env` của server.
Keystore mặc định là `./eatzy.jks` trên server hoặc đường dẫn `JWT_KEYSTORE_FILE` được cấu hình.

Pipeline phát hành chuẩn bị JAR/image trước khi deploy. Server thường chạy:

```sh
docker compose -f docker-compose.prod.yml pull
docker compose -f docker-compose.prod.yml up -d --no-build
```

Nếu build source bằng file prod trên máy phát triển, vẫn phải chạy task tạo JAR,
cấu hình DB/Redis phù hợp và cung cấp đúng keystore trước.
`localhost` bên trong container không phải máy Windows host.

## Kiểm tra lỗi

```powershell
docker compose ps -a
docker compose logs --tail 100 <service>
docker compose logs --tail 100 eatzy-config-server
docker compose logs --tail 100 eatzy-auth-service
```

- Thiếu `docker-artifacts/...jar`: chạy `prepareDockerArtifacts`.
- Không có Java 17: cài JDK 17 hoặc dùng tham số `-JavaHome`.
- MariaDB connection refused: kiểm tra dịch vụ MariaDB host và cổng 3307.
- JWT keystore missing: kiểm tra file mount; Compose không tự tạo thư mục thay cho file bị thiếu.
- Redis unhealthy: kiểm tra container Redis và mật khẩu trong `.env`.
- Eureka/config server chưa sẵn sàng: các service phụ thuộc sẽ chờ healthcheck.
- Logstash không chạy có thể tạo cảnh báo; các service logging/monitoring hiện chưa được bật trong Compose.

`docker compose stop` dừng stack. Không dùng `down -v` nếu muốn giữ dữ liệu Redis local.
