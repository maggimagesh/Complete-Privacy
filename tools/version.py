#!/usr/bin/env python3
"""Works out the version for this CI run, as major.minor.patch.

  - Every push raises the patch number:            1.0.10 -> 1.0.11
  - [minor] in a commit's first line raises the middle: 1.0.11 -> 1.1.0
  - [major] in a commit's first line raises the first:  1.1.0  -> 2.0.0
    The tag must stand alone, with a space or the line's edge on each side,
    so a message that only talks about tags ("[minor]/[major]") doesn't count.
  - The Run workflow button can pick the same three (input "bump").

The starting point is the highest vX.Y.Z tag already released. The Android
versionCode is built from the version (major*1,000,000 + minor*1,000 + patch)
so it always goes up and an update never looks like a downgrade.

Usage:
  python3 tools/version.py             writes VERSION_NAME and VERSION_CODE lines
  python3 tools/version.py --self-test
"""
import os
import re
import subprocess
import sys

TAG = re.compile(r"refs/tags/v(\d+)\.(\d+)\.(\d+)$")
MAX_PART = 999


def latest(tag_refs):
    found = [tuple(map(int, m.groups())) for ref in tag_refs if (m := TAG.search(ref.strip()))]
    return max(found, default=None)


def has_tag(subjects, tag):
    pattern = re.compile(r"(?:^|\s)\[" + tag + r"\](?:\s|$)", re.IGNORECASE)
    return any(pattern.search(s) for s in subjects)


def bump_kind(subjects, requested=""):
    """subjects: the first line of each new commit."""
    requested = (requested or "").strip().lower()
    if requested == "major" or has_tag(subjects, "major"):
        return "major"
    if requested == "minor" or has_tag(subjects, "minor"):
        return "minor"
    return "patch"


def next_version(last, kind):
    if last is None:
        return (1, 0, 0)
    major, minor, patch = last
    if kind == "major":
        return (major + 1, 0, 0)
    if kind == "minor":
        return (major, minor + 1, 0)
    return (major, minor, patch + 1)


def version_code(v):
    major, minor, patch = v
    if minor > MAX_PART or patch > MAX_PART:
        raise SystemExit(f"Version {major}.{minor}.{patch} is too high for the versionCode: "
                         "add [minor] or [major] to the next commit message.")
    return major * 1_000_000 + minor * 1_000 + patch


def git(*args):
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def self_test():
    tags = ["a\trefs/tags/v1.0.6", "b\trefs/tags/v1.0.10", "c\trefs/tags/v1.0.10^{}", "d\trefs/tags/v1.0.x"]
    assert latest(tags) == (1, 0, 10), "10 is higher than 6 (not text order)"
    assert latest([]) is None
    assert next_version((1, 0, 10), bump_kind(["Fix snooze"])) == (1, 0, 11)
    assert next_version((1, 0, 11), bump_kind(["New screen [minor]"])) == (1, 1, 0)
    assert next_version((1, 1, 3), bump_kind(["Redesign [MAJOR]", "[minor] too"])) == (2, 0, 0)
    assert next_version((1, 1, 3), bump_kind(["Fix"], "minor")) == (1, 2, 0)
    assert bump_kind(["Version numbers: patch on every push, [minor]/[major] in a commit message"]) == "patch", \
        "a message that only talks about the tags is a patch"
    assert bump_kind(["Explain tags like `[major]` in the README"]) == "patch"
    assert bump_kind(["[minor] Add a dark theme"]) == "minor"
    assert bump_kind(["Add a dark theme [minor]"]) == "minor"
    assert next_version(None, "patch") == (1, 0, 0)
    codes = [version_code(v) for v in [(1, 0, 10), (1, 0, 11), (1, 1, 0), (1, 999, 999), (2, 0, 0)]]
    assert codes == sorted(codes) and len(set(codes)) == len(codes), "versionCode always goes up"
    assert version_code((1, 0, 11)) > 10, "higher than the old run-number codes (1.0.10 was code 10)"
    try:
        version_code((1, 0, 1000))
        raise AssertionError("patch over 999 must stop the build")
    except SystemExit:
        pass
    print("version self-test passed")


def main():
    tags = [line.split("\t", 1)[-1] for line in git("ls-remote", "--tags", "origin", "v*").splitlines() if line]
    last = latest(tags)
    messages = []
    if last is not None:
        base = "v%d.%d.%d" % last
        try:
            git("fetch", "--quiet", "--no-tags", "origin", f"refs/tags/{base}:refs/tags/{base}")
            messages = git("log", "--format=%s", f"{base}..HEAD").splitlines()
        except subprocess.CalledProcessError:
            messages = git("log", "-1", "--format=%s").splitlines()
    else:
        messages = git("log", "-1", "--format=%s").splitlines()
    kind = bump_kind(messages, os.environ.get("BUMP", ""))
    v = next_version(last, kind)
    print(f"VERSION_NAME={v[0]}.{v[1]}.{v[2]}")
    print(f"VERSION_CODE={version_code(v)}")
    print(f"Raised the {kind} number from {'none' if last is None else '%d.%d.%d' % last}.", file=sys.stderr)


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        self_test()
    else:
        main()
