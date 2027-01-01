# Colony Autopilot for NeoForge

Development source for Minecraft 1.21.1, NeoForge 21.1.259 and MineColonies 1.1.1403. Based on Colony Autopilot by Backwards. See [license](phase6/LICENSE) and [asset credits](phase6/NOTICE.md).

The `phase6` tree contains the 1.3.46 development baseline. GitHub Actions applies the numbered [source changes](ci/layers) in order in a disposable checkout. They cover food recovery, workforce planning, construction, pickup accounting, diagnostics and patrol response.

[Verification runs](https://github.com/anjo7778/ColonyAutopilot-NeoForge/actions) use Java 21 and Gradle 9.2.1. Each run verifies dependency hashes, compiles the GameTest code, runs unit tests and assembles the mod on a standard GitHub-hosted Linux runner. The repository includes no mod binaries or saved worlds. Passing a build does not establish sustained food production or successful gameplay.

