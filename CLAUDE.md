# CLAUDE.md

Project: `penny-map`. No code, stack or product scope is recorded yet. Don't assume them. Add build, test and run commands here once they exist.

## Working principles

- Prefer simple, maintainable, focused solutions. No premature optimization or speculative abstractions.
- Challenge assumptions and suggest better alternatives.
- No unrelated changes.
- Correctness, security and maintainability come before token savings.
- Ask for clarification only when necessary.
- Keep responses concise and actionable.

## Skills and tools

Use relevant skills and tools proactively, including other installed capabilities where they clearly help, and follow their instructions. Load a skill only when the task matches it, never all at session start. This overrides the "1% chance" rule in `superpowers:using-superpowers`.

| Need | Use |
|---|---|
| Simplicity, focused changes | `andrej-karpathy-skills:karpathy-guidelines` |
| Ideas, design | `superpowers:brainstorming` |
| Plans | `superpowers:writing-plans`, `superpowers:executing-plans` |
| Features, bugfixes | `superpowers:test-driven-development` |
| Debugging | `superpowers:systematic-debugging` |
| Before claiming done | `superpowers:verification-before-completion` |
| UI work | `frontend-design:frontend-design`; interfaces must also be accessible |
| Library and API docs | Context7, for the version in use |
| Review | `code-review`, `simplify`, `security-review` |

Installed on 2026-12-24, with notes:

- **Context7:** signed in.
- **Playwright MCP:** use for browser testing and UI checks. If its tools aren't loaded, try the `run` or `claude-in-chrome` skill; otherwise say the UI is unverified.
- **Trail of Bits:** `differential-review:differential-review` (changes), `insecure-defaults:audit` (config, secrets), `supply-chain-risk-auditor:supply-chain-risk-auditor` (dependencies), `static-analysis:semgrep` and `static-analysis:codeql`. Semgrep and CodeQL CLIs aren't installed, so say when a scan didn't run.

Overrides to skill defaults:

- No parallel or sub-agents without my approval, unless clearly necessary. This covers `superpowers:subagent-driven-development`, `superpowers:dispatching-parallel-agents` and any other skill that spawns agents. Execute plans inline. Using the `web-fetch` agent to read a page is fine.
- Repository: `origin` is `git@github.com:PasanT9/penny-map.git`, branch `main`. Commit or push only when I ask. Until there is a base commit to diff against, review files directly and say no diff-based review was run.

## Token and context use

- Search first (`rg`, filename search), then read only the relevant line ranges.
- Don't re-read unchanged files or repeat research.
- Limit command output. Don't dump logs, API responses, dependency trees or generated files.
- Exclude dependencies, build output and generated directories from broad searches.
- Avoid unnecessary tool calls.
- Treat existing project docs as the source of truth.
- Use lower reasoning effort for straightforward tasks. Reserve deeper reasoning for architecture, security and complex implementation.

## Session management

- Commands: `/context` (context use), `/usage` (subscription limits), `/compact` (compress history), `/clear` (fresh context between unrelated tasks or major phases), `/statusline` (status display).
- A status line showing context and 5-hour/7-day limits is already set up in user settings.
- I run slash commands myself. Recommend them; never claim to have run one.
- Tell me when context use becomes significant.
- Before recommending `/compact` or `/clear`, record decisions, progress and open tasks in `docs/`.
- Never clear the session or discard important context without my approval.

## Project documentation

| File | Holds |
|---|---|
| `CLAUDE.md` | Permanent instructions |
| `docs/PROJECT_CONTEXT.md` | Product objectives and current scope |
| `docs/PROGRESS.md` | Active tasks, completed work, next steps |
| `docs/DECISIONS.md` | Important technical and product decisions |

- Create each file when it first has real content.
- Read `docs/PROGRESS.md` when resuming work; read the others as needed.
- Update after significant milestones so a fresh session can resume without the previous conversation.
- Keep them concise and current: no transcripts, no duplication. Specs and plans that skills write should be linked, not copied.

## Research

- Prefer authoritative, primary sources. Verify current information instead of assuming.
- Record source URLs and research dates.
- Label facts, hypotheses and recommendations separately.
- No fabricated statistics or unsupported market claims.
- Don't modify application code during research-only tasks.

## Development and verification

Once implementation is approved:

- Follow the planning and TDD skills above, in small verifiable increments.
- Run targeted tests before full suites.
- Verify before declaring completion.
- Apply security checks relevant to the change.
- Document important limitations and unresolved issues.

## Approval boundaries

Get my explicit approval before:

- Moving from market research to implementation.
- Major architectural changes.
- Adding paid services or unnecessary infrastructure.
- Destructive operations.
