# Contributing

## Rules

- **No comments in code.** Only a header at the top of the file, to explain the file. `port/tools/check_comments.py` enforces it.
- **No obvious explanations**, in headers, docs or pull requests.
- **No Mojang files**: no jars, assets or decompiled source.
- **Bit-exact results.** Every ported behavior gets matching lines in `port/parity/parity.blood` and `port/tools/Oracle.java`.

> [!CAUTION]
> Java integers wrap, Blood integers trap: use `@overflow(wrap)` where Java relies on it. Use `minecraft.mth.log` instead of `x.ln()`.

## License

Contributions are licensed under the [GNU AGPL, version 3 or later](LICENSE). Code taken from another project must be compatible with it and keep its copyright notice.

## AI

AI tools are allowed under the rules in [AGENTS.md](AGENTS.md).

## Commits

Commits follow [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), in English:

```
type(scope): description
```

| Type | Use |
|---|---|
| `feat` | New ported behavior or feature |
| `fix` | Bug or parity fix |
| `perf` | Performance |
| `refactor` | No behavior change |
| `test` | Tests and parity checks |
| `docs` | Documentation |
| `style` | Formatting |
| `build`, `ci`, `chore` | Tooling and maintenance |
| `revert` | Reverted commit |

Examples: `feat(levelgen): port density functions`, `fix(random)!: change the seed type`. `!` marks a breaking change.

> [!IMPORTANT]
> Enable the hook once per clone:
> ```sh
> git config core.hooksPath .githooks
> ```

## Before a pull request

```sh
./.claude/verify.sh
```

It must pass without skipping parity.
