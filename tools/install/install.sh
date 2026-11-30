#!/bin/sh
# Installs the self-contained Refio CLI (it ships its own Java runtime) for the current user.
#
#   curl -fsSL https://raw.githubusercontent.com/shadoq/refio/main/tools/install/install.sh | sh
#
# Environment:
#   REFIO_VERSION      release to install, e.g. 0.0.2.3 (default: the latest release)
#   REFIO_INSTALL_DIR  where the app goes (default: ~/.local/share/refio)
#   REFIO_BIN_DIR      where the `refio` link goes (default: ~/.local/bin)
#   REFIO_ARCHIVE      install from this local archive instead of downloading (checked against REFIO_ARCHIVE.sha256 when present)
set -eu

REPO="shadoq/refio"
INSTALL_DIR="${REFIO_INSTALL_DIR:-$HOME/.local/share/refio}"
BIN_DIR="${REFIO_BIN_DIR:-$HOME/.local/bin}"

fail() {
    echo "refio install: $*" >&2
    exit 1
}

case "$(uname -s)" in
    Darwin) os=macos ;;
    Linux) os=linux ;;
    *) fail "unsupported system $(uname -s); on Windows use install.ps1" ;;
esac
case "$(uname -m)" in
    arm64 | aarch64) arch=arm64 ;;
    x86_64 | amd64) arch=x64 ;;
    *) fail "unsupported CPU $(uname -m)" ;;
esac

sha256_of() {
    if command -v sha256sum > /dev/null 2>&1; then
        sha256sum "$1" | cut -d' ' -f1
    elif command -v shasum > /dev/null 2>&1; then
        shasum -a 256 "$1" | cut -d' ' -f1
    else
        fail "need sha256sum or shasum to check the download"
    fi
}

download() {
    if command -v curl > /dev/null 2>&1; then
        curl -fsSL -o "$2" "$1"
    elif command -v wget > /dev/null 2>&1; then
        wget -q -O "$2" "$1"
    else
        fail "need curl or wget to download Refio"
    fi
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT INT TERM

if [ -n "${REFIO_ARCHIVE:-}" ]; then
    [ -f "$REFIO_ARCHIVE" ] || fail "archive not found: $REFIO_ARCHIVE"
    archive="$REFIO_ARCHIVE"
    checksum_file="$REFIO_ARCHIVE.sha256"
else
    version="${REFIO_VERSION:-}"
    if [ -z "$version" ]; then
        latest="$work/latest.json"
        download "https://api.github.com/repos/$REPO/releases/latest" "$latest"
        version=$(sed -n 's/.*"tag_name": *"v\{0,1\}\([^"]*\)".*/\1/p' "$latest" | head -n 1)
        [ -n "$version" ] || fail "could not find the latest release of $REPO"
    fi
    name="refio-$version-$os-$arch.tar.gz"
    base="https://github.com/$REPO/releases/download/v$version"
    echo "Downloading $name"
    archive="$work/$name"
    checksum_file="$archive.sha256"
    download "$base/$name" "$archive" || fail "no build for $os-$arch in release v$version"
    download "$base/$name.sha256" "$checksum_file" || fail "release v$version has no checksum for $name"
fi

if [ -f "$checksum_file" ]; then
    expected=$(cut -d' ' -f1 < "$checksum_file")
    actual=$(sha256_of "$archive")
    [ "$expected" = "$actual" ] || fail "checksum mismatch for $(basename "$archive"): expected $expected, got $actual"
elif [ -z "${REFIO_ARCHIVE:-}" ]; then
    fail "missing checksum file"
else
    echo "No $checksum_file next to the archive, installing without a checksum check"
fi

mkdir -p "$work/unpacked"
tar -xzf "$archive" -C "$work/unpacked"
app=$(find "$work/unpacked" -mindepth 1 -maxdepth 1 -type d -name 'refio-*' | head -n 1)
[ -n "$app" ] && [ -x "$app/bin/refio" ] || fail "the archive does not contain refio-*/bin/refio"

# Replace the previous install as a whole so no stale jars stay behind.
mkdir -p "$(dirname "$INSTALL_DIR")"
rm -rf "$INSTALL_DIR.new"
mv "$app" "$INSTALL_DIR.new"
rm -rf "$INSTALL_DIR"
mv "$INSTALL_DIR.new" "$INSTALL_DIR"

mkdir -p "$BIN_DIR"
ln -sf "$INSTALL_DIR/bin/refio" "$BIN_DIR/refio"

echo "Refio installed in $INSTALL_DIR"
echo "Command: $BIN_DIR/refio"
case ":$PATH:" in
    *":$BIN_DIR:"*) ;;
    *) echo "Add $BIN_DIR to your PATH, for example: echo 'export PATH=\"$BIN_DIR:\$PATH\"' >> ~/.profile" ;;
esac
