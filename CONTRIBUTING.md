# Contributing to FilaScope

Thanks for helping. Bug reports with a capture description, measurement fixes, compatibility fixes, documentation and focused interface improvements are welcome.

## Set up

1. Install JDK 25.
2. Clone the repository and run `./gradlew build` (`gradlew.bat build` on Windows). The build downloads the FilaMCUI release named in `gradle.properties`.
3. Run `./gradlew runClient` and press F6 in game.

To change FilaMCUI at the same time, clone it next to this repository and pass `-PfilaMcUiCheckout=../filamcui`.

## Before opening a pull request

- `./gradlew build` passes.
- Instrumentation changes pass `./gradlew runProfilingTest`, and each wrapper still calls its original exactly once.
- Interface changes pass `./gradlew runInterfaceTest`. Check the screenshots it writes to `run/interface-test/screenshots`.
- Changes that may affect cost come with numbers from `runInterfaceBenchmark` or `runGameplayBenchmark` and the conditions in `PERFORMANCE.md`.
- User-visible changes update `docs/USER_GUIDE.md` and `CHANGELOG.md`.
- Commits contain no `run/`, `build/` or IDE files.

## Principles

- Measurements are never changed for presentation. Animation affects how values are displayed, not what was recorded.
- Missing data stays missing, and sampled activity is never presented as CPU time.
- Profiling, instrumentation and UI stay in separate layers ([docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)). Reusable rendering belongs in FilaMCUI.

## AI-assisted contributions

Contributions written with AI tools are welcome and are reviewed like any other. Understand and test what you submit, and follow [AGENTS.md](AGENTS.md). Unverified changes to instrumentation or measurements won't be merged.

## License

By contributing, you agree that your contribution is licensed under the [MIT License](LICENSE).
