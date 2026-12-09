# Contributing to Calotype

Thanks for helping. Read [CLAUDE.md](CLAUDE.md) first: its golden rules apply to people as well as agents.

## Licence of contributions
- `core/` is Apache-2.0. Contributions there are accepted under the same licence (Apache-2.0 §5).
- Everything else is proprietary. Outside contributions to `android/`, `models/` and `tools/` need written agreement with CodeAIForge first.

## Commits
We use [Conventional Commits](https://www.conventionalcommits.org/):

```
type(scope): imperative, lowercase subject, no period

- what changed and why, one bullet per point, wrapped at 72 columns
```

Types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `ci`, `chore`.
Scopes are a crate (`calotype-align`), an FSD slice (`capture-photo`), or an area (`adr`, `ci`, `docs`, `build-logic`).
Sign off every commit (`git commit -s`). Work done with an AI assistant adds the trailers `AI-Assisted: true` and `AI-Tool: <tool>`.

## Architecture Decision Records
- A new architectural choice (library, data format, boundary, process) needs an ADR in `docs/adr/`.
- Copy `docs/adr/0000-template.md`, take the next free number, start with `Status: proposed`.
- An ADR is never edited to change its decision; a new ADR supersedes it and the old one's status says so.

## Feature-Sliced Design rules (Android)
Full guide: [docs/architecture/fsd-guide.md](docs/architecture/fsd-guide.md). In short:
1. Imports go downward only: `app → pages → widgets → features → entities → shared`.
2. Slices on the same layer never depend on each other.
3. Other slices are imported only through their `…api` package. Everything else is `internal`.
4. `shared` holds no business words (`Photo`, `Burst`, `Lens` …).
5. Pixels never enter Compose.
6. Every page has an accessibility test.

`./gradlew konsistTest` checks these rules and CI fails on a violation.

## Before opening a pull request
```bash
cd core && cargo fmt --all && cargo clippy --all-targets -- -D warnings && cargo test --workspace
cd android && ./gradlew ktlintCheck detekt konsistTest testDebugUnitTest :app:assembleDebug
```
- Every new source file starts with its SPDX header (Rust `Apache-2.0`, Kotlin `LicenseRef-CodeAIForge-Proprietary`).
- Image-quality changes include before/after metrics from `calotype compare` and updated goldens when intended.
- Performance budgets in [docs/performance-budgets.md](docs/performance-budgets.md) must not regress.
