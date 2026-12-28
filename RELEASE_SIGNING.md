# Signing a NutriChad release in GitHub Actions

The **Sign Android release APK** workflow can build and sign for the existing
APK update channel without a Mac. It does not publish, create tags, or add an
APK to a release. It runs only when manually dispatched on `main`.

## One-time owner setup

1. Configure the repository environment **`apk-signing`**. Limit deployment
   to the branch `main` only (not tags), require a trusted reviewer and keep
   administrative bypass disabled if available. If there is a second trusted
   reviewer, prevent self-review; a solo maintainer cannot approve their
   own deployment with this rule enabled. Protect changes to `main` and
   this workflow. Forks and ordinary PR/push checks must not use this environment.
2. Locally verify that your **historical Android keystore** is the one used
   for the published APK, then provision it directly as GitHub *environment*
   secrets. Do not generate a replacement, share secrets in chat, publish the
   keystore as an artifact, or use ordinary repository secrets for this job.
   - `ANDROID_SIGNING_KEYSTORE_B64`: base64 of the original keystore bytes.
   - `ANDROID_SIGNING_KEY_ALIAS`: the original alias.
   - `ANDROID_SIGNING_STORE_PASSWORD`: the keystore password.
   - `ANDROID_SIGNING_KEY_PASSWORD`: password for that alias. If identical to
     the store password, set the same password in both fields.
   - Environment **variable** `ANDROID_SIGNING_KEYSTORE_TYPE`: `JKS` or
     `PKCS12`, matching the original keystore file.
3. Keep an offline copy and a secure password backup. Base64 is transport
   encoding, not encryption. GitHub stores environment secrets encrypted;
   the trusted hosted runner receives their decrypted values only in the
   protected signing step. Do not enable step/shell debug logging for signing.

The release certificate SHA-256 pinned in the workflow is
`59af1f3edffe4e3b96b3a5fda16eaa61c74b40d42ff50ac751193e1c4f1c9f79`.
It matches both historical public APKs:
[0.4.20 alpha.29](https://github.com/papa-promise/NutriChad/releases/tag/v0.4.20-alpha.29)
and [0.4.21 alpha.30](https://github.com/papa-promise/NutriChad/releases/tag/v0.4.21-alpha.30),
verified as single-signer packages with Android apksig. An unexpected signer is
an error, not a reason to edit the pinned value.

## For each release

1. Land the intended code and versionCode/versionName on `main`. Wait for
   the **Android** push workflow for that exact commit to succeed.
2. Run **Sign Android release APK** on `main`, entering the numeric Android
   CI run ID (from its URL) and expected APK versionName/versionCode. The
   unsigned job rejects an unrelated run, branch, repository or commit.
3. Review the intended SHA/version before approving `apk-signing`.
   The build job has no signing secrets. The signing job receives only the
   unsigned APK from the same run and its checksum. It does not check out the
   repository or execute Gradle. It verifies the package ID, version,
   alignment and historical certificate; the only signed artifact is the
   APK. The result summary contains the commit and both public SHA-256 digests.
4. Download the `signed-android` artifact and verify the checksum and cert.
   Install the previous published APK on a clean emulator, then install
   the new APK using `adb install -r` and launch it. No uninstall should
   be required. Confirm versionCode has increased.
5. Publish the exact verified APK separately against the tested commit/tag.
   Never substitute the unsigned intermediate, or use an APK from a different
   run. Keep the GitHub release/prerelease classification intentional.

See [GitHub environment protection](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments)
and [Android apksigner](https://developer.android.com/tools/apksigner).
