#!/bin/sh
set -e

# The NAGISA V4 and p2shogi nets are larger than GitHub's 100 MB per file
# limit, so they are not stored in the repository. Fetch them from the engine
# releases into the vendor assets directory before building the UI.

cd "$(dirname "$0")/../.."

nagisa_dir=ui/@build/vendor/assets/yaneuraou.nagisa/eval
p2shogi_dir=ui/@build/vendor/assets/yaneuraou.p2nnue/eval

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

if [ -f "$p2shogi_dir/nn.bin" ] && [ -f "$p2shogi_dir/opn.bin" ] &&
    [ -f "$p2shogi_dir/kh.bin" ] && [ -f "$p2shogi_dir/kh.bin.json" ] &&
    [ -f "$p2shogi_dir/progress.bin" ]; then
    echo "- p2shogi net already present"
else
    echo "- Fetching p2shogi net..."
    mkdir -p "$p2shogi_dir"
    tmp=$(mktemp -d "$p2shogi_dir/.fetch.XXXXXXXXXX")
    trap 'rm -rf "$tmp"' 0
    trap 'exit 1' HUP INT TERM
    curl -fL -o "$tmp/p2shogi.zip" \
        https://github.com/pekoshi/p2shogi/releases/download/v9/p2shogi_v9_windows_avx2.zip
    unzip -q "$tmp/p2shogi.zip" 'p2shogi_v9/eval/*' -d "$tmp"
    extracted="$tmp/p2shogi_v9/eval"
    for file in nn.bin opn.bin kh.bin kh.bin.json progress.bin; do
        if [ ! -s "$extracted/$file" ]; then
            echo "Missing p2shogi eval file: $file" >&2
            exit 1
        fi
    done
    mv "$extracted/nn.bin" "$extracted/opn.bin" "$extracted/kh.bin" "$extracted/kh.bin.json" \
        "$extracted/progress.bin" "$p2shogi_dir"/
fi

echo "- Done!"
