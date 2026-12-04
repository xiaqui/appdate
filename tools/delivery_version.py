"""Read the existing static release version from the reviewed product commit."""
import os
from pathlib import Path
import re
import subprocess
import sys


def parse_version(text):
    codes = re.findall(r"^\s*versionCode\s*=\s*([0-9]+)\s*$", text, re.MULTILINE)
    names = re.findall(r'^\s*versionName\s*=\s*"([^"\\\r\n]+)"\s*$', text, re.MULTILINE)
    if len(codes) != 1 or len(names) != 1:
        raise ValueError("Expected one static versionCode and versionName")
    code, name = int(codes[0]), names[0]
    if not 1 <= code <= 2_147_483_647 or not re.fullmatch(r"[0-9][A-Za-z0-9]*(?:[._+-][A-Za-z0-9]+)*", name):
        raise ValueError("Unsafe configured release version")
    return code, name


def configured_version(source):
    if not re.fullmatch(r"[0-9a-f]{40}", source):
        raise ValueError("Expected full reviewed source SHA")
    text = subprocess.check_output(["git", "show", f"{source}:app/build.gradle.kts"], text=True)
    return parse_version(text)


if __name__ == "__main__":
    code, name = configured_version(sys.argv[1])
    values = f"version_code={code}\nversion_name={name}\n"
    if os.environ.get("GITHUB_OUTPUT"):
        with Path(os.environ["GITHUB_OUTPUT"]).open("a") as output:
            output.write(values)
    print(values, end="")
