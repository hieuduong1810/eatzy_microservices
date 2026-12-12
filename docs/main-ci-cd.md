# CI/CD của main — GitHub Actions

## Công cụ đang được cấu hình

Backend dùng `.github/workflows/cicd.yml`. Frontend có workflow riêng trong repository frontend.
`main` là nhánh phát hành của VM Azure demo.
Các thay đổi local chỉ có hiệu lực trên GitHub/Jenkins sau khi được commit và push.

`Jenkinsfile` hiện chỉ in thông báo tạm ngưng, không test/build/push/deploy hay gửi email.
Pipeline Jenkins trước đó được lưu đầy đủ tại `ci/Jenkinsfile.jenkins`.
Nên Disable job/multibranch pipeline Eatzy trong Jenkins để ngừng cả webhook và quét nhánh.
Source không thể dừng build Jenkins đã chạy hoặc job còn đang dùng commit cũ.

## Luồng chạy

- Pull request vào main: kiểm chứng migration và test transaction/Redis trên hai job độc lập → Java 17/Gradle test → lưu báo cáo → prepareDockerArtifacts. Job transaction dùng DB/Redis fixture riêng và bật `EATZY_AUDIT_MARIADB`/`EATZY_AUDIT_REDIS`; chưa chạy Kafka/provider E2E trên CI.
- Push main: các bước trên → build đủ 12 image → push tag release riêng `main-<SHA>-<runId>-<attempt>` → manifest 12 digest → công bố tag ở GitHub Release `azure-demo` → VM kéo đủ image và chạy smoke.
- Run workflow thủ công: test và tạo JAR; chỉ nhánh main mới được publish/deploy.
- Test hoặc build lỗi sẽ dừng các bước publish/deploy tiếp theo.
- Mỗi nhánh chỉ chạy một workflow cùng lúc; không hủy bản main đang triển khai.

Task `prepareDockerArtifacts` tạo đúng 11 executable JAR trong `docker-artifacts/` mà Dockerfile Java cần.
Service AI dùng Dockerfile Python riêng. Gradle tests không kiểm thử hành vi AI.
Sau triển khai, Compose chờ các healthcheck đã khai báo và workflow gọi health của gateway cổng 8080.
Đây chưa phải kiểm thử toàn bộ nghiệp vụ hoặc rollback tự động. Compose production hiện yêu cầu `EATZY_RELEASE_TAG`; không suy ra server đang chạy source này vì chưa triển khai các thay đổi local.

Migration V1 chỉ dùng cho DB mới. DB production cũ phải có backup/restore đã kiểm chứng, đối soát duplicate/đơn Saga/stock/earnings/review ID và adoption phù hợp trước rollout. Không tự baseline ở version 1 khi schema chưa tương thích. Job CI chỉ chứng minh schema trống/replay/checksum/entity validation trên fixture, không thay cho đối soát DB thật. Auth cần `OTP_DELIVERY_KEY` ổn định ngoài Git; các volume broker phải được adopt từ dữ liệu hiện có như điều kiện của Compose.

## VM Azure demo

- VM Ubuntu dành riêng cho Eatzy có thư mục `/opt/eatzy/backend` và `/opt/eatzy/frontend`; Compose dùng mạng riêng `eatzy-cloud`. Caddy chiếm cổng 80/443. MariaDB và Redis duy trì dữ liệu trong volume trên VM.
- GitHub Actions dùng `DOCKERHUB_USER` và `DOCKERHUB_TOKEN` để đẩy image. VM đọc tag từ hai GitHub Release `azure-demo` và dùng tên namespace ở `.registry-namespace` tại mỗi thư mục. Nếu image riêng tư, đăng nhập Docker trên VM bằng credential chỉ đọc. GitHub không cần credential Azure hoặc SSH.
- Cài các file Compose, `init-mariadb.sql`, `release-smoke.py` và script/service trong `deploy/` trên VM. Bật `eatzy-release@backend.timer` và `eatzy-release@frontend.timer`. Theo dõi kết quả bằng `journalctl -u eatzy-release@backend.service` hoặc unit frontend tương ứng. Nếu thay cấu trúc Compose, đồng bộ file cấu hình VM cùng đợt phát hành.
- `deploy/bootstrap-azure-vm.sh` tạo JWT keystore và bí mật DB/Redis mới trên VM. Database khởi đầu trống và Flyway tạo schema. Đặt `MAPBOX_ACCESS_TOKEN` trong `.env` của VM để dùng định tuyến và geocoding. Bản demo có thể chạy COD/Wallet khi chưa cấu hình VNPay. Cấu hình VNPay của môi trường test phải đầy đủ trước khi bật thanh toán qua nhà cung cấp.
- Khi tạm ngưng demo, dùng Azure Portal **Stop (deallocate)** hoặc `az vm deallocate -g rg-eatzy-demo -n vm-eatzy-demo`. Ổ đĩa và IP có thể vẫn tính phí.

## Chuyển lại Jenkins sau này

1. Tắt workflow GitHub Actions trong giao diện Actions trước khi bật Jenkins để tránh hai đường deploy.
2. Khôi phục nội dung `ci/Jenkinsfile.jenkins` vào `Jenkinsfile`, commit/push.
3. Bật lại Jenkins job và kiểm tra credentials/webhook.

Các tài liệu `jenkins-ci-pipeline.md` và `testing.md` có phần mô tả pipeline Jenkins lưu trữ.
Với cấu hình hiện tại, dùng tài liệu này làm mô tả CI/CD chính.
Hướng dẫn Docker local: [docker-local.md](docker-local.md).
