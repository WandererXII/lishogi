/// <reference types="emscripten" />
import { YaneuraOuModule } from "./yaneuraou.module";

declare const P2Shogi: EmscriptenModuleFactory<YaneuraOuModule>;
export = P2Shogi;
