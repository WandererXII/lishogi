# Client-side shogi engines

The browser analysis engine is [YaneuraOu](https://github.com/yaneurao/YaneuraOu) (GPLv3),
built to WebAssembly and shipped under `ui/@build/vendor/assets/`.

## Builds

Both builds come from upstream `yaneurao/YaneuraOu` at commit
`a76b9f2` ("Remove triple extensions (#365)", `ENGINE_VERSION 10.00beta`), built with
`emscripten/emsdk:3.1.43` via `tools/build/wasm_docker_build.js`. The evaluation function is
not embedded; it is loaded from `EvalDir` at runtime, so each architecture is a separate binary.

| Vendored directory    | YaneuraOu edition                               | Net                          |
| --------------------- | ----------------------------------------------- | ---------------------------- |
| `yaneuraou.k-p`       | `YANEURAOU_ENGINE_SFNN_ka2_4096_8_64_progress8` | TsuyouraOu 11 mini (7.7 MB)  |
| `yaneuraou.k-p-micro` | `YANEURAOU_ENGINE_SFNN_ka2_2048_8_64_progress8` | TsuyouraOu 11 micro (3.9 MB) |

Both builds pass `ENGINE_OPTIONS="FV_SCALE=24"`, the scale recommended by the net author, so
the scale is fixed per build rather than set by the client.

One local patch on top of the upstream revision is required: `source/nnue/network.cpp` builds
the `progress.bin` path with `CommandLine::get_binary_directory()`, which does not resolve on
Emscripten's virtual filesystem, so the file cannot be found. Under `__EMSCRIPTEN__` the path is
taken as a virtual-FS path, matching how the net file itself is already handled.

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
