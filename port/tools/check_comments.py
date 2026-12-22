# Rejects comments outside the header of a source file.
# The header is the run of comment lines at the very top, after any shebang.
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SLASH = {".blood", ".java"}
HASH = {".sh", ".py"}
STRINGS = re.compile(r'"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'')


def violations(path):
    slash = path.suffix in SLASH
    comment = re.compile(r"//|/\*" if slash else r"(?:^|\s)#")
    header = True
    for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if header and line.startswith("//" if slash else "#"):
            continue
        header = False
        if comment.search(STRINGS.sub("''", line)):
            yield number, line.strip()


def main():
    listed = subprocess.run(
        ["git", "ls-files", "-co", "--exclude-standard", "-z"],
        cwd=ROOT, capture_output=True, text=True, check=True,
    ).stdout.split("\0")
    files = [ROOT / name for name in listed if Path(name).suffix in SLASH | HASH or name.startswith(".githooks/")]
    found = 0
    for path in filter(Path.is_file, files):
        for number, line in violations(path):
            print(f"{path.relative_to(ROOT)}:{number}: comment outside the header: {line}")
            found += 1
    if found:
        sys.exit(1)
    print(f"ok: {len(files)} files, no comments outside headers")


main()
