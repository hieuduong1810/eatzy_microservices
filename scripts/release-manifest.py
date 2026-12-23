"""Emit the image set only after every release image was pushed successfully."""
import json
import os
import re
import subprocess

services = ["discovery-server", "config-server", "api-gateway", "auth-service", "restaurant-service", "order-service",
            "communication-service", "cart-service", "payment-service", "interaction-service", "system-config-service", "ai-service"]
namespace = os.environ["DOCKERHUB_USER"]
tag = os.environ["EATZY_RELEASE_TAG"]
if not re.fullmatch(r"main-[0-9a-f]{40}-[0-9]+-[0-9]+", tag):
    raise SystemExit("Expected a unique commit/run/attempt release tag")
images = {}
for service in services:
    repository = f"{namespace}/eatzy-{service}"
    metadata = json.loads(subprocess.check_output(["docker", "image", "inspect", f"{repository}:{tag}"], text=True))[0]
    digest = next((d for d in metadata.get("RepoDigests", []) if d.startswith(repository + "@sha256:")), None)
    if digest is None:
        raise SystemExit(f"Image is not confirmed pushed: eatzy-{service}")
    images[f"eatzy-{service}"] = {"tag": f"{repository}:{tag}", "digest": digest}
print(json.dumps({"commit": os.environ["GITHUB_SHA"], "releaseTag": tag, "images": images}, indent=2))
