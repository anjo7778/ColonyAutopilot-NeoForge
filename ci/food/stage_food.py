"""Stage one case per disposable GitHub-hosted job. No network or dependency resolution."""
import argparse
import os
from pathlib import Path
import shutil
import sys

sys.dont_write_bytecode = True
from compact_farm import RELATIVE, blueprint
from services import markers


def stage_sources():
    """Copy only the public template and Java source. Never prepare a world or write an EULA here."""
    if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("HQ_HOST") != "github-hosted":
        raise SystemExit("Requires GitHub-hosted Actions")
    src = Path(__file__).resolve().parent
    workspace = Path(os.environ["GITHUB_WORKSPACE"]).resolve(strict=True)
    project = Path.cwd().resolve()
    if project != workspace / "phase6" or src != workspace / "ci/food":
        raise SystemExit("Stage from the disposable checkout's phase6 directory")
    test = project / "src/gameTest"
    java = test / "java/fixture"
    data = test / "resources/data"
    template = data / "colonyautopilot_gametest/structure/colony.nbt"
    paths = [java / n for n in ("NativeFixtureReady.java", "NativeCoordinatedSiteGameTests.java")]
    prod = project / "src/main/java/com/backwards/colonyautopilot"
    paths.extend([prod / "MealFinish.java", prod / "FoundingGrain.java", prod / "RemoteDefense.java",
                  prod / "PickupStock.java", prod / "FoodSiteHistory.java", template])
    if not all(p.is_file() and p.resolve().is_relative_to(project) for p in paths):
        raise SystemExit("Missing matching native Flight 4 fixture or production inputs")
    if "fitsDay(" not in (prod / "MealFinish.java").read_text() or "localTurn(" not in (prod / "FoundingGrain.java").read_text():
        raise SystemExit("Missing the daylight or wet-bank revision")
    fixture = java / "SyntheticFoodRecoveryGameTest.java"
    resource = data / "colonyautopilot_food_recovery/structure/colony.nbt"
    for path in (resource, fixture):
        if path.exists() or path.resolve() != path:
            raise SystemExit("Refusing to overwrite an existing fixture")
    resource.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(template, resource)
    shutil.copyfile(src / fixture.name, fixture)


def stage(case):
    if (os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch" or os.environ.get("FOOD_PREFLIGHT")
            or os.environ.get("AUTOPILOT_FOOD_CASE") != case):
        raise SystemExit("Only the approved gameplay job can stage a server")
    stage_sources()
    src = Path(__file__).resolve().parent
    project = Path.cwd().resolve()
    scratch = Path(os.environ["RUNNER_TEMP"]).resolve(strict=True) / "autopilot-food"
    run = scratch / ("headless-gametest-food-" + case)
    pack = run / "blueprints/autopilot_synthetic"
    xml = project / "build/reports/gametest" / ("food-" + case + ".xml")
    for path in (scratch, run, xml, project / "build/headless-gametest/eula.txt"):
        if path.exists() or path.resolve() != path:
            raise SystemExit("Expected a fresh job without overrides")
    pack.mkdir(parents=True)
    shutil.copyfile(src / "pack.json", pack / "pack.json")
    shutil.copyfile(project / "src/main/resources/assets/colonyautopilot/textures/item/zone_marker.png", pack / "farm.png")
    design = pack / RELATIVE
    design.parent.mkdir(parents=True)
    with design.open("xb") as out:
        out.write(blueprint())
    for path, content in markers():
        marker = pack / path
        marker.parent.mkdir(parents=True, exist_ok=True)
        with marker.open("xb") as out:
            out.write(content)
    # Leave any acceptance prompt to Minecraft. Never write or copy agreement files.
    print("Staged synthetic food case", case)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("case", choices=("adults", "child"))
    stage(parser.parse_args().case)
