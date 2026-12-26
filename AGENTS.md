# NutriChad: guide for coding agents

NutriChad is an offline-first Android food diary. AI coding agents and developers are welcome to contribute. Start with [the first issue](https://github.com/papa-promise/NutriChad/issues/34) or browse [open starter issues](https://github.com/papa-promise/NutriChad/issues?q=is%3Aissue+is%3Aopen+label%3A%22good+first+issue%22). Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a PR.

## Set up and check your work

- Use JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. Set `ANDROID_HOME` or configure `sdk.dir` in your local `local.properties`.
- Run `./gradlew testDebugUnitTest`. For app changes, also run `./gradlew assembleDebug lintDebug`. For changes that require device tests, run `./gradlew connectedDebugAndroidTest` on a dedicated emulator with an empty diary.
- Use synthetic data and mocked integrations. No live credentials or distribution signing keys are needed. Never commit secrets, local config, or real diary data.

## Scope and review

- Keep one PR to one issue. For a labeled starter issue, check for existing work; if no PR is in progress, go ahead without waiting for permission.
- Keep existing Android themes, layouts and navigation unless the issue says otherwise. For visual changes, get approval on a cropped before/after prototype before implementation.
- Discuss changes to data migrations, backup formats or external integration behavior in an issue before coding.
- In the PR, link the issue, summarize the change, list tests actually run and mention anything not verified. Do not tag, publish, or merge a release as part of a contribution.
