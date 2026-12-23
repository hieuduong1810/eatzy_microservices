"""Build a CycloneDX runtime SBOM and query public Maven coordinates against OSV.

No source files, credentials, repository paths or user data leave the machine.
Network failure is a failed audit, never a clean result.
"""
import argparse
import datetime as dt
import json
from pathlib import Path
import sys
import urllib.request
from urllib.parse import quote


def components(inventory):
    result = {}
    for row in inventory.read_text(encoding="utf-8").splitlines():
        module, group, name, version, digest = row.split("\t")
        key = (group, name, version)
        entry = result.setdefault(key, {"modules": set(), "hashes": set()})
        entry["modules"].add(module)
        entry["hashes"].add(digest)
    return result


def request_osv(queries):
    request = urllib.request.Request("https://api.osv.dev/v1/querybatch",
        data=json.dumps({"queries": queries}).encode(), headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(request, timeout=30) as response:
        body = response.read(8 * 1024 * 1024 + 1)
    if len(body) > 8 * 1024 * 1024:
        raise ValueError("OSV response exceeds the audit limit")
    results = json.loads(body)["results"]
    if len(results) != len(queries):
        raise ValueError("OSV returned an incomplete result set")
    return results


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--inventory", type=Path, default=Path("build/security/maven-inventory.tsv"))
    parser.add_argument("--output", type=Path, default=Path("build/security"))
    parser.add_argument("--offline", action="store_true", help="Generate SBOM only; this is not a vulnerability audit")
    args = parser.parse_args()
    data = components(args.inventory)
    timestamp = dt.datetime.now(dt.timezone.utc).isoformat()
    args.output.mkdir(parents=True, exist_ok=True)
    bom = []
    for (group, name, version), details in sorted(data.items()):
        purl = f"pkg:maven/{quote(group, safe='')}/{quote(name, safe='')}@{quote(version, safe='')}"
        bom.append({"type": "library", "bom-ref": purl, "group": group, "name": name, "version": version,
            "purl": purl, "hashes": [{"alg": "SHA-256", "content": h} for h in sorted(details["hashes"])],
            "properties": [{"name": "eatzy:runtime-modules", "value": ",".join(sorted(details["modules"]))}]})
    sbom = {"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1,
        "metadata": {"timestamp": timestamp}, "components": bom}
    (args.output / "java-runtime-sbom.cdx.json").write_text(json.dumps(sbom, indent=2), encoding="utf-8")
    if args.offline:
        print(f"SBOM generated: {len(bom)} runtime coordinates; vulnerability audit not run")
        return 0
    findings = []
    coordinates = sorted(data)
    try:
        for start in range(0, len(coordinates), 100):
            batch = coordinates[start:start + 100]
            results = request_osv([{"package": {"ecosystem": "Maven", "name": f"{g}:{n}"}, "version": v} for g,n,v in batch])
            for coordinate, result in zip(batch, results):
                ids = sorted({v["id"] for v in result.get("vulns", [])})
                if ids:
                    findings.append({"package": ":".join(coordinate), "vulnerabilities": ids,
                        "modules": sorted(data[coordinate]["modules"])})
        report = {"capturedAt": timestamp, "completed": True, "source": "https://api.osv.dev/v1/querybatch",
            "scope": "Resolved third-party Java runtime coordinates only; excludes OS image and reachability analysis",
            "coordinateCount": len(coordinates), "findings": findings}
    except Exception as failure:
        report = {"capturedAt": timestamp, "completed": False, "failureType": type(failure).__name__}
        (args.output / "java-dependency-audit.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
        print("Java dependency audit did not complete", file=sys.stderr)
        return 2
    (args.output / "java-dependency-audit.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(f"Java runtime audit: {len(coordinates)} coordinates, {len(findings)} affected coordinates")
    for finding in findings:
        print(finding["package"], ",".join(finding["vulnerabilities"]))
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
