#!/bin/sh
set -e

# The NAGISA V4 and p2shogi nets are larger than GitHub's 100 MB per file
# limit, so they are not stored in the repository. Fetch them from the engine
# releases into the vendor assets directory before building the UI.

cd "$(dirname "$0")/../.."

nagisa_dir=ui/@build/vendor/assets/yaneuraou.nagisa/eval
p2shogi_dir=ui/@build/vendor/assets/yaneuraou.p2nnue/eval

nagisa_sums='39dd05367e1b66c8a12d41aefb9ca81070dc643060bcb5cb3306043f118e7415  nn.bin
e7ed0eef88868335f9a46c58a121dccb5ad82a5eb1c8ee12de90365ab351e37d  progress.bin
020a3fe9cb050556206d290dac0b93be317a75388eb55cc845e72641bc403338  eval_options.txt'

p2shogi_sums='a83bf75edf0db2bea08ede4b92ac721b383e589caeffdfcf49652a43f067af79  nn.bin
e8ecccd6aa2d64f4347a1222fcc265ceac814565a3c1fcad9f2a028a627db732  opn.bin
4186aba33a1fe47849761fca5c369aa6bd63a4511e3fb7a6bee125e59a2c803f  kh.bin
2559e4af9dbd3c5230b2ea6a1ec0a99bd2f75e4f9c92192eb3a6a6afe5626579  kh.bin.json
e7ed0eef88868335f9a46c58a121dccb5ad82a5eb1c8ee12de90365ab351e37d  progress.bin'

# verify <dir> <sums>
verify() {
    (cd "$1" && printf '%s\n' "$2" | sha256sum -c -)
}

if verify "$nagisa_dir" "$nagisa_sums" >/dev/null 2>&1; then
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
    if ! verify "$extracted" "$nagisa_sums"; then
        echo "NAGISA V4 net does not match the expected checksums, not installing it" >&2
        exit 1
    fi
    mv "$extracted/nn.bin" "$extracted/progress.bin" "$extracted/eval_options.txt" "$nagisa_dir"/
    rm -rf "$tmp"
fi

if verify "$p2shogi_dir" "$p2shogi_sums" >/dev/null 2>&1; then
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
    if ! verify "$extracted" "$p2shogi_sums"; then
        echo "p2shogi net does not match the expected checksums, not installing it" >&2
        exit 1
    fi
    mv "$extracted/nn.bin" "$extracted/opn.bin" "$extracted/kh.bin" "$extracted/kh.bin.json" \
        "$extracted/progress.bin" "$p2shogi_dir"/
fi

echo "- Done!"
