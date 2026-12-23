"""Actual native STOMP, two Communication replicas, real Auth/Redis/Kafka and offline SQL inbox.

All users, keys, databases and ports are created inside the inherited disposable audit project.
Never reads the owner's .env, connects to their DB or changes their Compose services.
"""
import json
import os
from pathlib import Path
import runpy
import shutil
import secrets
import re
import subprocess
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
BASE = runpy.run_path(str(ROOT / "scripts/verify-isolated-saga.py"))
Smoke, check, run = BASE["Smoke"], BASE["check"], BASE["run"]
COMMUNICATION = "hieuduong1810/eatzy-communication-service:latest"


class RealtimeSmoke(Smoke):
    def redact(self, value):
        value = super().redact(value)
        return value.replace(self.metrics_token, "[SYNTHETIC_METRICS_REDACTED]") if hasattr(self, "metrics_token") else value

    def configure(self):
        super().configure()
        run("docker", "image", "inspect", COMMUNICATION)
        self.node = os.environ.get("EATZY_AUDIT_NODE") or shutil.which("node")
        check(self.node and run(self.node, "-p", "typeof WebSocket").stdout.strip() == "function",
              "Provide Node with built-in WebSocket using EATZY_AUDIT_NODE")
        shutil.copyfile(ROOT / "eatzy-config-server/src/main/resources/configurations/eatzy-communication-service.yml",
                        self.folder / "eatzy-communication-service.yml")
        config = json.loads(self.compose_path.read_text(encoding="utf-8"))
        self.metrics_token = secrets.token_hex(32)
        for name in ("eatzy-auth-service", "eatzy-restaurant-service"):
            config["services"][name]["environment"]["EATZY_METRICS_TOKEN"] = self.metrics_token
        auth = config["services"]["eatzy-auth-service"]
        environment = dict(auth["environment"])
        environment.update({"SPRING_APPLICATION_NAME": "eatzy-communication-service",
                            "EATZY_INTERNAL_TOKEN": self.credentials["COMMUNICATION"],
                            "SPRING_CONFIG_IMPORT": "file:/fixture/common.yml,file:/fixture/eatzy-communication-service.yml"})
        config["services"]["eatzy-communication-service"] = {
            "image": COMMUNICATION, "labels": {"purpose": "eatzy-isolated-audit"},
            "mem_limit": "512m", "cpus": 1, "environment": environment,
            "volumes": [mount for mount in auth["volumes"] if mount["target"] == "/fixture"],
            "ports": ["127.0.0.1:0:8080"], "networks": ["default", "probe"],
        }
        self.compose_path.write_text(json.dumps(config, indent=2), encoding="utf-8")
        self.urls["communication"] = self.fixture_url + "/smoke/communication"
        self.proof["scope"] = "Two replicas: actual native STOMP, isolated user delivery, reconnect and SQL inbox ownership; not browser SockJS fallback or load"
        self.proof["communicationImage"] = json.loads(run("docker", "image", "inspect", COMMUNICATION).stdout)[0]["Id"]
        self.compose("config", "--quiet")

    def start(self):
        self.created = True
        self.compose("up", "-d", "database", "redis", "zookeeper", "kafka", "fixture")
        self.wait(lambda: self.compose("exec", "-T", "database", "healthcheck.sh", "--connect", "--innodb_initialized", required=False).returncode == 0,
                  "realtime database", seconds=90)
        self.wait(lambda: self.compose("exec", "-T", "kafka", "kafka-topics", "--bootstrap-server", "kafka:9092", "--list", required=False, timeout=15).returncode == 0,
                  "realtime Kafka", seconds=120)
        for service in ("auth", "restaurant"):
            self.compose("up", "-d", BASE["service_name"](service))
            self.wait(lambda: self.healthy(service), service + " readiness", seconds=180)
            print("READY " + service, flush=True)
        self.compose("up", "-d", "--scale", "eatzy-communication-service=2", "eatzy-communication-service")
        identifiers = self.compose("ps", "-a", "-q", "eatzy-communication-service").stdout.split()
        check(len(identifiers) == 2, "Expected exactly two Communication replicas")
        self.websocket_urls = []
        self.replica_ports = []
        for identifier in identifiers:
            detail = json.loads(run("docker", "inspect", identifier).stdout)[0]
            labels = detail["Config"]["Labels"]
            check(labels.get("com.docker.compose.project") == self.project and labels.get("purpose") == "eatzy-isolated-audit", "Wrong replica ownership")
            bindings = detail["NetworkSettings"]["Ports"]["8080/tcp"]
            check(len(bindings) == 1 and bindings[0]["HostIp"] == "127.0.0.1", "Replica port must remain loopback")
            port = int(bindings[0]["HostPort"])
            self.replica_ports.append(port)
            self.wait(lambda: BASE["http"](f"http://127.0.0.1:{port}/actuator/health/readiness", timeout=3)[1].get("status") == "UP",
                      "Communication replica readiness", seconds=180)
            self.websocket_urls.append(f"ws://127.0.0.1:{port}/ws/websocket")
        print("READY two Communication replicas", flush=True)

    def seed(self):
        self.sql("USE eatzy_auth_db; INSERT INTO roles(id,name,active,version) VALUES(1,'CUSTOMER',1,0),(3,'RESTAURANT',1,0);")
        users = []
        for index in range(2):
            email = f"socket-{index}@example.test"
            _, registered = self.api("auth", "/api/v1/auth/register", method="POST",
                                     payload={"email": email, "password": self.password, "name": "Synthetic socket user"}, expected=(201,))
            identifier = int(registered["id"])
            self.sql(f"USE eatzy_auth_db; UPDATE users SET is_active=1 WHERE id={identifier};")
            _, login = self.api("auth", "/api/v1/auth/login", method="POST", payload={"username": email, "password": self.password})
            users.append((identifier, login["access_token"]))
        self.sql("USE eatzy_auth_db; INSERT INTO users(id,email,name,password,is_active,account_blocked,role_id) "
                 "VALUES(10001,'owner@example.test','Synthetic owner','NOT_A_LOGIN_CREDENTIAL',1,0,3);")
        self.sql("USE eatzy_restaurant_db; INSERT INTO restaurants(id,owner_id,name,slug,status,latitude,longitude) "
                 "VALUES(1,10001,'Synthetic realtime restaurant','synthetic-realtime','ACTIVE',10.5,106.5);")
        return users

    def publish(self, user_id, marker):
        payload = {"orderId": 42, "customerId": user_id, "restaurantId": 1, "newStatus": "READY", "smokeMarker": marker}
        line = ("event-id:realtime-" + marker + ",__TypeId__:java.util.LinkedHashMap,"
                "__KeyTypeId__:java.lang.String,__ContentTypeId__:java.lang.Object\t" + json.dumps(payload) + "\n")
        self.compose("exec", "-T", "kafka", "kafka-console-producer", "--bootstrap-server", "kafka:9092",
                     "--topic", "order-events", "--property", "parse.headers=true", input_text=line, timeout=30)

    def exercise(self, users):
        (first_id, first_token), (second_id, second_token) = users
        plan = {"first": self.websocket_urls[0], "second": self.websocket_urls[1],
                "firstToken": first_token, "secondToken": second_token, "api": self.urls["communication"]}
        plan_path = self.folder / "native-client-plan.json"
        plan_path.write_text(json.dumps(plan), encoding="utf-8")
        with (self.folder / "native-client.log").open("w", encoding="utf-8") as log:
            client = subprocess.Popen([self.node, str(ROOT / "scripts/realtime-fixture-client.cjs"), str(plan_path)],
                                      stdout=log, stderr=subprocess.STDOUT,
                                      creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            try:
                def signal(name):
                    check(client.poll() in (None, 0), "Native client failed; inspect redacted fixture logs")
                    return (self.folder / name).is_file()
                self.wait(lambda: signal("clients.connected"), "three authenticated STOMP clients", seconds=40)
                # Simulate an address reuse/lookup race: delivery address B with immutable owner A.
                # The outbound guard must drop it without disconnecting B's legitimate session.
                misrouted = {"recipient": "socket-1@example.test", "recipientId": first_id,
                             "destination": "/queue/orders", "payload": {"type": "ORDER_STATUS", "orderId": 42,
                             "data": {"smokeMarker": "wrong-owner"}}}
                self.compose("exec", "-T", "redis", "redis-cli", "PUBLISH", "eatzy:ws:fanout:v1", json.dumps(misrouted))
                for _ in range(5):
                    if signal("probe.received"): break
                    self.publish(first_id, "probe")
                    time.sleep(1)
                check(signal("probe.received"), "Both replica subscriptions must receive the readiness probe")
                self.publish(first_id, "broadcast")
                self.wait(lambda: signal("broadcast.received"), "one event on both replicas", seconds=30)
                self.publish(second_id, "private-beta")
                self.wait(lambda: signal("client.offline"), "private delivery and disconnect", seconds=30)
                self.publish(first_id, "offline")
                self.wait(lambda: signal("client.passed"), "reconnect, inbox and read ownership", seconds=40)
                check(client.wait(timeout=10) == 0, "Native STOMP client did not finish cleanly")
                check(self.scalar("SELECT COUNT(*) FROM eatzy_communication_db.notification_inbox WHERE delivery_key='event:realtime-broadcast';") == 2,
                      "Broadcast must create one inbox row for each of customer and owner")
                self.record("two actual Communication replicas: native STOMP fanout, recipient isolation and offline inbox/read ownership",
                            replicas=2, clients=3, oneEventSameNotificationId=True, reusedAddressGuard=True)
            finally:
                if client.poll() != 0:
                    try:
                        diagnostic = self.compose("exec", "-T", "kafka", "kafka-console-consumer", "--bootstrap-server", "kafka:9092",
                                                  "--topic", "order-events.DLT", "--from-beginning", "--max-messages", "1",
                                                  "--timeout-ms", "5000", "--property", "print.headers=true", "--property", "print.value=false",
                                                  required=False, timeout=20)
                        (self.folder / "dlt-diagnostic.log").write_text(self.redact(diagnostic.stdout + diagnostic.stderr), encoding="utf-8")
                    except Exception as failure:
                        self.proof["dltDiagnosticFailure"] = type(failure).__name__
                if client.poll() is None:
                    client.kill(); client.wait(timeout=10)
        self.verify_metrics(first_id)

    def metrics(self, port, authenticated=True):
        class NoRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, *args): return None
        request = urllib.request.Request(f"http://127.0.0.1:{port}/actuator/prometheus",
                                        headers={"X-Eatzy-Metrics-Token": self.metrics_token} if authenticated else {})
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
        try:
            response = opener.open(request, timeout=5)
        except urllib.error.HTTPError as error:
            response = error
        raw = response.read(8388609)
        check(len(raw) <= 8388608, "Metrics response exceeded fixture bound")
        return response.code, raw.decode("utf-8")

    def verify_metrics(self, user_id):
        for port in self.replica_ports:
            check(self.metrics(port, authenticated=False)[0] == 401, "Anonymous metrics must be rejected")
            status, body = self.metrics(port)
            check(status == 200 and "jvm_memory_used_bytes" in body, "Dedicated metrics credential/exporter unavailable")
            check("http_server_requests_seconds_bucket" in body, "Shared HTTP SLO buckets were not exported")
            check("kafka_consumer_fetch_manager_records_lag_max" in body, "Kafka client lag metric is missing")
        payload = {"orderId": 0, "customerId": user_id, "restaurantId": 1, "newStatus": "READY"}
        line = ("event-id:realtime-poison,__TypeId__:java.util.LinkedHashMap,"
                "__KeyTypeId__:java.lang.String,__ContentTypeId__:java.lang.Object\t" + json.dumps(payload) + "\n")
        self.compose("exec", "-T", "kafka", "kafka-console-producer", "--bootstrap-server", "kafka:9092",
                     "--topic", "order-events", "--property", "parse.headers=true", input_text=line, timeout=30)
        def dlt_acknowledged():
            total = 0.0
            for port in self.replica_ports:
                status, body = self.metrics(port)
                check(status == 200, "Metrics scrape failed during DLT recovery")
                total += sum(float(value) for value in re.findall(
                    r'^eatzy_kafka_dlt_published_total\{[^\n}]*topic="order-events"[^\n}]*\}\s+([0-9.eE+-]+)', body, re.MULTILINE))
            return total == 1.0
        self.wait(dlt_acknowledged, "one acknowledged DLT recovery exported across replicas", seconds=45)
        self.record("real process metrics: scoped credential, HTTP SLO buckets, Kafka lag and acknowledged DLT counter",
                    replicas=2, dltAcknowledged=1, anonymousMetricsRejected=True)


if __name__ == "__main__":
    RealtimeSmoke().execute()
