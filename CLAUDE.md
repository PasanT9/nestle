# CLAUDE.md

**Nestle** is a native Android smart home dashboard, optimized for Samsung tablets, controlling Tuya smart plugs and a Xiaomi robot vacuum.

## Commands

Android, from `android/` (needs JDK 17 or 21, so set `JAVA_HOME=$(/usr/libexec/java_home -v 21)`):

- Test, lint, build: `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- Install on the tablet: `./gradlew :app:installDebug`
- Integration test (fake Tuya), from the repo root: `scripts/integration-test.sh`

Backend, from `backend/`:

- Test: `go vet ./... && go test -race ./...`
- Run: `set -a; source .env; set +a; go run .`

## Stack and boundaries

- Android app: Kotlin, Jetpack Compose, Material 3, MVVM.
- Phone: a plain web page in `backend/web/`, served by the backend; no build step or libraries.
- Backend: Go, the only component that talks to the Tuya Cloud API, and to the vacuum (miIO over the LAN).
- Priorities: simplicity, security, maintainability, and room for local device control later.
- Tuya credentials, request signing and the vacuum token stay in the backend: never in the app, the repository or logs.
- Keep Tuya cloud details out of UI and ViewModel code, so local control can be added later. `DeviceController` is the seam for that. The vacuum is the only LAN control so far; add none for plugs until asked.

## Skills

Load a skill only when the task matches it. This overrides the "1% chance" rule in `superpowers:using-superpowers`. Follow the skill rather than restating it here. If one isn't available in the session, say so and continue.

| Need | Skill or tool |
|---|---|
| Writing, reviewing or refactoring code | `andrej-karpathy-skills:karpathy-guidelines` |
| Ideas and design | `superpowers:brainstorming` |
| Multi-step plans | `superpowers:writing-plans`, `superpowers:executing-plans` |
| Features and bugfixes | `superpowers:test-driven-development` |
| Debugging | `superpowers:systematic-debugging` |
| Before claiming done | `superpowers:verification-before-completion` |
| UI/UX | `frontend-design:frontend-design` |
| External APIs, frameworks, dependencies | Context7, for the version in use |
| Review | `code-review`, `simplify`, `security-review` |

- `frontend-design` is written mainly for web work: use it for visual direction. Material 3, Compose and Android accessibility guidance govern the implementation.
- Context7: use official sources and skip lookups you don't need. If it isn't authenticated, use the official docs and say so.

## Working rules

- Make focused, incremental changes; prefer edits to rewrites. Don't touch unrelated code.
- No overengineering or speculative abstractions.
- Follow established project conventions.
- Never hardcode credentials.
- Ask only when a decision materially affects the implementation.
- Verify with relevant builds and tests, targeted ones first. Say what wasn't verified.
- Report changes, verification results and open issues briefly.

## Token use

Correctness, security and testing come before token savings.

- Search first, then read only the files and line ranges the change needs.
- Don't re-read unchanged files or repeat research.
- Exclude dependencies and build output from searches; limit command output.
- Skip formal plans for simple tasks.
- No subagents without my approval unless clearly necessary, including those started by skills. Execute plans inline.

## Approval and git

- Get my approval before major architecture changes, adding paid services or infrastructure, and destructive operations.
- `origin` is `git@github.com:PasanT9/nestle.git`, branch `main`. Commit or push only when I ask.

## Documentation

Create each file only when it has real content, and read it only when needed. Don't repeat what another one says.

| File | Holds |
|---|---|
| `docs/PROJECT_CONTEXT.md` | Product objectives and scope |
| `docs/DECISIONS.md` | Architecture and product decisions, with reasons |
| `docs/PROGRESS.md` | Active tasks and next steps; read when resuming work |

Update `docs/PROGRESS.md` after significant milestones and before suggesting `/compact` or `/clear`.
