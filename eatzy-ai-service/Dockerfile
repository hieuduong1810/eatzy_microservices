# Sử dụng official Python runtime làm base image
FROM python:3.12-slim

# Thiết lập thư mục làm việc trong container
WORKDIR /app

# Copy file requirements.txt vào container
COPY eatzy-ai-service/requirements.txt .

# libgomp1: thư viện OpenMP mà LightGBM (Eatzy Advisor) cần khi chạy
RUN apt-get update && apt-get install -y --no-install-recommends libgomp1 && rm -rf /var/lib/apt/lists/*

# Cài đặt các thư viện cần thiết (khóa bằng mã băm)
RUN pip install --no-cache-dir --require-hashes -r requirements.txt \
    && useradd --create-home --uid 10001 eatzy

# Copy toàn bộ source code vào container
COPY eatzy-ai-service/ .

# Mở cổng 8089 (theo cấu hình của service)
EXPOSE 8089
USER 10001

# Lệnh chạy ứng dụng khi container khởi động
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8089"]
