"""Lint/test monitoring, provision Grafana, and rehearse Prometheus -> local Alertmanager.

Only disposable containers/tmpfs, synthetic credentials and a deliberately unreachable loopback
scrape target. Refuses external notification receivers. Never reads owner .env or database.
"""
import base64
import json
from pathlib import Path
import re
import runpy
import secrets
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
BASE = runpy.run_path(str(ROOT / "scripts/verify-isolated-saga.py"))
run, check, http = BASE["run"], BASE["check"], BASE["http"]


class Monitoring:
    def __init__(self):
        self.project = "eatzy-audit-monitoring-" + uuid.uuid4().hex[:12]
        self.folder = ROOT / "build/review" / self.project
        self.folder.mkdir(parents=True)
        (self.folder / "empty.env").write_text("", encoding="utf-8")
        self.token, self.password = secrets.token_hex(32), secrets.token_hex(32)
        self.authorization = "Basic " + base64.b64encode(("admin:" + self.password).encode()).decode()
        self.path = self.folder / "compose.json"
        self.created = False
        self.proof = {"project": self.project, "scope": "Private synthetic monitoring rehearsal; no external receivers or owner app/DB",
                      "checks": [], "startedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}

    def compose(self, *args, required=True):
        check(re.fullmatch(r"eatzy-audit-monitoring-[a-f0-9]{12}", self.project) is not None, "Unsafe project")
        check(self.folder.resolve().parent == (ROOT / "build/review").resolve(), "Unsafe output directory")
        return run("docker", "compose", "--project-directory", str(self.folder), "--env-file", str(self.folder / "empty.env"),
                   "-p", self.project, "-f", str(self.path), *args, timeout=180, required=required)

    def configure(self):
        config = json.loads(run("docker", "compose", "--project-directory", str(ROOT), "--env-file", str(self.folder / "empty.env"),
                                "-f", str(ROOT / "monitoring/docker-compose.monitoring.yml"), "--profile", "monitoring",
                                "config", "--format", "json").stdout)
        source = ROOT / "monitoring"
        alert_config = (source / "alertmanager/config.yml").read_text(encoding="utf-8")
        check(re.search(r"(?m)^\s*(?:[a-z0-9_]+_configs|smtp_[a-z0-9_]+)\s*:", alert_config) is None,
              "Verification refuses external notification receivers")
        (self.folder / "metrics-token").write_text(self.token, encoding="utf-8")
        (self.folder / "grafana-password").write_text(self.password, encoding="utf-8")
        fixture_config = {"global": {"scrape_interval": "2s", "evaluation_interval": "2s", "scrape_timeout": "1s"},
                          "alerting": {"alertmanagers": [{"static_configs": [{"targets": ["alertmanager:9093"]}]}]},
                          "rule_files": ["/rules/alert.rules.yml"],
                          "scrape_configs": [{"job_name": "eatzy-microservices", "static_configs": [
                              {"targets": ["127.0.0.1:9"], "labels": {"application": "fixture"}}]}]}
        (self.folder / "prometheus.json").write_text(json.dumps(fixture_config), encoding="utf-8")
        images = {name: config["services"][name]["image"] for name in ("prometheus", "alertmanager", "grafana")}
        for image in images.values():
            check("@sha256:" in image, "Monitoring image must have an immutable digest")
            run("docker", "image", "inspect", image)
        # These validation commands cannot send metrics, alerts, or files to any network.
        common = ["--rm", "--network", "none", "--mount", f"type=bind,source={source / 'prometheus'},target=/rules,readonly",
                  "--workdir", "/rules", "--entrypoint", "/bin/promtool", images["prometheus"]]
        run("docker", "run", *common, "test", "rules", "alert.rules.test.yml")
        run("docker", "run", "--rm", "--network", "none", "--mount", f"type=bind,source={source / 'alertmanager/config.yml'},target=/config.yml,readonly",
            "--entrypoint", "/bin/amtool", images["alertmanager"], "check-config", "/config.yml")
        run("docker", "run", "--rm", "--network", "none", "--mount", f"type=bind,source={source / 'prometheus'},target=/rules,readonly",
            "--mount", f"type=bind,source={self.folder / 'metrics-token'},target=/run/secrets/eatzy-metrics-token,readonly",
            "--entrypoint", "/bin/promtool", images["prometheus"], "check", "config", "/rules/prometheus.yml")
        def bind(path, target): return {"type": "bind", "source": str(path), "target": target, "read_only": True}
        label = {"purpose": "eatzy-isolated-audit"}
        services = {
            "prometheus": {"image": images["prometheus"], "labels": label, "mem_limit": "256m", "cpus": 1,
                           "ports": ["127.0.0.1:0:9090"], "tmpfs": ["/prometheus:rw,nosuid,uid=65534,gid=65534,mode=0770,size=128m"],
                           "command": ["--config.file=/fixture/prometheus.json"],
                           "volumes": [bind(self.folder / "prometheus.json", "/fixture/prometheus.json"), bind(source / "prometheus/alert.rules.yml", "/rules/alert.rules.yml")]},
            "alertmanager": {"image": images["alertmanager"], "labels": label, "mem_limit": "128m", "cpus": 0.5,
                             "ports": ["127.0.0.1:0:9093"], "tmpfs": ["/alertmanager:rw,nosuid,uid=65534,gid=65534,mode=0770,size=32m"],
                             "command": ["--config.file=/etc/alertmanager/config.yml"], "volumes": [bind(source / "alertmanager/config.yml", "/etc/alertmanager/config.yml")]},
            "grafana": {"image": images["grafana"], "labels": label, "mem_limit": "384m", "cpus": 1,
                        "ports": ["127.0.0.1:0:3000"], "tmpfs": ["/var/lib/grafana:rw,nosuid,uid=472,gid=0,mode=0770,size=128m"],
                        "environment": dict(config["services"]["grafana"]["environment"], GF_PLUGINS_PREINSTALL_DISABLED="true"),
                        "volumes": [bind(source / "grafana/provisioning", "/etc/grafana/provisioning"),
                                    bind(source / "grafana/dashboards", "/var/lib/grafana/dashboards"),
                                    bind(self.folder / "grafana-password", "/run/secrets/grafana-admin-password")]}}
        self.path.write_text(json.dumps({"services": services, "networks": {"default": {"labels": label}}}, indent=2), encoding="utf-8")
        self.proof["images"] = images
        self.proof["checks"].append("promtool config/rule tests and amtool config validation")
        print("PASS monitoring config and alert rule tests", flush=True)

    def url(self, service, container_port):
        identifier = self.compose("ps", "-q", service).stdout.strip()
        check(re.fullmatch(r"[a-f0-9]{64}", identifier) is not None, "Expected one owned container")
        detail = json.loads(run("docker", "inspect", identifier).stdout)[0]
        labels = detail["Config"]["Labels"]
        check(labels.get("com.docker.compose.project") == self.project and labels.get("purpose") == "eatzy-isolated-audit", "Wrong container ownership")
        binding = detail["NetworkSettings"]["Ports"][str(container_port) + "/tcp"]
        check(len(binding) == 1 and binding[0]["HostIp"] == "127.0.0.1", "Test API must remain loopback")
        return "http://127.0.0.1:" + binding[0]["HostPort"]

    def wait(self, predicate, description, seconds=120):
        deadline, announced = time.monotonic() + seconds, time.monotonic()
        while time.monotonic() < deadline:
            try:
                if predicate(): return
            except (OSError, RuntimeError, ValueError): pass
            if time.monotonic() - announced > 25:
                print("Waiting: " + description, flush=True); announced = time.monotonic()
            time.sleep(1)
        raise RuntimeError("Timed out: " + description)

    def exercise(self):
        self.created = True
        self.compose("up", "-d")
        grafana, prometheus, alerts = self.url("grafana", 3000), self.url("prometheus", 9090), self.url("alertmanager", 9093)
        self.wait(lambda: http(grafana + "/api/health", timeout=3)[1].get("database") == "ok", "Grafana SQLite/readiness")
        headers = {"Authorization": self.authorization}
        dashboard = http(grafana + "/api/dashboards/uid/eatzy-backend-overview", headers=headers)[1]
        check(dashboard["dashboard"]["title"] == "Eatzy backend operations" and len(dashboard["dashboard"]["panels"]) == 13,
              "Grafana dashboard provisioning failed")
        datasource = http(grafana + "/api/datasources/uid/eatzy-prometheus", headers=headers)[1]
        check(datasource["url"] == "http://prometheus:9090", "Dashboard datasource binding failed")
        self.proof["checks"].append("Grafana real API: provisioned 13 panels with the expected datasource")
        print("PASS Grafana provisioned dashboard and datasource", flush=True)
        def fired():
            source = http(prometheus + "/api/v1/alerts", timeout=3)[1]["data"]["alerts"]
            receiver = http(alerts + "/api/v2/alerts", timeout=3)[1]
            match = lambda item: item["labels"].get("alertname") == "EatzyScrapeUnavailable" and item["labels"].get("application") == "fixture"
            return any(match(item) and item["state"] == "firing" for item in source) and any(match(item) for item in receiver)
        self.wait(fired, "Prometheus firing -> local-only Alertmanager receipt", seconds=180)
        self.proof["checks"].append("Actual scrape failure fires after two minutes and reaches local-only Alertmanager; no external receiver")
        print("PASS Prometheus -> Alertmanager alert rehearsal without external notification", flush=True)

    def execute(self):
        try:
            self.configure(); self.exercise(); self.proof["passed"] = True
        except BaseException as failure:
            self.proof["passed"] = False; self.proof["failure"] = type(failure).__name__
            raise
        finally:
            if self.created:
                try:
                    logs = self.compose("logs", "--no-color", "--tail", "100", required=False).stdout
                    for value in (self.token, self.password, self.authorization): logs = logs.replace(value, "[SYNTHETIC_REDACTED]")
                    (self.folder / "application.log").write_text(logs, encoding="utf-8")
                finally:
                    self.compose("down", "--remove-orphans", "--timeout", "10", required=False)
                remaining = run("docker", "ps", "-aq", "--filter", "label=com.docker.compose.project=" + self.project).stdout.strip()
                networks = run("docker", "network", "ls", "-q", "--filter", "label=com.docker.compose.project=" + self.project).stdout.strip()
                self.proof["cleanedUp"] = not remaining and not networks
                if not self.proof["cleanedUp"]: self.proof["passed"] = False
            self.proof["finishedAt"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
            (self.folder / "proof.json").write_text(json.dumps(self.proof, indent=2), encoding="utf-8")
            print("Proof: " + str((self.folder / "proof.json").relative_to(ROOT)), flush=True)
            if self.created and not self.proof.get("cleanedUp"): raise RuntimeError("Monitoring fixture cleanup could not be verified")


if __name__ == "__main__": Monitoring().execute()
