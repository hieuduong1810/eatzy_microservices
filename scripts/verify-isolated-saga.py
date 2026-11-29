"""Run actual Eatzy HTTP/Saga recovery against disposable, synthetic Docker services.

Requires cached images, JDK 17 and freshly prepared docker-artifacts. No owner .env,
network, data volume or running service is reused. Results are ignored build artifacts.
External providers, Gateway/Eureka and capacity certification are outside this probe.
"""
from __future__ import annotations

import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parents[1]
SERVICES = ("auth", "restaurant", "order", "cart", "payment", "system-config")
IMAGES = ("mariadb:10.11", "redis:7-alpine", "confluentinc/cp-zookeeper:7.4.0",
          "confluentinc/cp-kafka:7.4.0", "python:3.12-slim", "eatzy-audit/eatzy-restaurant-service:local")


def service_name(short):
    if short not in SERVICES:
        raise ValueError("Unknown smoke service")
    return "eatzy-" + short + "-service"


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def ports(count):
    reservations = []
    try:
        for _ in range(count):
            sock = socket.socket()
            sock.bind(("127.0.0.1", 0))
            reservations.append(sock)
        return [sock.getsockname()[1] for sock in reservations]
    finally:
        for sock in reservations:
            sock.close()


def run(*args, input_text=None, timeout=120, required=True):
    result = subprocess.run(list(args), input=input_text, capture_output=True, text=True,
                            encoding="utf-8", errors="replace", cwd=ROOT, timeout=timeout)
    if required and result.returncode:
        # Docker output may contain environment values. Write diagnostics only after redaction.
        raise RuntimeError("Local command failed: " + str(args[0]) + " (exit " + str(result.returncode) + ")")
    return result


def http(url, method="GET", payload=None, token=None, headers=None, expected=(200,), timeout=20):
    request_headers = dict(headers or {})
    if token:
        request_headers["Authorization"] = "Bearer " + token
    data = None
    if payload is not None:
        data = json.dumps(payload).encode()
        request_headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=data, method=method, headers=request_headers)
    # Loopback probes never consult the owner's HTTP proxy configuration.
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        response = opener.open(request, timeout=timeout)
    except urllib.error.HTTPError as failure:
        response = failure
    raw = response.read(1048577)
    check(len(raw) <= 1048576, "HTTP response exceeded the smoke bound")
    check(response.code in expected, f"Unexpected HTTP {response.code} for {method} {urllib.parse.urlsplit(url).path}")
    value = json.loads(raw) if raw else None
    return response.code, value


