/// <reference types="emscripten" />
import { YaneuraOuModule } from "./yaneuraou.module";

declare const Nagisa: EmscriptenModuleFactory<YaneuraOuModule>;
export = Nagisa;
