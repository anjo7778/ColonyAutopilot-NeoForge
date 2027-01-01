"""Publish only fixed labels and bounded counters from one hosted GameTest job."""
import json
import os
from pathlib import Path
import sys
from xml.etree import ElementTree


MARKER = "CAP_FOOD_JSON "
COMMON = ["pack", "policy", "terrain"]
START = ["finite_stock", "paid_meal", "eligibility"]
ADULTS = ["off_grid", "order", "claimed", "built", "staffed", "field", "harvest",
          "new_bread", "drawdown", "second_harvest", "replenished", "sustained"]
STAGES = set(COMMON + START + ADULTS + ["complete", "child_ineligible", "five_adults",
             "four_workers_one_child", "chunks", "founding", "household", "roles",
             "restricted", "adult_held", "sample"])
COUNTERS = {"ticks", "paid", "wheat", "harvests", "cycles", "bread", "seeds", "fedSamples",
            "hungry", "hallBread"}


def collect(case, status):
    biome = os.environ["AUTOPILOT_FOOD_BIOME"]
    if biome not in ("plains", "desert", "snowy_plains") or (case == "child" and biome != "plains"):
        raise SystemExit("Unexpected scenario")
    base = Path(os.environ["RUNNER_TEMP"]) / "autopilot-food"
    required = COMMON + ["five_adults" if case == "adults" else "four_workers_one_child"]
    required += START + (ADULTS if case == "adults" else ["child_ineligible"]) + ["complete"]
    passed = {}
    errors = []
    samples = []
    if status != 0:
        errors.append("gradle_failed")
    try:
        report = ElementTree.parse(f"build/reports/gametest/food-{case}.xml")
        tests = list(report.iter("testcase"))
        if (len(tests) != 1 or tests[0].get("classname") != "colonyautopilot_food_recovery:colony"
                or tests[0].get("name", "").lower() != "recoverfromshortage"
                or any(report.find(".//" + tag) is not None for tag in ("error", "failure", "skipped"))
                or any(int(suite.get(key, "0")) for suite in report.iter("testsuite")
                       for key in ("failures", "errors", "skipped"))):
            errors.append("unexpected_report")
    except (OSError, ValueError, ElementTree.ParseError):
        errors.append("missing_or_invalid_report")
    try:
        last_tick = 0
        with (base / f"{case}.log").open(encoding="utf-8", errors="replace") as stream:
            for line in stream:
                if MARKER not in line:
                    continue
                record, _ = json.JSONDecoder().raw_decode(line.split(MARKER, 1)[1])
                if (not isinstance(record, dict) or record.get("case") != case
                        or record.get("biome") != biome):
                    raise ValueError()
                name, result = record["milestone"], record["result"]
                values = {key: record[key] for key in COUNTERS}
                if (name not in STAGES or any(type(v) is not int or not 0 <= v <= 2**31-1
                                              for v in values.values())
                        or not last_tick <= values["ticks"] <= 480000 or "complete" in passed):
                    raise ValueError()
                last_tick = values["ticks"]
                if result == "fail":
                    errors.append(name)
                    break
                if name == "sample" and result == "observe" and case == "adults":
                    if len(samples) >= 400:
                        raise ValueError()
                    samples.append(values)
                elif (result == "pass" and name not in passed and
                      (name in required or (case == "adults" and name == "adult_held"))):
                    chain = COMMON + [required[3]] + START
                    if name in chain and any(prev not in passed for prev in chain[:chain.index(name)]):
                        raise ValueError()
                    if name in ADULTS[:7] and any(prev not in passed for prev in ADULTS[:ADULTS.index(name)]):
                        raise ValueError()
                    prerequisites = {"off_grid": ["eligibility"], "child_ineligible": ["eligibility"],
                                     "new_bread": ["harvest"], "drawdown": ["new_bread"],
                                     "second_harvest": ["harvest"], "replenished": ["second_harvest", "drawdown"],
                                     "sustained": ["replenished"], "complete": required[:-1]}
                    if any(prev not in passed for prev in prerequisites.get(name, [])):
                        raise ValueError()
                    passed[name] = values
                else:
                    raise ValueError()
    except (KeyError, TypeError, ValueError, OSError, RecursionError):
        errors.append("invalid_event_stream")
    missing = [stage for stage in required if stage not in passed]
    if not missing:
        if (passed["finite_stock"]["bread"] != 1 or passed["finite_stock"]["seeds"] != 48
                or passed["finite_stock"]["hungry"] != 5 or passed["finite_stock"]["hallBread"] != 1
                or passed["paid_meal"]["paid"] != 1 or passed["paid_meal"]["bread"] != 0
                or passed["paid_meal"]["hallBread"] != 0):
            errors.append("meal_accounting")
        final = passed["complete"]
        if case == "adults":
            if (passed["second_harvest"]["ticks"] - passed["harvest"]["ticks"] < 24000
                    or final["cycles"] < 2 or final["fedSamples"] < 21 or final["seeds"] < 1
                    or final["bread"] < 5 or final["hallBread"] < 5 or final["hungry"] or len(samples) < 21
                    or any(s["hungry"] or s["fedSamples"] < i + 1 or s["ticks"] != samples[-1]["ticks"] - (20-i)*1200
                           for i, s in enumerate(samples[-21:]))):
                errors.append("insufficient_recovery_evidence")
        elif final["ticks"] < 2400:
            errors.append("short_child_control")
    summary = dict(case=case, biome=biome, scope="food_recovery" if case == "adults" else "child_safety_only",
                   result="fail" if errors or missing else "pass", errors=errors, missing=missing,
                   milestones=passed, samples=samples)
    with (base / f"{case}.json").open("x", encoding="utf-8") as out:
        json.dump(summary, out, sort_keys=True, indent=2)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
        print("### Synthetic food ·", biome, "·", summary["scope"], "·", summary["result"], file=out)
        print("Observed", ", ".join(passed) or "no milestones", file=out)
        print("Missing", ", ".join(missing) or "none", file=out)
        print("Errors", ", ".join(errors) or "none", file=out)
        print("|Milestone|Ticks|Paid|Hungry|Wheat|Harvest cycles|Hall bread|Seeds|Fed samples|", file=out)
        print("|---|---:|---:|---:|---:|---:|---:|---:|---:|", file=out)
        for label, row in passed.items():
            print("|" + label + "|" + "|".join(str(row[k]) for k in
                ("ticks","paid","hungry","wheat","cycles","hallBread","seeds","fedSamples"))+"|", file=out)
    print(case, summary["result"], errors, missing)
    return int(bool(errors or missing))


if __name__ == "__main__":
    mode = os.environ.get("AUTOPILOT_FOOD_CASE")
    if (os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("HQ_HOST") != "github-hosted"
            or mode not in ("adults", "child")):
        raise SystemExit("Requires an isolated GitHub-hosted food case")
    sys.exit(collect(mode, int(sys.argv[1])))
