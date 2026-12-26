# Working on BandWatch

These rules are for any AI assistant (Antigravity, Claude or another). More than one takes turns on this repo, so GitHub is the only shared state.

## Start here, every time
1. `git fetch origin && git switch main && git pull --ff-only`. Never trust an older local copy.
2. Read `HANDOFF.md`. It holds the owner's design decisions. Don't undo them.
3. Check recent work: `git log --oneline -15`, open pull requests, and the latest release.
4. If another assistant has an open pull request, finish or merge it before starting something that touches the same files.

## Making a change
- Work on a new branch and open a pull request. Don't push to `main`.
- Run `gradle testDebugUnitTest assembleDebug`. If the Android SDK isn't available, the pull request runs the same tests.
- Merge only when the checks pass. Squash merge.
- For anything users get, raise `versionCode` by 1 and update `versionName` in `app/build.gradle.kts`, and the version in `HANDOFF.md`.
- Record new design decisions in `HANDOFF.md` in the same pull request, so the next assistant sees them.
- Before you stop, push your work. Unpushed work is invisible to the next assistant.

## Releasing
1. **Test build:** on the pull request's pushed branch, run `tools/release.sh --test BandWatch-test.apk`. It signs with the release key but publishes nothing. Give the APK to the owner. It updates their installed copy.
2. **Release:** when the owner says it's good, merge, then run `tools/release.sh` from a clean, up-to-date `main`. It builds on GitHub, signs on your machine, publishes, and checks the download. It also removes the APKs of older releases, so only the newest can be downloaded.

It needs:
- `gh` signed in to the `bandwatch-app` account
- `apksigner` and `zipalign` (Android SDK build tools) and `keytool` (any JDK)
- the signing key at `~/.bandwatch/bandwatch-signing-key.txt`, or its path in `BANDWATCH_KEY_FILE`

Every release must use this same key, or phones refuse the update. Never make a new key. If the file is missing, ask the owner for it.

## Never
- Print, commit, upload or paste the signing key, or put it in a GitHub secret.
- Publish an APK signed only with `app/debug.keystore`. That key is public.
- Put personal names, emails, phone or location details, or links to private chats in commits, pull requests, releases or files. This repo is public.
- Skip or delete a failing test to get a build through.
