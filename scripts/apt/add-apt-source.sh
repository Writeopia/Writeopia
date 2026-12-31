#!/usr/bin/env bash
# Makes a Writeopia .deb add the Writeopia apt repository when it is installed, like Chrome or
# VS Code do: someone who installs the downloaded file with `sudo apt install ./Writeopia.deb`
# then gets every update through `apt upgrade`.
#
#   scripts/apt/add-apt-source.sh <deb> <armored-public-key> <signing-key-fingerprint>
#
# The .deb is rewritten in place:
#   - ships the repository key as /usr/share/keyrings/writeopia-archive-keyring.gpg (owned by
#     the package, so removing the package removes it),
#   - postinst (configure) writes /etc/apt/sources.list.d/writeopia.list,
#   - postrm (remove, purge) deletes that file, so no source is left whose key is gone.
# The paths and the line are the ones of the manual instructions (scripts/apt/README.md), so a
# machine set up by hand ends with the same single source, not a duplicate.
#
# It also lets the package install on Debian 13 and Ubuntu 24.04+, where the 64-bit time_t
# transition renamed two libraries jpackage lists (it copies the names of the Ubuntu 22.04 that
# builds it): `libasound2` becomes `libasound2t64 | libasound2`, and `libpng16-16`
# `libpng16-16t64 | libpng16-16`, so the old names still work on Debian 12 and Ubuntu 22.04.

set -euo pipefail

if [ "$#" -ne 3 ]; then
  echo "usage: $0 <deb> <armored-public-key> <signing-key-fingerprint>" >&2
  exit 2
fi

DEB="$1"
KEY="$2"
FINGERPRINT="$3"
KEYRING="/usr/share/keyrings/writeopia-archive-keyring.gpg"
LIST="/etc/apt/sources.list.d/writeopia.list"
SOURCE="deb [signed-by=$KEYRING] https://writeopia.io/apt stable main"
MARKER="# Writeopia apt source (scripts/apt/add-apt-source.sh)"

key_fingerprint="$(gpg --batch --show-keys --with-colons "$KEY" | awk -F: '/^fpr/ { print $10; exit }')"
if [ "$key_fingerprint" != "$FINGERPRINT" ]; then
  echo "$KEY is $key_fingerprint, not the repository key $FINGERPRINT" >&2
  exit 1
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
root="$work/root"
dpkg-deb --raw-extract "$DEB" "$root"
control="$root/DEBIAN"

if grep -qsF "$MARKER" "$control/postinst"; then
  echo "$DEB already adds the apt source" >&2
  exit 1
fi

# Whole package names only (not libasound2-data, nor a name that already ends in t64).
perl -pi -e '
  if (/^Depends:/) {
    s/(?<![\w.+-])libasound2(?![\w.+-])/libasound2t64 | libasound2/g;
    s/(?<![\w.+-])libpng16-16(?![\w.+-])/libpng16-16t64 | libpng16-16/g;
  }
' "$control/control"

mkdir -p "$root$(dirname "$KEYRING")"
gpg --batch --yes --dearmor --output "$root$KEYRING" "$KEY"
chmod 644 "$root$KEYRING"
if [ -f "$control/md5sums" ]; then
  (cd "$root" && md5sum "${KEYRING#/}") >> "$control/md5sums"
fi

# Puts the snippet right after the shebang, before the script's own `set -e` and its
# `exit 0`, so it runs whatever the rest does.
inject() {
  local script="$control/$1" snippet="$2"
  if [ -f "$script" ]; then
    if [ "$(head -c 2 "$script")" != "#!" ]; then
      echo "$1 has no shebang" >&2
      exit 1
    fi
    { head -n 1 "$script"; printf '%s\n' "$snippet"; tail -n +2 "$script"; } > "$script.new"
  else
    { echo '#!/bin/sh'; printf '%s\n' "$snippet"; echo 'exit 0'; } > "$script.new"
  fi
  mv "$script.new" "$script"
  chmod 755 "$script"
}

inject postinst "$MARKER
if [ \"\$1\" = configure ]; then
  echo '$SOURCE' > $LIST
fi"

inject postrm "$MARKER
case \"\$1\" in
  remove|purge) rm -f $LIST ;;
esac"

# xz: dpkg before 1.21.18 (Debian 11) can't read the zstd that Ubuntu's dpkg writes.
dpkg-deb --root-owner-group -Zxz --build "$root" "$work/out.deb" > /dev/null
mv "$work/out.deb" "$DEB"
echo "$DEB now adds the Writeopia apt source"
