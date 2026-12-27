# Ảnh cho 15 quán demo

- `photos/`: ảnh món, ảnh đại diện (`ava-*`), ảnh bìa (`bia-*`).
- `photos.json`: món nào dùng ảnh nào. `dishes` là mặc định theo tên món; mỗi quán có thể chọn ảnh khác trong `dishes` của quán đó.
- `upload.mjs`: đăng nhập từng chủ quán rồi gửi ảnh qua API. Chỉ đổi địa chỉ ảnh, không đụng giá hay tồn kho.
- `CREDITS.md`: nguồn, tác giả, giấy phép.

Chạy trên máy này (mật khẩu demo ở `tools/eatzy-sim/DEMO_ACCOUNTS.md`):

```bash
EATZY_DEMO_PASSWORD='...' node tools/demo-photos/upload.mjs
```

Chạy lại lần nữa thì ảnh nào đã có sẽ được bỏ qua. Thêm `--check` để chỉ xem còn thiếu gì, `--force` để gửi lại hết, `--only owner.gaa` để làm một quán.

Với server demo, chỉ chạy khi cả hai điều sau đã xong: bản backend có tính năng tải ảnh đã được đưa lên (kèm `EATZY_PUBLIC_URL` trong `.env` của máy chủ), và dữ liệu demo đã làm mới xong. Làm mới dữ liệu sẽ xoá ảnh, khi đó chạy lại lệnh này:

```bash
EATZY_DEMO_PASSWORD_FILE=local/server-demo-password.txt node tools/demo-photos/upload.mjs --api https://api.23-100-101-97.sslip.io
```

Mỗi tài khoản chỉ giữ một phiên đăng nhập trên mỗi app, nên sau khi chạy, app nhà hàng đang mở phải đăng nhập lại. Đừng chạy giữa buổi demo.
