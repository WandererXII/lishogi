#!/bin/sh
set -e

# The NAGISA V4 net is larger than GitHub's 100 MB per file limit, so it is
# not stored in the repository. Fetch it from the engine release into the
# vendor assets directory before building the UI.

cd "$(dirname "$0")/../.."

nagisa_dir=ui/@build/vendor/assets/yaneuraou.nagisa/eval

if [ -f "$nagisa_dir/nn.bin" ] && [ -f "$nagisa_dir/progress.bin" ] &&
    [ -f "$nagisa_dir/eval_options.txt" ]; then
    echo "- NAGISA V4 net already present"
else
    echo "- Fetching NAGISA V4 net..."
    mkdir -p "$nagisa_dir"
    tmp=$(mktemp -d "$nagisa_dir/.fetch.XXXXXXXXXX")
    trap 'rm -rf "$tmp"' 0
    trap 'exit 1' HUP INT TERM
    curl -fL -o "$tmp/nagisa.tar.gz" \
        https://github.com/keinoda/YaneuraOu/releases/download/nagisa-v4/NAGISA_V4-Linux-AVX2.tar.gz
    tar -xzf "$tmp/nagisa.tar.gz" -C "$tmp" NAGISA_V4-Linux-AVX2/eval
    extracted="$tmp/NAGISA_V4-Linux-AVX2/eval"
    for file in nn.bin progress.bin eval_options.txt; do
        if [ ! -s "$extracted/$file" ]; then
            echo "Missing NAGISA V4 eval file: $file" >&2
            exit 1
        fi
    done
    mv "$extracted/nn.bin" "$extracted/progress.bin" "$extracted/eval_options.txt" "$nagisa_dir"/
fi

echo "- Done!"
