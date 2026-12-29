# Set up Android release signing

GitHub Actions signs both KeepScore (`original`) and KScore (`two`) release APKs with the same
keystore on every `v*` tag push. Untagged builds still use debug signing and need no secrets.
If the release secrets are missing or signing fails, no GitHub Release is published.

## 1. Create a signing keystore once

On a trusted machine with a JDK, run:

```sh
mkdir -p "$HOME/.keepscore-signing"
chmod 700 "$HOME/.keepscore-signing"
keytool -genkeypair -storetype PKCS12 \
  -keystore "$HOME/.keepscore-signing/keepscore-release.p12" \
  -alias keepscore -keyalg RSA -keysize 3072 -validity 10000
```

Choose a strong password when prompted. The workflow expects a PKCS#12 keystore whose key and
keystore use the same password. If this fork already distributes APKs signed with a release key,
reuse that key instead of generating a new one. Keep a secure backup of the keystore and password
outside GitHub; never commit the keystore, its Base64 representation, or the password. Losing the
signing key means you cannot ship in-place updates to APKs signed with it.

## 2. Add GitHub Actions secrets

In the target repository, go to **Settings → Secrets and variables → Actions → New repository
secret**. Add these three secrets:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded contents of `keepscore-release.p12` |
| `ANDROID_KEYSTORE_PASSWORD` | The password entered in `keytool` |
| `ANDROID_KEY_ALIAS` | `keepscore`, or the alias you used |

Alternatively, from a checkout of the target repository with `gh` authenticated:

```sh
base64 < "$HOME/.keepscore-signing/keepscore-release.p12" | tr -d '\n' | gh secret set ANDROID_KEYSTORE_BASE64
gh secret set ANDROID_KEYSTORE_PASSWORD
gh secret set ANDROID_KEY_ALIAS
```

Enter the password and alias at the prompts. Base64 is not encryption; treat the encoded value
like the keystore itself. Restrict who can push release tags and change the workflow: the tag
selects the code that runs in the release build.

## 3. Publish and verify a release

Once the workflow is on GitHub, tag the commit you want to release and push the tag. Replace
`v1.5.2` with your release version:

```sh
git tag v1.5.2
git push origin v1.5.2
```

Set `versionName` in `KeepScore/build.gradle` for the release and increment `versionCode` for new
versions; the Git tag names the GitHub Release but does not change the APK version. The release
has two APK downloads: `KeepScore-original-release.apk` and `KeepScore-two-release.apk`.

To inspect the signing certificate on a downloaded APK, use the Android SDK's `apksigner`:

```sh
apksigner verify --print-certs KeepScore-two-release.apk
```

The signer certificate SHA-256 fingerprint should match for both flavors and stay the same across
releases. The release key cannot update older CI debug APKs or Play Store APKs signed with a
different key. If you have one installed with the same application ID, back up your saved games
before uninstalling it and installing the release APK.
