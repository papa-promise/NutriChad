# NutriChad: guide for coding agents

NutriChad is an offline-first Android food diary. AI coding agents and developers are welcome to contribute. Start with [the first issue](https://github.com/papa-promise/NutriChad/issues/34) or browse [open starter issues](https://github.com/papa-promise/NutriChad/issues?q=is%3Aissue+is%3Aopen+label%3A%22good+first+issue%22). Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a PR.

## Set up and check your work

- Use JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. Set `ANDROID_HOME` or configure `sdk.dir` in your local `local.properties`.
- Run `./gradlew testDebugUnitTest`. For app changes, also run `./gradlew assembleDebug lintDebug`. For changes that require device tests, run `./gradlew connectedDebugAndroidTest` on a dedicated emulator with an empty diary.
- Use synthetic data and mocked integrations. No live credentials or distribution signing keys are needed. Never commit secrets, local config, or real diary data.

## Scope and review

- Keep one PR to one issue. For a labeled starter issue, check for existing work; if no PR is in progress, go ahead without waiting for permission.
- Preserve existing Android themes, layouts and navigation. For any visual change, follow the approval gate below.
- Discuss changes to data migrations, backup formats or external integration behavior in an issue before coding.
- In the PR, link the issue, summarize the change, list tests actually run and mention anything not verified. Do not tag, publish, or merge a release as part of a contribution.

## Credit issue reporters and idea authors

- Check the original issue author before starting work. If someone other than
  the owner filed the issue, or the owner explicitly attributes an
  owner-created issue to another person, credit that person for the applicable
  contribution. Verify the public GitHub handle and check for existing credit;
  do not guess a handle or publish a private identity.
- In the issue description or a short comment, link the original issue where
  available and name the person as the reporter or idea author. Carry that
  credit into the implementing PR. Use precise wording such as
  “Reported by @handle” or “Idea proposed by @handle.”
- Once the change actually ships, add or update one entry in
  [README → Supporters](.github/README.md#supporters), linking the issue or PR.
  Carry the same credit into manually maintained release notes when relevant.
  If only part shipped, credit that part without marking the whole issue done.
- Do not use `Co-authored-by` for issue reporting or ideas alone. If the person
  asks for a different public handle or no credit, respect that preference.

## Visual changes: baseline, prototype, approval

1. Capture the **current NutriChad build** on the exact screen and in the state
   affected by the change. Use synthetic data. Record the branch, commit SHA,
   app version, active theme and viewport/font scale. If there is no faithful
   screenshot of that state, stop the visual work and request one. Never
   substitute a redesigned or imagined screen.
2. Use that screenshot as the visual base. Show a labeled, equally scaled
   **Before → Proposed** crop; include the context needed to identify the control
   and, when applicable, the resulting dialog, menu or empty state. Highlight
   only the requested differences. Everything else stays as captured: layout,
   alignment, type, colors, theme roles, button rounding, navigation and spacing.
3. Send this prototype **privately to the owner** and wait for explicit approval
   before implementing the visual change. Never publish owner screenshots to a
   public issue, PR or CI artifact. Nonvisual independent work may continue.
   If a material deviation becomes necessary, call out the change, revise the
   crop and request approval again.
4. Verify the actual implementation against the approved design using the same
   state, viewport and theme. Report real before/after captures, what was
   tested, any remaining deviations and any unavailable checks.

## FatSecret live audit

The owner configured the protected `fatsecret-audit` environment for bounded tests on `main`. Use only the guarded workflow in [FATSECRET_LIVE_AUDIT.md](FATSECRET_LIVE_AUDIT.md). Never read, log, copy, or duplicate its secrets; use synthetic fixtures for normal development and CI.
