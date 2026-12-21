# Lishogi

## Server (Scala)

- Compile and test: `./lila.sh "compile;test"`
- One module: `./lila.sh "study/test"`
- Format: `pnpm server:format:fix`

## UI (TypeScript, SCSS)

- Build: `pnpm ui:build` (or `pnpm ui:build:watch`)
- Check: `pnpm ui:type-check && pnpm ui:lint && pnpm ui:format`
- Fix: `pnpm ui:lint:fix && pnpm ui:format:fix`

## Generated files

- New translation keys: edit `translation/source/`, then `pnpm server:i18n`
- Module dependencies in `build.sbt`: don't edit by hand, run `pnpm server:modules`

## Layout

- `app/`: controllers and views (Scalatags)
- `modules/`: server logic, tests in `modules/*/src/test`
- `conf/`: routes and config
- `ui/`: one package per frontend area, build scripts in `ui/@build`
- `translation/source/`: translation strings
