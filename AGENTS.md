# Rules for AI agents

These rules apply to every AI tool working on this repository, on top of [CONTRIBUTING.md](CONTRIBUTING.md).

## Never

- Commit Mojang files: jars, assets or decompiled source.
- Write comments outside a file header.
- Add AI attribution to commits or pull requests: no `Co-Authored-By`, no "Generated with".
- Put real names, personal email addresses, tokens or local paths in files or commits.
- Weaken a test, a parity check, a hook or `.claude/verify.sh` to make it pass.
- Push to `main`, force-push, publish a release or change the license unless a maintainer asks.
- Remove or bypass the Minecraft account check in release builds.

## Always

- Read the original behavior before porting it. Never guess it.
- Keep Java's order of floating-point operations and its integer overflow.
- Extend `port/parity/parity.blood` and `port/tools/Oracle.java` together, in the same order.
- Break the new code once on purpose to confirm that parity catches it.
- Run `./.claude/verify.sh` before calling a task done, and report failures and skipped checks.
- Follow Conventional Commits, one topic per commit.
- Do only what was asked, and list other ideas separately.

## Contributors using AI

You are responsible for what you submit: read it, understand it and test it. Pull requests that nobody has reviewed are closed.
