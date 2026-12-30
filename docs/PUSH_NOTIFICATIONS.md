# Thông báo đẩy khi app đã tắt (phần server)

Communication service gửi qua Firebase Cloud Messaging. Phần app nằm ở `eatzy_mobile/docs/PUSH_NOTIFICATIONS.md`.
Để trống `FCM_SERVICE_ACCOUNT_BASE64` thì phần này tắt, thông báo trong app vẫn như cũ.

## Bật lên

1. [Firebase console](https://console.firebase.google.com) → dự án của Eatzy → **Project settings → Service accounts → Generate new private key**.
2. Đổi file JSON tải về thành một dòng Base64, ví dụ trong PowerShell:
   `[Convert]::ToBase64String([IO.File]::ReadAllBytes("duong-dan.json"))`
3. Đặt dòng đó vào `FCM_SERVICE_ACCOUNT_BASE64` trong `.env` **trên server**, khởi động lại communication service, rồi xóa file JSON.

File này cho phép gửi thông báo tới mọi người dùng: không commit, không gửi qua chat. Lộ thì xóa khóa trong Google Cloud và tạo khóa mới.

## Cách chạy

- App gửi token của máy: `PUT /api/v1/notifications/devices {app, platform, token}`. Một máy chỉ thuộc về tài khoản đăng nhập sau cùng,
  mỗi tài khoản giữ 10 máy gần nhất.
- Sự kiện đơn hàng và tin nhắn được ghi vào bảng `push_messages`, mỗi tin một lần cho mỗi máy, rồi được gửi đi mỗi giây.
- Lỗi tạm thời thì gửi lại sau; tin quá cũ thì bỏ; token Firebase báo đã mất thì xóa.
- Tin chỉ gồm dữ liệu `{id, title, body, url}`, ưu tiên cao. App tự vẽ thông báo và bỏ qua khi đang mở.
