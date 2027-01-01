"""Compile-only HQ helper. Report proposed pins without blessing or installing them."""
import gzip
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from xml.etree import ElementTree

from public_gate import public_profiles, jar, need
from stage_food import stage_sources
from compact_farm import blueprint, RELATIVE
from services import markers


def summary(line):
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
        print(line, file=out)


def stage(root):
    os.chdir(root / "phase6")
    stage_sources()
    # Exercise only the original source encoders in memory. No game directory or EULA.
    pack = json.loads((root / "ci/food/pack.json").read_bytes())
    need(pack.get("name") == "autopilot_synthetic" and pack.get("mods") == ["minecolonies", "structurize"]
         and pack.get("pack-format") == "1", "Unexpected synthetic pack metadata")
    entries = [(RELATIVE, blueprint()), *markers()]
    need(len(entries) == len({name for name, _ in entries}) == 8, "Unexpected synthetic designs")
    for path, compressed in entries:
        raw = gzip.decompress(compressed)
        need(raw.startswith(b"\x0a\0\0") and path.encode("ascii") in raw and b"primary_offset" in raw,
             "Incomplete synthetic design")
    summary("One fixture source and one template staged. Eight in-memory designs encoded. Native parsing is pending.")


def receipt(project):
    expected = json.loads((project / "ci/mods.sha256.json").read_bytes())
    rows = (project / "build/reports/ci-mods.sha256").read_text().splitlines()
    need(sorted(rows) == sorted(digest + "  " + key for key, digest in expected.items()),
         "Missing or incorrect hosted mod verification receipt")
    return len(rows)


def candidates(root, edition):
    project = root / ("phase6" if edition == "autopilot" else "paired")
    count = receipt(project)
    meta = project / "gradle/verification-metadata.xml"
    need(meta.is_file() and meta.resolve() == meta, "No fresh Gradle metadata")
    tree = ElementTree.parse(meta)
    proposed = set()
    for item in tree.iterfind(".//{*}components/{*}component"):
        coords = tuple(item.get(k, "") for k in ("group", "name", "version"))
        for artifact in item.findall("{*}artifact"):
            name = artifact.get("name", "")
            need(all(re.fullmatch(r"[A-Za-z0-9_+.$@~=-]{1,320}", s) for s in (*coords, name)),
                 "Unrecognized metadata field. No raw metadata printed.")
            hashes = [node.get("value", "") for node in artifact.findall("{*}sha256")]
            hashes.extend(h.get("value", "") for h in artifact.findall("{*}sha256/{*}also-trust"))
            need(hashes and all(re.fullmatch("[0-9a-f]{64}", value) for value in hashes),
                 "Expected candidate SHA-256 data")
            for value in hashes:
                proposed.add((*coords, name, value))
    need(0 < len(proposed) <= 15000, "Unexpected metadata size")
    # Never feed a newly observed checksum back into a verification step.
    destination = Path(os.environ["RUNNER_TEMP"]) / (edition + "-unreviewed.xml")
    need(not destination.exists(), "Duplicate candidate run")
    with destination.open("xb") as out:
        out.write(meta.read_bytes())
    meta.unlink()
    for row in sorted(proposed):
        print("FOOD_CANDIDATE", edition, *row)
    summary(f"{edition} · {count} existing direct mod hashes verified. {len(proposed)} unapproved dependency observations in the step log.")


def sdk(root):
    old = root / "paired/build/classes/java/sdk"
    new = root / "phase6/build/classes/java/main"
    prefix = Path("com/backwards/colonyautopilot/api")
    expected = {"AddonApi", "MilitaryApi", "SupplyAcquisition", "LedgerIntegration"}
    files = sorted((old / prefix).glob("*.class"))
    need({p.stem for p in files if "$" not in p.stem} == expected, "Unexpected companion SDK")
    # Inspect public declarations on compiled bytecode. javap does not start the game or load the mods.
    def declarations(folder):
        types = [".".join(p.relative_to(old).with_suffix("").parts) for p in files]
        data = subprocess.run([str(Path(os.environ["JAVA_HOME"]) / "bin/javap"),
                               "-public", "-s", "-classpath", str(folder), *types],
                              capture_output=True, text=True, check=True, timeout=90)
        return [s.strip() for s in data.stdout.splitlines() if s.strip() and not s.startswith("Compiled from")]
    need(all((new / p.relative_to(old)).is_file() for p in files), "Missing API class")
    companion = declarations(old)
    need(companion and companion == declarations(new), "Published API declarations diverge. Review before gameplay.")
    summary("Compiled public SDK declarations match. No server, colony, player or world was started.")


def main():
    need(os.environ.get("GITHUB_ACTIONS") == "true" and os.environ.get("HQ_HOST") == "github-hosted"
         and os.environ.get("FOOD_PREFLIGHT") == "compile" and "FOOD_EULA" not in os.environ,
         "Expected an isolated hosted compile job")
    root = Path(os.environ["GITHUB_WORKSPACE"]).resolve(strict=True)
    need(root == Path.cwd().resolve() and Path(__file__).resolve().parent == root / "ci/food", "Incorrect checkout")
    command, = sys.argv[1:]
    if command == "profiles":
        public_profiles(root)
        for project in (root / "phase6", root / "paired"):
            need(not (project / "gradle/verification-metadata.xml").exists() and not (project / "build").exists(),
                 "Expected clean baseline. Do not overwrite locks.")
    elif command == "companion":
        jar(root)
        candidates(root, "overhaul")
    elif command == "stage":
        stage(root)
    elif command == "finish":
        candidates(root, "autopilot")
        sdk(root)
    else:
        raise SystemExit("Unknown preflight step")


if __name__ == "__main__":
    main()