class Smoke:
    def __init__(self):
        self.project = "eatzy-audit-saga-" + uuid.uuid4().hex[:12]
        self.folder = ROOT / "build" / "review" / self.project
        self.folder.mkdir(parents=True)
        self.password = "Synthetic-" + secrets.token_hex(16)
        self.db_password = secrets.token_hex(24)
        self.store_password = secrets.token_hex(24)
        self.credentials = {role: secrets.token_hex(32) for role in ("AUTH", "RESTAURANT", "ORDER", "CART", "PAYMENT", "COMMUNICATION", "INTERACTION")}
        bound = ports(7)
        self.urls = {short: "http://127.0.0.1:" + str(port) for short, port in zip(SERVICES, bound)}
        self.fixture_url = "http://127.0.0.1:" + str(bound[-1])
        self.urls = {short: self.fixture_url + '/smoke/' + short for short in SERVICES}
        self.host_ports = dict(zip(SERVICES, bound))
        self.fixture_port = bound[-1]
        self.compose_path = self.folder / "compose.json"
        self.created = False
        self.proof = {"scope": "Synthetic HTTP COD create/cancel/recovery and fulfillment/settlement; no provider, Gateway/Eureka or load certification",
                      "project": self.project, "startedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "checks": []}

    def compose(self, *args, timeout=120, required=True, input_text=None):
        check(re.fullmatch(r"eatzy-audit-saga-[a-f0-9]{12}", self.project) is not None, "Unsafe Docker project")
        check(self.folder.resolve().parent == (ROOT / "build" / "review").resolve(), "Unsafe output directory")
        return run("docker", "compose", "--project-directory", str(self.folder), "--env-file", str(self.folder / "empty.env"),
                   "-p", self.project, "-f", str(self.compose_path), *args, timeout=timeout, required=required, input_text=input_text)

    def redact(self, value):
        for secret in [self.password, self.db_password, self.store_password, *self.credentials.values()]:
            value = value.replace(secret, "[SYNTHETIC_REDACTED]")
        return re.sub(r"eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+", "[TOKEN_REDACTED]", value)

    def record(self, name, **evidence):
        self.proof["checks"].append({"name": name, "passed": True, **evidence})
        print("PASS " + name, flush=True)

    def container(self, short):
        identifier = self.compose("ps", "-a", "-q", service_name(short)).stdout.strip()
        check(re.fullmatch(r"[a-f0-9]{64}", identifier) is not None, "Expected one owned container")
        details = json.loads(run("docker", "inspect", identifier).stdout)[0]
        labels = details["Config"].get("Labels", {})
        check(labels.get("com.docker.compose.project") == self.project and labels.get("purpose") == "eatzy-isolated-audit", "Container ownership check failed")
        return identifier

    def sql(self, statement):
        # This address exists only inside this newly generated project; password stays in stdin.
        result = self.compose("exec", "-T", "database", "sh", "-c", 'exec mariadb -uroot -p"$MARIADB_ROOT_PASSWORD" --batch --skip-column-names', input_text=statement)
        return result.stdout.strip()

    def scalar(self, query):
        return int(self.sql(query))

    def configure(self):
        for image in IMAGES:
            run("docker", "image", "inspect", image)
        check(Path("C:/Program Files/Java/jdk-17/bin/keytool.exe").is_file(), "JDK 17 keytool unavailable")
        artifact_hashes = {}
        for short in SERVICES:
            artifact = ROOT / "docker-artifacts" / (service_name(short) + ".jar")
            check(artifact.is_file(), "Run prepareDockerArtifacts first")
            artifact_hashes[service_name(short)] = hashlib.sha256(artifact.read_bytes()).hexdigest()
            source = ROOT / "eatzy-config-server/src/main/resources/configurations" / (service_name(short) + ".yml")
            shutil.copyfile(source, self.folder / source.name)
        shutil.copyfile(ROOT / "eatzy-config-server/src/main/resources/configurations/application.yml", self.folder / "common.yml")
        shutil.copyfile(ROOT / "scripts/saga-fixture-server.py", self.folder / "fixture.py")
        (self.folder / "empty.env").write_text("", encoding="utf-8")
        (self.folder / "console.xml").write_text('<configuration><appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender"><encoder><pattern>%date %-5level %logger{36} - %msg%n</pattern></encoder></appender><root level="WARN"><appender-ref ref="CONSOLE"/></root></configuration>', encoding="utf-8")
        run("C:/Program Files/Java/jdk-17/bin/keytool.exe", "-genkeypair", "-alias", "eatzy", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2", "-dname", "CN=Synthetic Saga Smoke", "-storetype", "JKS", "-keystore", str(self.folder / "audit.jks"), "-storepass", self.store_password, "-keypass", self.store_password)
        label = {"purpose": "eatzy-isolated-audit"}
        services = {
            "database": {"image": IMAGES[0], "labels": label, "mem_limit": "512m", "cpus": 1, "tmpfs": ["/var/lib/mysql:rw,nosuid,size=256m"], "environment": {"MARIADB_ROOT_PASSWORD": self.db_password}},
            "redis": {"image": IMAGES[1], "labels": label, "mem_limit": "96m", "cpus": 1, "tmpfs": ["/data:rw,nosuid,size=16m"], "command": ["redis-server", "--save", "", "--appendonly", "no"]},
            "zookeeper": {"image": IMAGES[2], "labels": label, "mem_limit": "256m", "cpus": 1, "tmpfs": ["/var/lib/zookeeper/data:rw,nosuid,uid=1000,gid=1000,mode=0770,size=32m", "/var/lib/zookeeper/log:rw,nosuid,uid=1000,gid=1000,mode=0770,size=32m"], "environment": {"ZOOKEEPER_CLIENT_PORT": "2181", "JAVA_TOOL_OPTIONS": "-XX:ActiveProcessorCount=2", "KAFKA_HEAP_OPTS": "-Xms64m -Xmx128m"}},
            "kafka": {"image": IMAGES[3], "labels": label, "mem_limit": "640m", "cpus": 1, "tmpfs": ["/var/lib/kafka/data:rw,nosuid,uid=1000,gid=1000,mode=0770,size=192m"], "environment": {"KAFKA_BROKER_ID": "1", "JAVA_TOOL_OPTIONS": "-XX:ActiveProcessorCount=2", "KAFKA_ZOOKEEPER_CONNECT": "zookeeper:2181", "KAFKA_ADVERTISED_LISTENERS": "PLAINTEXT://kafka:9092", "KAFKA_LISTENERS": "PLAINTEXT://0.0.0.0:9092", "KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR": "1", "KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR": "1", "KAFKA_TRANSACTION_STATE_LOG_MIN_ISR": "1", "KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS": "0", "KAFKA_HEAP_OPTS": "-Xms128m -Xmx256m"}},
            "fixture": {"image": IMAGES[4], "labels": label, "mem_limit": "64m", "cpus": 0.5, "networks": ["default", "probe"], "command": ["python", "-u", "/fixture/fixture.py"], "volumes": [{"type": "bind", "source": str(self.folder), "target": "/fixture", "read_only": True}], "ports": [f"127.0.0.1:{self.fixture_port}:8080"]},
        }
        clients = {service_name(short): {"url": "http://" + service_name(short) + ":8080"} for short in SERVICES}
        clients["sagaPayment"] = {"url": "http://fixture:8080/payment-proxy"}
        clients["stockSaga"] = {"url": "http://eatzy-restaurant-service:8080"}
        # Unused statistics client remains isolated and cannot reach an owner service.
        clients["eatzy-interaction-service"] = {"url": "http://not-running.invalid:8080"}
        for short in SERVICES:
            env = {"JAVA_TOOL_OPTIONS": "-Xms64m -Xmx192m -XX:MaxMetaspaceSize=192m -XX:MaxDirectMemorySize=64m -XX:ActiveProcessorCount=2",
                   "SPRING_APPLICATION_NAME": service_name(short), "SERVER_PORT": "8080", "EUREKA_CLIENT_ENABLED": "false", "SPRING_CLOUD_CONFIG_ENABLED": "false",
                   "SPRING_CONFIG_IMPORT": "file:/fixture/common.yml,file:/fixture/" + service_name(short) + ".yml",
                   "SPRING_APPLICATION_JSON": json.dumps({"spring": {"cloud": {"openfeign": {"client": {"config": clients}}}}}),
                   "DB_HOST": "database", "DB_PORT": "3306", "DB_USERNAME": "root", "DB_PASSWORD": self.db_password,
                   "REDIS_HOST": "redis", "REDIS_PORT": "6379", "KAFKA_BOOTSTRAP_SERVERS": "kafka:9092",
                   "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE": "4", "SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT": "3000",
                   "SERVER_TOMCAT_THREADS_MAX": "24", "LOGGING_CONFIG": "file:/fixture/console.xml", "TRACING_SAMPLE_PROBABILITY": "0",
                   "APP_JWKS_URI": "http://eatzy-auth-service:8080/.well-known/jwks.json", "APP_SERVICES_AUTH_SERVICE_URL": "http://eatzy-auth-service:8080",
                   "APP_SERVICES_RESTAURANT_SERVICE_URL": "http://eatzy-restaurant-service:8080",
                   "EATZY_INTERNAL_TOKEN": self.credentials[short.upper().replace("-", "_")] if short != "system-config" else secrets.token_hex(32),
                   "EATZY_PRODUCTION_GUARD": "true", "MAPBOX_ACCESS_TOKEN": "synthetic-routing-only", "MAPBOX_DIRECTIONS_BASE_URL": "http://fixture:8080/directions/",
                   "OPENWEATHERMAP_API_KEY": "synthetic-weather-only", "OPENWEATHERMAP_BASE_URL": "http://fixture:8080",
                   "SPRING_MAIL_HOST": "fixture", "SPRING_MAIL_PORT": "2525", "MAIL_USERNAME": "sender@example.test", "MAIL_PASSWORD": "synthetic-mail-only",
                   "SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH": "false", "SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE": "false",
                   "JWT_KEYSTORE_PATH": "file:/fixture/audit.jks", "JWT_KEYSTORE_PASSWORD": self.store_password,
                   "OTP_DELIVERY_KEY": __import__("base64").b64encode(secrets.token_bytes(32)).decode(),
                   "VNPAY_HASH_SECRET": secrets.token_hex(32), "VNPAY_TMN_CODE": "SYNTHETIC", "VNPAY_URL": "http://fixture:8080/provider-forbidden", "VNPAY_RETURN_URL": "http://fixture:8080/provider-forbidden",
                   "PAYMENT_TREASURY_USER_ID": "10002", "EATZY_PAYMENT_TREASURY_USER_ID": "10002"}
            for role, token in self.credentials.items():
                env["EATZY_" + role + "_SERVICE_TOKEN"] = token
            services[service_name(short)] = {"image": IMAGES[-1], "labels": label, "mem_limit": "512m", "cpus": 1, "environment": env,
                "volumes": [{"type": "bind", "source": str(ROOT / "docker-artifacts" / (service_name(short) + ".jar")), "target": "/app/app.jar", "read_only": True},
                            {"type": "bind", "source": str(self.folder), "target": "/fixture", "read_only": True}],
                }
        self.compose_path.write_text(json.dumps({"services": services, "networks": {"default": {"internal": True, "labels": label}, "probe": {"labels": label}}}, indent=2), encoding="utf-8")
        self.proof["artifactSha256"] = artifact_hashes
        self.proof["configuration"] = {"database": "new tmpfs MariaDB", "redis": "new volatile Redis", "network": "apps on internal Docker network; only fixed-target fixture proxy has a loopback published port on a separate probe bridge", "discovery": "explicit per-client HTTP URLs", "applicationImage": IMAGES[-1], "applicationMemoryMb": 512}
        self.compose("config", "--quiet")

    def wait(self, predicate, description, seconds=180):
        deadline = time.monotonic() + seconds
        announced = time.monotonic()
        while time.monotonic() < deadline:
            try:
                if predicate():
                    return
            except (urllib.error.URLError, TimeoutError, ConnectionError, RuntimeError, OSError):
                pass
            if time.monotonic() - announced > 25:
                print("Waiting: " + description, flush=True)
                announced = time.monotonic()
            time.sleep(1)
        raise RuntimeError("Timed out: " + description)

    def api(self, short, path, **kwargs):
        status, value = http(self.urls[short] + path, **kwargs)
        if value is not None:
            check(isinstance(value, dict) and "statusCode" in value and "data" in value, "Missing RestResponse envelope")
            check(value["statusCode"] == status, "RestResponse status mismatch")
        return status, value.get("data") if value else None

    def healthy(self, short):
        return http(self.urls[short] + "/actuator/health/readiness", timeout=3)[1].get("status") == "UP"

    def start(self):
        self.created = True
        self.compose("up", "-d", "database", "redis", "zookeeper", "kafka", "fixture")
        self.wait(lambda: self.compose("exec", "-T", "database", "healthcheck.sh", "--connect", "--innodb_initialized", required=False).returncode == 0, "disposable database readiness", seconds=90)
        self.wait(lambda: self.compose("exec", "-T", "kafka", "kafka-topics", "--bootstrap-server", "kafka:9092", "--list", required=False, timeout=15).returncode == 0, "disposable Kafka readiness", seconds=120)
        for short in SERVICES:
            self.compose("up", "-d", service_name(short))
            self.wait(lambda: self.healthy(short), short + " HTTP readiness", seconds=180)
            print("READY " + short, flush=True)

    def seed(self):
        self.sql("USE eatzy_auth_db; INSERT INTO roles(id,name,active,version) VALUES(1,'CUSTOMER',1,0),(2,'ADMIN',1,0),(3,'RESTAURANT',1,0);")
        result = []
        for index in range(2):
            email = f"customer-{index}@example.test"
            _, registered = self.api("auth", "/api/v1/auth/register", method="POST", payload={"email": email, "password": self.password, "name": "Synthetic customer " + str(index)}, expected=(201,))
            user_id = int(registered["id"])
            self.sql(f"USE eatzy_auth_db; UPDATE users SET is_active=1 WHERE id={user_id}; INSERT INTO customer_profiles(user_id) VALUES({user_id});")
            _, login = self.api("auth", "/api/v1/auth/login", method="POST", payload={"username": email, "password": self.password})
            check(login["user"]["role"]["name"] == "CUSTOMER", "Unexpected login role")
            check(isinstance(login["user"]["role"]["permissions"], list), "Role permissions contract changed")
            token = login["access_token"]
            check(isinstance(token, str) and len(token) > 100, "Actual signed access token missing")
            result.append((user_id, token))
        self.sql("USE eatzy_auth_db; INSERT INTO users(id,email,name,password,is_active,account_blocked,role_id) VALUES(10001,'owner@example.test','Synthetic owner','NOT_A_LOGIN_CREDENTIAL',1,0,3),(10002,'treasury@example.test','Synthetic treasury','NOT_A_LOGIN_CREDENTIAL',1,0,2);")
        self.sql("USE eatzy_restaurant_db; INSERT INTO restaurants(id,owner_id,name,slug,status,latitude,longitude,commission_rate,average_rating) VALUES(1,10001,'Synthetic Saga restaurant','synthetic-saga','ACTIVE',10.5,106.5,20,0); INSERT INTO dish_categories(id,restaurant_id,name,slug,display_order) VALUES(1,1,'Synthetic category','synthetic-category',1); INSERT INTO dishes(id,version,restaurant_id,category_id,name,price,availability_quantity) VALUES(1,0,1,1,'Synthetic Saga dish',10000,100000);")
        settings = {"DELIVERY_BASE_FEE": "15000", "DELIVERY_BASE_DISTANCE": "3", "DELIVERY_PER_KM_FEE": "5000", "DELIVERY_MIN_FEE": "10000", "DRIVER_SEARCH_RADIUS_KM": "5"}
        for key, value in settings.items():
            self.sql(f"USE eatzy_system_config_db; INSERT INTO system_configuration(config_key,config_value) VALUES('{key}','{value}');")
        self.record("actual registration, session login and role JSON", syntheticCustomers=len(result))
        return result

    def workflow(self, order_id, token):
        return self.api("order", f"/api/v1/orders/{order_id}", token=token)[1]

    def assert_stock(self, expected):
        check(self.scalar("SELECT availability_quantity FROM eatzy_restaurant_db.dishes WHERE id=1;") == expected, "Stock was changed more than once or not restored")

    def assert_participant(self, order_id, operations):
        check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.order_payments WHERE order_id={order_id};") == 1, "Expected one COD intent")
        check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.payment_operations WHERE order_id={order_id};") == operations, "Unexpected participant operation count")
        check(self.scalar("SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions;") == 0, "Undelivered COD smoke must not write the wallet ledger")

    def create(self, user_id, token, key, method="COD"):
        check(method in ("COD", "WALLET"), "External payment providers are excluded from this fixture")
        _, quote = self.api("order", "/api/v1/orders/delivery-fee", method="POST", token=token, payload={"restaurantId": 1, "deliveryLatitude": 10.5, "deliveryLongitude": 106.5})
        request = {"customer": {"id": user_id}, "restaurant": {"id": 1}, "deliveryAddress": "Synthetic test address", "deliveryLatitude": 10.5, "deliveryLongitude": 106.5, "deliveryFee": quote["deliveryFee"], "subtotal": 20000, "totalAmount": 20000 + quote["deliveryFee"], "paymentMethod": method, "orderItems": [{"dish": {"id": 1}, "quantity": 2, "orderItemOptions": []}]}
        return request, self.api("order", "/api/v1/orders", method="POST", token=token, payload=request, headers={"Idempotency-Key": key}, expected=(201, 202), timeout=45)[1]

    def cancel(self, order_id, token):
        path = f"/api/v1/orders/{order_id}/customer/cancel?reason=Synthetic%20smoke"
        self.api("order", path, method="PATCH", token=token)
        self.wait(lambda: self.workflow(order_id, token)["workflowStatus"] == "CANCELLED", "compensated order", seconds=180)
        self.api("order", path, method="PATCH", token=token)
        self.assert_stock(100000)
        self.assert_participant(order_id, 2)

    def exercise(self, users):
        user_id, token = users[0]
        foreign_id, foreign_token = users[1]
        _, account = self.api("auth", "/api/v1/auth/account", token=token)
        check(account["user"]["id"] == user_id, "Account identity mismatch")
        _, cart = self.api("cart", "/api/v1/carts", method="POST", token=token, payload={"restaurant": {"id": 1}, "cartItems": [{"dish": {"id": 1}, "quantity": 2, "cartItemOptions": []}]})
        check(cart["cartTotal"] == 20000, "Cart pricing mismatch")
        self.api("cart", f"/api/v1/carts/{int(cart['id'])}", token=foreign_token, expected=(403,))
        _, page = self.api("cart", "/api/v1/carts?page=1&size=1&filter=restaurantId:1", token=token)
        check(len(page["result"]) == 1 and page["result"][0]["id"] == cart["id"], "Scoped cart pagination mismatch")
        self.record("actual Auth-to-Cart-to-Restaurant contract and foreign-owner rejection")
        key = "synthetic-" + uuid.uuid4().hex
        request, order = self.create(user_id, token, key)
        order_id = int(order["id"])
        self.wait(lambda: self.workflow(order_id, token)["workflowStatus"] == "ACTIVE", "initial COD intent")
        _, replay = self.api("order", "/api/v1/orders", method="POST", token=token, payload=request, headers={"Idempotency-Key": key}, expected=(201, 202))
        check(replay["id"] == order_id, "Idempotent create returned another order")
        self.api("order", f"/api/v1/orders/{order_id}", token=foreign_token, expected=(403,))
        self.assert_stock(99998)
        self.assert_participant(order_id, 1)
        self.cancel(order_id, token)
        self.record("COD create replay and cancellation compensation", orderId=order_id)
        payment_container = self.container("payment")
        run("docker", "stop", "--time", "5", payment_container)
        before = self.scalar("SELECT COUNT(*) FROM eatzy_order_db.orders;")
        self.api("order", "/api/v1/orders", method="POST", token=token, payload=request,
                 headers={"Idempotency-Key": "synthetic-before-intent-" + uuid.uuid4().hex}, expected=(503,))
        check(self.scalar("SELECT COUNT(*) FROM eatzy_order_db.orders;") == before, "Failed quote must not create an intent")
        self.assert_stock(100000)
        self.record("participant unavailable before quote: sanitized 503 and no intent/stock write")
        run("docker", "start", payment_container)
        self.wait(lambda: self.healthy("payment"), "participant restarted for preflight quote")
        http(self.fixture_url + "/control/participant-unavailable", method="POST", payload={"enabled": True})
        _, pending = self.create(user_id, token, "synthetic-outage-" + uuid.uuid4().hex)
        pending_id = int(pending["id"])
        check(pending["workflowStatus"] == "INITIATE_PENDING", "Expected durable pending order while participant is stopped")
        self.assert_stock(99998)
        run("docker", "stop", "--time", "5", payment_container)
        run("docker", "kill", "--signal", "KILL", self.container("order"))
        http(self.fixture_url + "/control/participant-unavailable", method="POST", payload={"enabled": False})
        run("docker", "start", payment_container)
        self.wait(lambda: self.healthy("payment"), "restarted COD participant")
        self.compose("up", "-d", service_name("order"))
        self.wait(lambda: self.healthy("order"), "restarted Order JVM")
        self.wait(lambda: self.workflow(pending_id, token)["workflowStatus"] == "ACTIVE", "durable intent after process kill", seconds=200)
        self.assert_stock(99998)
        self.assert_participant(pending_id, 1)
        self.cancel(pending_id, token)
        self.record("participant outage plus Order SIGKILL/restart recovery", orderId=pending_id)
        http(self.fixture_url + "/control/hold-next-initiate", method="POST", payload={})
        with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
            future = pool.submit(self.create, user_id, token, "synthetic-ambiguous-" + uuid.uuid4().hex)
            self.wait(lambda: http(self.fixture_url + "/control")[1]["heldResponses"] == 1, "committed participant response held by fault proxy", seconds=45)
            ambiguous_id = self.scalar("SELECT MAX(id) FROM eatzy_order_db.orders;")
            self.assert_participant(ambiguous_id, 1)
            run("docker", "kill", "--signal", "KILL", self.container("order"))
            http(self.fixture_url + "/control/release", method="POST", payload={})
            try:
                future.result(timeout=50)
            except (OSError, RuntimeError, urllib.error.URLError):
                pass  # The killed HTTP request is intentionally ambiguous to its caller.
        self.compose("up", "-d", service_name("order"))
        self.wait(lambda: self.healthy("order"), "second Order JVM restart")
        self.wait(lambda: self.workflow(ambiguous_id, token)["workflowStatus"] == "ACTIVE", "expired lease replay after participant commit", seconds=200)
        self.assert_participant(ambiguous_id, 1)
        self.assert_stock(99998)
        self.cancel(ambiguous_id, token)
        self.record("participant committed but response lost before Order SIGKILL", orderId=ambiguous_id)
        self.fulfill_order(user_id, token, foreign_token)
        self.wait(lambda: self.scalar("SELECT COUNT(*) FROM eatzy_order_db.order_outbox WHERE published=0;") == 0, "Order Kafka outbox publication", seconds=90)
        check(self.scalar("SELECT COUNT(*) FROM eatzy_order_db.order_operations WHERE state <> 'COMPLETED';") == 0, "Unfinished Saga operation")
        state = http(self.fixture_url + "/control")[1]
        check(state["providerCalls"] == 0, "An excluded provider path was invoked")
        self.record("all operations done, Order outbox published, zero provider calls", fixtureCounts=state)

    def fulfill_order(self, customer_id, customer_token, foreign_token, method="COD"):
        """Actual HTTP commands and synthetic money, confined to this disposable project."""
        self.sql("USE eatzy_auth_db; INSERT INTO roles(id,name,active,version) VALUES(4,'DRIVER',1,0);")
        self.sql(f"USE eatzy_auth_db; INSERT INTO users(id,email,name,password,is_active,account_blocked,role_id) "
                 f"SELECT 10003,'driver@example.test','Synthetic driver',password,1,0,4 FROM users WHERE id={customer_id}; "
                 f"UPDATE users owner JOIN users credential_source ON credential_source.id={customer_id} "
                 "SET owner.password=credential_source.password WHERE owner.id=10001;")
        profile = {
            "user_id": 10003, "status": "OFFLINE", "completed_trips": 0, "cod_limit": 1000000,
            "current_latitude": "10.5", "current_longitude": "106.5", "vehicle_details": "Synthetic vehicle",
            "national_id_front": "https://images.example.test/front", "national_id_back": "https://images.example.test/back",
            "national_id_number": "TEST-ID-123456", "profile_photo": "https://images.example.test/photo",
            "driver_license_image": "https://images.example.test/license", "driver_license_number": "TEST-LICENSE-123456",
            "driver_license_class": "A1", "driver_license_expiry": "2099-12-31", "bank_name": "Synthetic bank",
            "bank_account_holder": "Synthetic driver", "bank_account_number": "000000123456", "tax_code": "TEST-TAX-123456",
            "vehicle_type": "MANUAL", "vehicle_brand": "Synthetic", "vehicle_model": "Model", "vehicle_year": 2022,
            "vehicle_license_plate": "TEST-123456", "vehicle_registration_image": "https://images.example.test/registration",
            "vehicle_insurance_image": "https://images.example.test/insurance", "vehicle_insurance_expiry": "2099-12-31",
            "vehicle_photo": "https://images.example.test/vehicle", "criminal_record_image": "https://images.example.test/record",
            "criminal_record_number": "TEST-RECORD-123456", "criminal_record_issue_date": "2020-01-01",
        }
        # StatusEnum order is PENDING, APPROVED, REJECTED; V1 stores these as ordinal tinyints.
        for field in ("national_id", "profile_photo", "driver_license", "bank_account", "vehicle_registration",
                      "vehicle_insurance", "vehicle_photo", "criminal_record"):
            profile[field + "_status"] = 1
        values = ",".join("'" + str(value).replace("'", "''") + "'" for value in profile.values())
        self.sql("USE eatzy_auth_db; INSERT INTO driver_profiles(" + ",".join(profile) + ") VALUES(" + values + ");")
        self.sql("USE eatzy_payment_db; INSERT INTO wallets(user_id,balance) VALUES(10003,1000000);")
        _, driver = self.api("auth", "/api/v1/auth/login", method="POST",
                             payload={"username": "driver@example.test", "password": self.password})
        _, owner = self.api("auth", "/api/v1/auth/login", method="POST",
                            payload={"username": "owner@example.test", "password": self.password})
        driver_token, owner_token = driver["access_token"], owner["access_token"]
        self.api("auth", "/api/v1/driver-profiles/go-online", method="POST", token=driver_token)
        self.wait(lambda: self.scalar("SELECT COUNT(*) FROM eatzy_auth_db.driver_geo_projections "
                                      "WHERE user_id=10003 AND online=1 AND published=1;") == 1,
                  "eligible driver's Redis GEO projection")
        _, order = self.create(customer_id, customer_token, "synthetic-fulfillment-" + uuid.uuid4().hex, method)
        order_id = int(order["id"])
        self.wait(lambda: self.workflow(order_id, customer_token)["workflowStatus"] == "ACTIVE", "fulfillment intent")
        prefix = f"/api/v1/orders/{order_id}"
        self.api("order", prefix + "/restaurant/accept", method="PATCH", token=foreign_token, expected=(403,))
        self.api("order", prefix + "/restaurant/accept", method="PATCH", token=owner_token)
        self.api("order", prefix + "/restaurant/accept", method="PATCH", token=owner_token)
        self.api("order", prefix + "/assign-driver", method="PATCH", token=owner_token)
        self.wait(lambda: self.scalar(f"SELECT COUNT(*) FROM eatzy_order_db.orders WHERE id={order_id} "
                                      "AND driver_id=10003 AND workflow_status='ACTIVE';") == 1, "driver reservation")
        self.api("auth", "/api/v1/driver-profiles/go-offline", method="POST", token=driver_token, expected=(400,))
        for _ in range(2):
            self.api("order", prefix + "/driver/accept", method="PATCH", token=driver_token)
        self.wait(lambda: self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions WHERE order_id={order_id};") == 2,
                  "single capture/collection pair after accept replay")
        self.api("order", prefix + "/restaurant/ready", method="PATCH", token=owner_token)
        self.api("order", prefix + "/driver/picked-up", method="PATCH", token=driver_token)
        self.api("order", prefix + "/driver/arrived", method="PATCH", token=driver_token)
        held_before = http(self.fixture_url + "/control")[1]["heldResponses"]
        http(self.fixture_url + "/control/hold-next-settle", method="POST", payload={})
        with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
            pending_delivery = pool.submit(self.api, "order", prefix + "/driver/delivered",
                                           method="PATCH", token=driver_token)
            self.wait(lambda: http(self.fixture_url + "/control")[1]["heldResponses"] == held_before + 1,
                      "committed settlement response held before driver release", seconds=45)
            check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions WHERE order_id={order_id};") == 5,
                  "Settlement must already have committed before Order is killed")
            run("docker", "kill", "--signal", "KILL", self.container("order"))
            http(self.fixture_url + "/control/release", method="POST", payload={})
            try:
                pending_delivery.result(timeout=30)
            except (OSError, RuntimeError, urllib.error.URLError):
                pass  # The request is intentionally ambiguous after the owning JVM is killed.
        self.compose("up", "-d", service_name("order"))
        self.wait(lambda: self.healthy("order"), "Order restart after committed settlement")
        self.wait(lambda: self.workflow(order_id, customer_token)["workflowStatus"] == "COMPLETED", "settlement and driver release")
        self.api("order", prefix + "/driver/delivered", method="PATCH", token=driver_token)
        check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions WHERE order_id={order_id};") == 5,
              "Delivery replay must not duplicate capture/collection or settlement ledger")
        check(self.scalar("SELECT COALESCE(SUM(amount),0)=0 FROM eatzy_payment_db.wallet_transactions;") == 1,
              "Synthetic ledger must balance")
        expected_total = 1000000 if method == "COD" else 2000000
        check(self.scalar(f"SELECT SUM(balance)={expected_total} FROM eatzy_payment_db.wallets;") == 1,
              "Synthetic fulfillment must conserve wallet balances")
        check(self.scalar("SELECT COUNT(*) FROM eatzy_auth_db.driver_profiles WHERE user_id=10003 "
                          "AND reserved_order_id IS NULL AND completed_trips=1;") == 1,
              "Driver trip completion/release must happen exactly once")
        check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.order_payments WHERE order_id={order_id} "
                          "AND settled=1 AND status='SETTLED';") == 1, "Payment must be durably settled")
        self.assert_stock(99998)
        self.api("auth", "/api/v1/driver-profiles/go-offline", method="POST", token=driver_token)
        self.record(method + " fulfillment with committed settlement response loss, Order SIGKILL/restart and delivery replay",
                    orderId=order_id, ledgerEntries=5, balancedLedger=True, releasedDriverTrips=1,
                    settlementCommittedBeforeKill=True)

    def cleanup(self):
        if not self.created:
            return
        try:
            try:
                log = self.compose("logs", "--no-color", "--tail", "250", required=False).stdout
                (self.folder / "application.log").write_text(self.redact(log), encoding="utf-8")
            except Exception as failure:
                self.proof["logCaptureFailure"] = type(failure).__name__
            finally:
                self.compose("down", "--remove-orphans", "--timeout", "10", required=False)
            # All storage is tmpfs; no volume removal or other project enumeration is needed.
            remaining = run("docker", "ps", "-aq", "--filter", "label=com.docker.compose.project=" + self.project).stdout.strip()
            networks = run("docker", "network", "ls", "-q", "--filter", "label=com.docker.compose.project=" + self.project).stdout.strip()
            self.proof["cleanedUp"] = not remaining and not networks
        except Exception as failure:
            self.proof["cleanedUp"] = False
            self.proof["cleanupFailure"] = type(failure).__name__
        if not self.proof["cleanedUp"]:
            self.proof["passed"] = False

    def execute(self):
        try:
            self.configure()
            self.start()
            self.exercise(self.seed())
            self.proof["passed"] = True
        except BaseException as failure:
            self.proof["passed"] = False
            self.proof["failure"] = self.redact(str(failure))
            raise
        finally:
            self.cleanup()
            self.proof["finishedAt"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
            (self.folder / "proof.json").write_text(json.dumps(self.proof, indent=2), encoding="utf-8")
            print("Proof: " + str((self.folder / "proof.json").relative_to(ROOT)), flush=True)
            if self.created and not self.proof.get("cleanedUp") and sys.exc_info()[0] is None:
                raise RuntimeError("Disposable project cleanup could not be verified")


if __name__ == "__main__":
    Smoke().execute()
