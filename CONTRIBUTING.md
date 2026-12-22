# Contributing

## Rules

- **No comments in code.** Only a header at the top of the file, to explain the file. `port/tools/check_comments.py` enforces it.
- **No obvious explanations**, in headers, docs or pull requests.
- **No Mojang files**: no jars, assets or decompiled source.
- **Bit-exact results.** Every ported behavior gets matching lines in `port/parity/parity.blood` and `port/tools/Oracle.java`.

> [!CAUTION]
> Java integers wrap, Blood integers trap: use `@overflow(wrap)` where Java relies on it. Use `minecraft.mth.log` instead of `x.ln()`.

## Before a pull request

```sh
./.claude/verify.sh
```

It must pass without skipping parity.
