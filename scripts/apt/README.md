# apt repository

The Linux app is published as an apt repository by `.github/workflows/publish-apt.yml`:

- it builds the `.deb` for amd64 and arm64,
- signs the index with the repository key (`B599878C2F869061341647C2E901AE90BEF94A8E`, the one
  users already trust),
- uploads it to `gs://writeopia-apps-download2/apt` (canonical, every old `.deb` stays there) and
  `gs://writeopia-landing-page/apt` (served as `https://writeopia.io/apt`),
- replaces the landing page's direct downloads with the same files:
  `https://writeopia.io/apps-download/latest/Writeopia.deb` (amd64, the "Download .deb" link)
  and `Writeopia-arm64.deb` (arm64, which the landing page doesn't link yet).

The index lists only the version just built, like the old `reprepro` setup did. The script that
builds it, `build-apt-repo.sh`, keeps no state, and `test-apt-repo.yml` tests it on every pull
request that touches it.

## Installing (for users)

Download the package and install it (x86_64; on ARM64 the file is `Writeopia-arm64.deb`):

```sh
wget https://writeopia.io/apps-download/latest/Writeopia.deb
sudo apt install ./Writeopia.deb
```

Installing it also adds the apt repository (`add-apt-source.sh`, run by the publish workflow on
every `.deb`): the package ships the key as
`/usr/share/keyrings/writeopia-archive-keyring.gpg` and writes
`/etc/apt/sources.list.d/writeopia.list`, so later versions come with `sudo apt upgrade`.
Removing the package removes both.

Or add the repository by hand first (the same key and file, so nothing is duplicated):

```sh
wget -qO - https://writeopia.io/apt/public.key | sudo gpg --yes --dearmor -o /usr/share/keyrings/writeopia-archive-keyring.gpg
echo "deb [signed-by=/usr/share/keyrings/writeopia-archive-keyring.gpg] https://writeopia.io/apt stable main" | sudo tee /etc/apt/sources.list.d/writeopia.list
sudo apt update && sudo apt install writeopia
```

`public.key` is armored, so it goes through `gpg --dearmor`: apt reads a `.gpg` keyring only in
binary form. `https://storage.googleapis.com/writeopia-apps-download2/apt` serves the same
repository.

## Publishing a version

1. Bump `packageVersion` in the `linux { }` block of `application/composeApp/build.gradle.kts`.
   The workflow refuses a version that is already published.
2. Merge it to `main`, then run **Actions → Publish apt repository → Run workflow** on `main`
   (it only runs by hand).
3. Approve the `apt-release` deployment when GitHub asks.

## Storing the signing key (once)

The private key must never be in a repository, in a file of this repo or in a log. It lives in
two places only: a GitHub environment secret, which the workflow can read but nobody can read
back, and an offline backup.

### 1. Check the key file

From the folder that holds `private.key`:

```sh
gpg --show-keys private.key
```

This reads the file without importing it. The fingerprint shown must be
`B599878C2F869061341647C2E901AE90BEF94A8E`. To know if the key has a passphrase:

```sh
gpg --list-packets private.key 2>/dev/null | grep -qi protected && echo "has a passphrase" || echo "no passphrase"
```

### 2. Make the `apt-release` environment, locked down

**Settings → Environments → New environment → `apt-release`**, then:

- **Required reviewers:** add yourself. Every publish then waits for your click.
- **Deployment branches and tags:** *Selected branches and tags*, then add the branch `main`.
  A workflow run from any other branch or tag can't read the secrets, even one edited in a
  pull request.

The same with `gh`, if you prefer:

```sh
gh api -X PUT repos/Writeopia/Writeopia/environments/apt-release \
  -F "reviewers[][type]=User" -F "reviewers[][id]=$(gh api user -q .id)" \
  -F "deployment_branch_policy[protected_branches]=false" \
  -F "deployment_branch_policy[custom_branch_policies]=true"
gh api -X POST repos/Writeopia/Writeopia/environments/apt-release/deployment-branch-policies \
  -f name=main -f type=branch
```

Do this **before** adding the secrets, so they never sit in an unprotected environment.

### 3. Add the secrets

Put them in the environment, not in the repository secrets (those reach every workflow):

```sh
gh secret set APT_GPG_PRIVATE_KEY --repo Writeopia/Writeopia --env apt-release < private.key
```

The key goes from the file straight to GitHub: it is not printed and not kept in your shell
history. If the key has a passphrase:

```sh
gh secret set APT_GPG_PASSPHRASE --repo Writeopia/Writeopia --env apt-release
```

`gh` asks for the value and doesn't echo it. Never pass a secret with `--body`: it would stay in
your shell history.

Check that both are there (only the names are shown, never the values):

```sh
gh secret list --repo Writeopia/Writeopia --env apt-release
```

### 4. Keep an offline backup, then delete the loose copies

GitHub never gives a secret back, so keep one backup outside GitHub: an attachment in your password
manager, or an encrypted drive. Without it, losing the secret means a new key and every user
installing it again.

Then remove the other copies:

- `private.key` and `private-key-backup.gpg` in the `writeopia-apt-repo` repository. Removing
  them in a commit leaves them in its history. That repository is no longer needed once this
  workflow has published once: delete it on GitHub (after the backup above), or at least keep it
  private.
- Any local copy (`rm -P private.key` on macOS overwrites before deleting).

If the key was ever in a public place, make a new one instead (below).

## Replacing the key

1. `gpg --quick-gen-key "Writeopia APT Repository" rsa4096 sign never`
2. Put its fingerprint in `SIGNING_KEY_FINGERPRINT` in `publish-apt.yml`, and the key in the
   secret (`gpg --armor --export-secret-keys <fingerprint> | gh secret set APT_GPG_PRIVATE_KEY
   --repo Writeopia/Writeopia --env apt-release`).
3. If the new key has a passphrase (or a different one), set it too:
   `gh secret set APT_GPG_PASSPHRASE --repo Writeopia/Writeopia --env apt-release`. A new key
   without one needs the old secret gone:
   `gh secret delete APT_GPG_PASSPHRASE --repo Writeopia/Writeopia --env apt-release`.
   Check it with the passphrase test before publishing.
4. Publish a version. The workflow uploads the new `public.key`, and users run again:

   ```sh
   wget -qO - https://writeopia.io/apt/public.key | sudo gpg --yes --dearmor -o /usr/share/keyrings/writeopia-archive-keyring.gpg
   ```
