#!/usr/bin/env bash
# Builds a signed apt repository (suite "stable", component "main") from the .deb files in a
# folder. It keeps no state: the index lists only the packages given, which is what the
# repository has always served (one version, the latest).
#
#   scripts/apt/build-apt-repo.sh <debs-dir> <out-dir> <signing-key-fingerprint>
#
# Environment:
#   APT_ARCHES     architectures to publish (default "amd64 arm64"); each needs one .deb.
#   GPG_PASSPHRASE passphrase of the signing key, if it has one.
#   GNUPGHOME      keyring holding the secret signing key (gpg's default otherwise).
#
# Output, ready to copy under <bucket>/apt/:
#   pool/main/<letter>/<package>/<package>_<version>_<arch>.deb
#   dists/stable/{Release,Release.gpg,InRelease}
#   dists/stable/main/binary-<arch>/{Packages,Packages.gz,Release}
#   dists/stable/main/binary-<arch>/by-hash/{SHA256,SHA512}/<hash>
#   public.key

set -euo pipefail

if [ "$#" -ne 3 ]; then
  echo "usage: $0 <debs-dir> <out-dir> <signing-key-fingerprint>" >&2
  exit 2
fi

DEBS_DIR="$(cd "$1" && pwd)"
OUT_DIR="$2"
FINGERPRINT="$3"
SUITE="stable"
COMPONENT="main"
ARCHES="${APT_ARCHES:-amd64 arm64}"

mkdir -p "$OUT_DIR"
OUT_DIR="$(cd "$OUT_DIR" && pwd)"

shopt -s nullglob
debs=("$DEBS_DIR"/*.deb)
if [ "${#debs[@]}" -eq 0 ]; then
  echo "No .deb file in $DEBS_DIR" >&2
  exit 1
fi

for deb in "${debs[@]}"; do
  package="$(dpkg-deb --field "$deb" Package)"
  version="$(dpkg-deb --field "$deb" Version)"
  arch="$(dpkg-deb --field "$deb" Architecture)"
  pool="$OUT_DIR/pool/$COMPONENT/${package:0:1}/$package"
  mkdir -p "$pool"
  cp "$deb" "$pool/${package}_${version}_${arch}.deb"
  echo "Added ${package} ${version} (${arch})"
done

cd "$OUT_DIR"

for arch in $ARCHES; do
  dir="dists/$SUITE/$COMPONENT/binary-$arch"
  mkdir -p "$dir"
  dpkg-scanpackages --arch "$arch" pool /dev/null > "$dir/Packages"
  if ! grep -q "^Architecture: $arch$" "$dir/Packages"; then
    echo "No $arch package: every architecture in APT_ARCHES needs a .deb" >&2
    exit 1
  fi
  gzip -9 --no-name --keep --force "$dir/Packages"
  printf 'Archive: %s\nComponent: %s\nArchitecture: %s\n' "$SUITE" "$COMPONENT" "$arch" > "$dir/Release"
done

# Written outside dists/ so the Release file does not list itself.
apt-ftparchive \
  -o APT::FTPArchive::Release::Origin=Writeopia \
  -o APT::FTPArchive::Release::Label=Writeopia \
  -o APT::FTPArchive::Release::Suite="$SUITE" \
  -o APT::FTPArchive::Release::Codename="$SUITE" \
  -o APT::FTPArchive::Release::Architectures="$ARCHES" \
  -o APT::FTPArchive::Release::Components="$COMPONENT" \
  -o APT::FTPArchive::Release::Description="Writeopia APT Repository" \
  release "dists/$SUITE" > Release.tmp
# By-hash copies of the indexes (written after the Release, which must not list them).
# With Acquire-By-Hash, apt fetches an index by the hash its InRelease names, so a client
# holding the previous InRelease while a publish is under way still finds the files it signed:
# the old copies are never deleted.
for arch in $ARCHES; do
  dir="dists/$SUITE/$COMPONENT/binary-$arch"
  for algo in SHA256 SHA512; do
    mkdir -p "$dir/by-hash/$algo"
    for index in Packages Packages.gz; do
      sum="$(openssl dgst "-$(echo "$algo" | tr '[:upper:]' '[:lower:]')" -r "$dir/$index" | cut -d' ' -f1)"
      cp "$dir/$index" "$dir/by-hash/$algo/$sum"
    done
  done
done
awk '{ print } /^Description:/ { print "Acquire-By-Hash: yes" }' Release.tmp > "dists/$SUITE/Release"
rm Release.tmp

sign() {
  # The passphrase goes through a file descriptor, never on the command line.
  if [ -n "${GPG_PASSPHRASE:-}" ]; then
    gpg --batch --yes --pinentry-mode loopback --passphrase-fd 3 \
      --local-user "$FINGERPRINT" --digest-algo SHA512 "$@" 3<<<"$GPG_PASSPHRASE"
  else
    gpg --batch --yes --local-user "$FINGERPRINT" --digest-algo SHA512 "$@"
  fi
}

sign --armor --detach-sign --output "dists/$SUITE/Release.gpg" "dists/$SUITE/Release"
sign --clearsign --output "dists/$SUITE/InRelease" "dists/$SUITE/Release"

gpg --batch --armor --export "$FINGERPRINT" > public.key

# Check the signatures against the exported public key only, as apt will.
verify_home="$(mktemp -d)"
trap 'rm -rf "$verify_home"' EXIT
gpg --homedir "$verify_home" --batch --quiet --import public.key
gpg --homedir "$verify_home" --batch --verify "dists/$SUITE/InRelease"
gpg --homedir "$verify_home" --batch --verify "dists/$SUITE/Release.gpg" "dists/$SUITE/Release"

echo "apt repository written to $OUT_DIR"
