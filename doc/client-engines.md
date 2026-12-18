# Client-side shogi engines

The browser analysis engine is [YaneuraOu](https://github.com/yaneurao/YaneuraOu) (GPLv3),
built to WebAssembly and shipped under `ui/@build/vendor/assets/`.

## Builds

Both builds come from upstream `yaneurao/YaneuraOu` at commit
`a76b9f2` ("Remove triple extensions (#365)", `ENGINE_VERSION 10.00beta`), with the changes in
<https://github.com/NanasakiMikan/YaneuraOu/tree/6dcb5edc84e5eac7e16643a0092bd5ba151dd4bd>
on top: the `progress.bin` fix, the two wasm packages, and `-O3` instead of `-O2` for `em++`
(the upstream branch uses `-O2` because `-Ofast` is unsupported; plain `-O3` is supported and
gives about 24% more nodes per second with identical search output). Build with
`emscripten/emsdk:3.1.43`:

```sh
# inside a clone of the branch above
python3 tools/build/nnue_arch_gen.py SFNN_ka2_2048_8_64_progress8   # micro only; gitignored
node tools/build/wasm_docker_build.js k-p
node tools/build/wasm_docker_build.js k-p-micro
```

The evaluation function is not embedded; it is loaded from `EvalDir` at runtime, so each
architecture is a separate binary.

| Vendored directory    | YaneuraOu edition                               | Net                          |
| --------------------- | ----------------------------------------------- | ---------------------------- |
| `yaneuraou.k-p`       | `YANEURAOU_ENGINE_SFNN_ka2_4096_8_64_progress8` | TsuyouraOu 11 mini (7.7 MB)  |
| `yaneuraou.k-p-micro` | `YANEURAOU_ENGINE_SFNN_ka2_2048_8_64_progress8` | TsuyouraOu 11 micro (3.9 MB) |

Both builds pass `ENGINE_OPTIONS="FV_SCALE=24"`, the scale recommended by the net author, so
the scale is fixed per build rather than set by the client.

The branch above contains three changes: `source/nnue/network.cpp` builds the `progress.bin` path
with `CommandLine::get_binary_directory()`, which does not resolve on Emscripten's virtual
filesystem, so the file could never be found; under `__EMSCRIPTEN__` the path is taken as a
virtual-FS path, matching how the net file itself is already handled. `tools/build/wasm_build.js`
adds the two packages and their `FV_SCALE` / external-eval settings. `source/Makefile` builds
`em++` with `-O3`.

## Evaluation files

Both nets are by the YaneuraOu project and are distributed under the MIT license:
<https://yaneuraou.yaneu.com/2026/10/14/tsuyou-11-mini-micro-released-under-mit-license/>

| File                                    | SHA-256 (first 32 hex digits)      |
| --------------------------------------- | ---------------------------------- |
| `yaneuraou.k-p/eval/nn.bin`             | `45323c65135da65d6c2c364eea93a5af` |
| `yaneuraou.k-p/eval/progress.bin`       | `a2d18f0564639c945b5d6469e9b437cd` |
| `yaneuraou.k-p-micro/eval/nn.bin`       | `7f9545dbf73b87acf312146daabf59c4` |
| `yaneuraou.k-p-micro/eval/progress.bin` | `a2d18f0564639c945b5d6469e9b437cd` |

They are staged into the engine's virtual filesystem at `/eval/` before it boots, and are
cached in IndexedDB alongside the wasm binary.

## NAGISA V4

NAGISA V4 is the strongest free engine at the time of writing, and it is offered as a
third net (p2shogi v9 is the fourth, see below). It needs about 1 GiB of wasm memory
with one search thread and roughly
170 MiB per additional thread. The thread count is capped at one.

The picker offers every net on every device. Where `navigator.deviceMemory` is
available the shared wasm memory cap scales with the reported RAM (2 GiB at 4 GB,
1 GiB at 2 GB, 512 MiB at 1 GB, 256 MiB below that), so a 4 GB device can load NAGISA; on browsers
without that API the per platform caps stay (2 GiB desktop, 512 MiB Android and iPad,
256 MiB iOS). If the engine still cannot allocate its memory or aborts, the analysis
panel turns itself off and says the engine failed to start, and the user can pick a
smaller net.

| Vendored directory | Edition                                                | Net                              |
| ------------------ | ------------------------------------------------------ | -------------------------------- |
| `yaneuraou.nagisa` | `YANEURAOU_ENGINE_SFNN_halfkahm2_2304_15_64_progress8` | 172 MiB, reads `eval_options.txt` |

It is built from the author's 9.80 tree (`keinoda/YaneuraOu`, branch `nagisa-wasm`),
because the upstream architecture generator does not reproduce the progress-bucket
layout of this net. The build passes `HASH_KEY_BITS=128`, `TT_CLUSTER_SIZE=4`,
`USE_LAZY_EVALUATE`, `USE_FINNY_TABLES` and `USE_FINNY_RESET`, and the net's
recommended scale comes from the `eval_options.txt` staged next to it.

The build was checked against its native counterpart: same `bestmove`, score and PV on
`position startpos moves 7g7f 3c3d 2g2f` at depth 12, at about half the native nodes
per second.

### Provisioning

The net does not fit in git: `nn.bin` is 172 MiB, over GitHub's 100 MB per file limit.
`eval/` under `yaneuraou.nagisa` is gitignored. Run `sh bin/scripts/fetch-nnue-nets.sh`
to fetch it from the engine release before building the UI. The UI build succeeds
without the net but does not fetch it, so NAGISA cannot start in the resulting bundle.

| File                                     | Size      | SHA-256 (first 32 hex digits)      |
| ---------------------------------------- | --------- | ---------------------------------- |
| `yaneuraou.nagisa/eval/nn.bin`           | 180556853 | `39dd05367e1b66c8a12d41aefb9ca810` |
| `yaneuraou.nagisa/eval/progress.bin`     | 1003104   | `e7ed0eef88868335f9a46c58a121dccb` |
| `yaneuraou.nagisa/eval/eval_options.txt` | 47        | `020a3fe9cb050556206d290dac0b93be` |

Licensing differs from the MIT TsuyouraOu nets: NAGISA V4's data is published under the
author's own terms.

## p2shogi v9

p2shogi v9 is the other heavy net, from pekoshi's YaneuraOu fork. It needs about 1.25 GiB
of wasm memory with one search thread, so its thread count is capped at one as well. It is
faster per node than NAGISA V4 but was about 44 Elo weaker over 300 games from the balanced
position set; it is offered so that users can pick whichever engine they prefer.

| Vendored directory | Edition                   | Net                                        |
| ------------------ | ------------------------- | ------------------------------------------ |
| `yaneuraou.p2nnue` | `YANEURAOU_ENGINE_P2NNUE` | 250 MiB, `nn.bin` + `opn.bin` + K\|H files |

It is built from the p2shogi wasm branch (base YaneuraOu 9.40) with the P2NNUE defines from
`tools/build/wasm_build.js`. The 16-bit fc0 path (`P2_FT_OUT16=5`) has to stay enabled: the
u8 fallback evaluates differently from the released binary.

The build was checked against the native `p2shogi_v9.exe`: same `bestmove`, score and PV on
`position startpos moves 7g7f 3c3d 2g2f` at depth 12, at about 63% of the native nodes per
second.

### Provisioning

The nets are 250 MiB in total (`nn.bin` 158 MiB, `opn.bin` 92 MiB), so `eval/` under
`yaneuraou.p2nnue` is gitignored and fetched by `sh bin/scripts/fetch-nnue-nets.sh` from the
p2shogi v9 release, next to the NAGISA files.

| File                                    | Size      | SHA-256 (first 32 hex digits)      |
| --------------------------------------- | --------- | ---------------------------------- |
| `yaneuraou.p2nnue/eval/nn.bin`          | 158137927 | `a83bf75edf0db2bea08ede4b92ac721b` |
| `yaneuraou.p2nnue/eval/opn.bin`         | 92115232  | `e8ecccd6aa2d64f4347a1222fcc265ce` |
| `yaneuraou.p2nnue/eval/kh.bin`          | 36352     | `4186aba33a1fe47849761fca5c369aa6` |
| `yaneuraou.p2nnue/eval/kh.bin.json`     | 530       | `2559e4af9dbd3c5230b2ea6a1ec0a99b` |
| `yaneuraou.p2nnue/eval/progress.bin`    | 1003104   | `e7ed0eef88868335f9a46c58a121dccb` |

The engine is GPLv3 and its nets are distributed with the release.
