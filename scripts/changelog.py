#!/usr/bin/env python3
"""Changelog fragments: one file per change, folded into a changelog at release time.

Issue #175, ADR 0005. Parallel pull requests used to append to the top of
``## [Unreleased]`` in ``CHANGELOG.md``; every merge put the other open pull
requests into conflict. A pull request now adds a fragment, ``<issue>-<slug>.md``::

    ---
    section: Added
    ---

    - What changed and why it matters, one bullet or several (#175).

and never edits ``[Unreleased]`` by hand.

The repository has one release line, ``v*`` (ADR-0003, amendment of 2026-12-27; #436): a tag publishes the
services, the contract bundles and the client wheels at one version, and its notes are one section of
``CHANGELOG.md``. Fragments wait in two folders, ``docs/changelog/unreleased/`` and, from the ended ``service-v*``
line (ADR 0004, superseded), ``docs/changelog/unreleased-service/``; ``collect`` folds both into that one section.
``service/CHANGELOG.md`` keeps the released ``service-v*`` history and is not written any more.

Commands:

``check``
    Validate every fragment of both folders: its name, its ``section`` and its body. Run by
    ``make lint``.
``guard [--base REF]``
    Fail if ``CHANGELOG.md``'s ``[Unreleased]`` subsections differ from the merge-base with REF
    (default ``origin/main``, then ``main``), unless they are exactly what ``collect`` writes for the
    fragments this change deletes (from either folder), or a release section is cut. Run by ``make lint``.
``preview``
    Print ``[Unreleased]`` as ``collect`` would write it; writes nothing.
``collect [--version X.Y.Z[-pre]] [--date YYYY-MM-DD]``
    Fold the fragments of both folders into ``CHANGELOG.md``'s ``[Unreleased]`` and delete them. With
    ``--version`` it cuts ``## [X.Y.Z[-pre]] - DATE`` (for example ``13.0.0-rc.1``, for the tag
    ``v13.0.0-rc.1``). Run in the release pull request of each tag, never on another branch.
``release-check --version X.Y.Z[-pre]``
    Fail if a fragment is still pending in either folder or ``CHANGELOG.md`` has no section for the
    version. Run by ``service-release.yml`` on a ``v*`` tag push before it builds (#314); a rehearsal only
    warns.

The released history is never rewritten: ``collect`` only touches ``[Unreleased]``.
"""

from __future__ import annotations

import argparse
import datetime
import os
import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent


# Where fragments wait: new ones in the first folder; the second holds those filed for the ended service-v* line until
# a release pull request collects them. Both fold into the one changelog.
FRAGMENT_DIRS = ("docs/changelog/unreleased", "docs/changelog/unreleased-service")
FRAGMENT_DIR = FRAGMENT_DIRS[0]
CHANGELOG = "CHANGELOG.md"

# The order collect writes subsections in. Breaking and Migration lead, as they do in the
# released sections; the rest is Keep a Changelog's order.
SECTIONS = (
    "Breaking",
    "Migration",
    "Added",
    "Changed",
    "Deprecated",
    "Removed",
    "Fixed",
    "Security",
    # Last, as in every released section that carries one (10.1.0, 10.5.0-10.5.2; #186).
    "Compatibility",
)

_NAME_RE = re.compile(r"^(?P<issue>[1-9][0-9]*)-[a-z0-9]+(?:-[a-z0-9]+)*\.md$")
_HEADING_RE = re.compile(r"^\s{0,3}#{1,6}\s")
_FENCE_RE = re.compile(r"^\s*(```|~~~)")
# The version of a release tag v<version> as service-release.yml accepts it, exactly (the tag without its leading v).
_VERSION_RE = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$")
_UNRELEASED = "## [Unreleased]"
_VERSION_HEADING_RE = re.compile(r"^## \[(?P<version>[^\]]+)\]")
_SKIPPED = {"README.md", ".gitkeep"}


class ChangelogError(Exception):
    """A fragment or the changelog is not in the expected shape."""


@dataclass(frozen=True)
class Fragment:
    path: Path
    issue: int
    section: str
    body: str


def _fragment_paths(root: Path) -> list[Path]:
    """Every entry of both fragment folders but their READMEs: hidden files and directories
    included, so nothing placed there is silently skipped."""
    paths: list[Path] = []
    for folder in FRAGMENT_DIRS:
        directory = root / folder
        if directory.is_dir():
            paths += sorted(p for p in directory.iterdir() if p.name not in _SKIPPED)
    return paths


def _outside_fences(lines: list[str]) -> list[bool]:
    """For each line, whether it is outside a fenced code block (fence lines count as inside)."""
    flags: list[bool] = []
    in_fence = False
    for line in lines:
        if _FENCE_RE.match(line):
            in_fence = not in_fence
            flags.append(False)
        else:
            flags.append(not in_fence)
    return flags


def parse_text(name: str, text: str, folder: str = FRAGMENT_DIR) -> tuple[int, str, str]:
    """``(issue, section, body)`` of a fragment named ``name`` in ``folder``, or ``ChangelogError``."""
    label = f"{folder}/{name}"
    match = _NAME_RE.match(name)
    if match is None:
        raise ChangelogError(
            f"{label}: the name must be <issue>-<slug>.md, slug in lowercase kebab-case"
        )
    lines = text.lstrip("\ufeff").splitlines()
    if not lines or lines[0].strip() != "---" or "---" not in (line.strip() for line in lines[1:]):
        raise ChangelogError(
            f"{label}: it must open with a frontmatter block (--- / section: <name> / ---)"
        )
    end = next(i for i in range(1, len(lines)) if lines[i].strip() == "---")
    meta: dict[str, str] = {}
    for line in lines[1:end]:
        if not line.strip():
            continue
        key, sep, value = line.partition(":")
        if not sep:
            raise ChangelogError(f"{label}: frontmatter line {line!r} is not 'key: value'")
        meta[key.strip()] = value.strip().strip("\"'")
    unknown = set(meta) - {"section"}
    if unknown:
        raise ChangelogError(
            f"{label}: unknown frontmatter key(s) {sorted(unknown)}; only 'section' is read"
        )
    section = meta.get("section", "")
    if section not in SECTIONS:
        raise ChangelogError(f"{label}: section {section!r} is not one of {', '.join(SECTIONS)}")
    body_lines = [line.rstrip() for line in lines[end + 1 :]]
    body = "\n".join(body_lines).strip("\n")
    if not body.strip():
        raise ChangelogError(
            f"{label}: the body is empty; write the entry as one or more '- ' bullets"
        )
    if not body.startswith("- "):
        raise ChangelogError(f"{label}: the body must start with a '- ' bullet")
    body_lines = body.splitlines()
    for line, outside in zip(body_lines, _outside_fences(body_lines)):
        if outside and _HEADING_RE.match(line):
            raise ChangelogError(
                f"{label}: no headings in a fragment ({line.strip()!r}); the section sets it"
            )
    return int(match.group("issue")), section, body


def _folder_of(path: Path) -> str:
    """The fragment folder ``path`` is in, as written in ``FRAGMENT_DIRS``."""
    return next((f for f in FRAGMENT_DIRS if Path(f).name == path.parent.name), FRAGMENT_DIR)


def parse_fragment(path: Path) -> Fragment:
    """Parse one fragment file, or raise ``ChangelogError`` naming what is wrong."""
    folder = _folder_of(path)
    if not path.is_file():
        raise ChangelogError(f"{folder}/{path.name}: not a fragment file")
    try:
        text = path.read_text(encoding="utf-8")
    except UnicodeDecodeError as exc:
        raise ChangelogError(f"{folder}/{path.name}: not UTF-8 ({exc.reason})") from exc
    issue, section, body = parse_text(path.name, text, folder)
    return Fragment(path=path, issue=issue, section=section, body=body)


def _ordered(fragments: list[Fragment]) -> list[Fragment]:
    # by issue, then name, then folder, so two fragments of one name in the two folders keep a fixed order
    return sorted(fragments, key=lambda f: (f.issue, f.path.name, _folder_of(f.path)))


def load_fragments(root: Path) -> list[Fragment]:
    """Every well-formed fragment of both folders, ordered by issue number then file name.

    Malformed fragments are left out; every writing command runs ``check`` first and stops."""
    fragments = []
    for path in _fragment_paths(root):
        try:
            fragments.append(parse_fragment(path))
        except ChangelogError:
            continue
    return _ordered(fragments)


def check(root: Path) -> list[str]:
    """One error per malformed fragment of either folder; empty when every fragment is well formed."""
    errors = []
    for path in _fragment_paths(root):
        try:
            parse_fragment(path)
        except ChangelogError as exc:
            errors.append(str(exc))
    return errors


# --- rendering -----------------------------------------------------------------------


def _split(text: str) -> tuple[str, list[str], str]:
    """``(head, unreleased_lines, tail)``: the lines strictly inside ``[Unreleased]``.

    A ``## `` line inside a fenced code block does not end the section."""
    lines = text.splitlines(keepends=True)
    start = next((i for i, line in enumerate(lines) if line.rstrip() == _UNRELEASED), None)
    if start is None:
        raise ChangelogError(f"the changelog has no '{_UNRELEASED}' line")
    rest = lines[start + 1 :]
    outside = _outside_fences(rest)
    end = next(
        (start + 1 + i for i, line in enumerate(rest) if outside[i] and line.startswith("## ")),
        len(lines),
    )
    return (
        "".join(lines[:start]),
        [line.rstrip("\r\n") for line in lines[start + 1 : end]],
        "".join(lines[end:]),
    )


def _parse_unreleased(lines: list[str]) -> tuple[str, list[tuple[str, str]]]:
    intro: list[str] = []
    subsections: list[tuple[str, list[str]]] = []
    for line, outside in zip(lines, _outside_fences(lines)):
        if outside and line.startswith("### "):
            name = line[4:].strip()
            if any(name == existing for existing, _ in subsections):
                raise ChangelogError(
                    f"[Unreleased] has two '### {name}' subsections; merge them first"
                )
            subsections.append((name, []))
        elif subsections:
            subsections[-1][1].append(line)
        else:
            intro.append(line)
    return "\n".join(intro).strip("\n"), [
        (name, "\n".join(body).strip("\n")) for name, body in subsections
    ]


def _subsections(text: str) -> list[tuple[str, str]]:
    return _parse_unreleased(_split(text)[1])[1]


def _insert_at(existing: list[str], name: str) -> int:
    # Assumes the existing known subsections are already in SECTIONS order (collect writes
    # them so, and guard refuses hand edits); unknown ones keep their place.
    rank = SECTIONS.index(name)
    known = [(i, SECTIONS.index(n)) for i, n in enumerate(existing) if n in SECTIONS]
    later = [i for i, r in known if r > rank]
    if later:
        return later[0]
    return known[-1][0] + 1 if known else len(existing)


def _versions(text: str) -> list[str]:
    lines = text.splitlines()
    return [
        m.group("version")
        for line, outside in zip(lines, _outside_fences(lines))
        if outside and (m := _VERSION_HEADING_RE.match(line)) and m.group("version") != "Unreleased"
    ]


def render(
    text: str,
    fragments: list[Fragment],
    *,
    version: str | None = None,
    date: str | None = None,
    allow_empty: bool = False,
) -> str:
    """``CHANGELOG.md`` with ``fragments`` folded into ``[Unreleased]``, cut as ``version`` if given."""
    head, lines, tail = _split(text)
    intro, subsections = _parse_unreleased(lines)
    if version is not None:
        if version in _versions(text):
            raise ChangelogError(f"the changelog already has a '## [{version}]' section")
        if not date:
            raise ChangelogError("a release section needs a date")
        if not fragments and not subsections and not intro and not allow_empty:
            raise ChangelogError(
                f"[Unreleased] is empty and no fragment is pending: the '## [{version}]' "
                "section would be empty (pass --allow-empty to cut it anyway)"
            )
    if not fragments and version is None:
        return text

    names = [name for name, _ in subsections]
    bodies = dict(subsections)
    for fragment in fragments:
        if fragment.section not in bodies:
            names.insert(_insert_at(names, fragment.section), fragment.section)
            bodies[fragment.section] = ""
        bodies[fragment.section] = "\n".join(
            b for b in (bodies[fragment.section], fragment.body) if b
        )

    blocks = [intro] if intro else []
    blocks += [f"### {name}\n\n{bodies[name]}" if bodies[name] else f"### {name}" for name in names]
    section = "".join(f"{block}\n\n" for block in blocks)
    if version is not None:
        unreleased = f"{_UNRELEASED}\n\n## [{version}] - {date}\n\n{section}"
    else:
        unreleased = f"{_UNRELEASED}\n\n{section}"
    return head + unreleased + tail


def unreleased_section(text: str) -> str:
    """The ``[Unreleased]`` section of ``text``, heading included."""
    _, lines, _ = _split(text)
    return "\n".join([_UNRELEASED, *lines]).rstrip("\n") + "\n"


# --- guard and release check ---------------------------------------------------------


def _git(root: Path, *args: str) -> str:
    return subprocess.run(
        ["git", *args], cwd=root, capture_output=True, text=True, check=True
    ).stdout


def resolve_base_ref(root: Path) -> str | None:
    for ref in ("origin/main", "main"):
        try:
            _git(root, "rev-parse", "--verify", "--quiet", ref)
        except (subprocess.CalledProcessError, FileNotFoundError):
            continue
        return ref
    return None


def _first_heading_below_unreleased(text: str) -> str | None:
    tail = _split(text)[2]
    match = _VERSION_HEADING_RE.match(tail)
    return match.group("version") if match else None


def guard(root: Path, base_ref: str | None) -> list[str]:
    """Refuse a hand edit of ``CHANGELOG.md``'s ``[Unreleased]`` subsections.

    The comparison is against the merge-base with ``base_ref``, not its tip, so a branch
    that is merely behind ``main`` (a release cut or another pull request's fragment
    landed meanwhile) is judged on its own change. Allowed: no change to the
    subsections (the opening paragraph is free text); a release cut, i.e. a new version
    section directly under ``[Unreleased]``; or exactly what ``collect`` writes for the
    fragments this change deletes, from either folder."""
    if base_ref is None:
        if os.environ.get("CI"):
            return [
                "no base ref to compare [Unreleased] with: fetch origin/main "
                "(git fetch origin main) before 'scripts/changelog.py guard'"
            ]
        print("warning: changelog guard skipped: no origin/main or main ref", file=sys.stderr)
        return []
    try:
        merge_base = _git(root, "merge-base", "HEAD", base_ref).strip()
    except subprocess.CalledProcessError:
        return [
            f"no merge-base between HEAD and {base_ref} (a shallow clone?): fetch the history "
            "(git fetch --unshallow origin, or fetch-depth: 0) so the guard can judge this change"
        ]
    try:
        return _guard(root, merge_base)
    except ChangelogError as exc:
        return [f"{CHANGELOG}: {exc}"]


def _guard(root: Path, merge_base: str) -> list[str]:
    path = root / CHANGELOG
    try:
        base_text: str | None = _git(root, "show", f"{merge_base}:{CHANGELOG}")
    except subprocess.CalledProcessError:
        base_text = None
    if not path.is_file():
        return [f"{CHANGELOG} is missing: the release line's changelog must exist"]
    if base_text is None:
        # The changelog did not exist at the merge-base: compare against an empty
        # [Unreleased] rather than waving the change through, so a hand edit still fails closed.
        base_text = f"{_UNRELEASED}\n"
    text = path.read_text(encoding="utf-8")
    if _subsections(base_text) == _subsections(text):
        return []
    released = _first_heading_below_unreleased(text)
    if released is not None and released not in _versions(base_text) and not _subsections(text):
        return []
    consumed: list[Fragment] = []
    for folder in FRAGMENT_DIRS:
        for fragment_path in _git(root, "ls-tree", "--name-only", merge_base, f"{folder}/").split():
            name = Path(fragment_path).name
            if name in _SKIPPED or (root / fragment_path).exists():
                continue
            try:
                issue, section, body = parse_text(
                    name, _git(root, "show", f"{merge_base}:{fragment_path}"), folder
                )
            except ChangelogError:
                continue
            consumed.append(
                Fragment(path=Path(fragment_path), issue=issue, section=section, body=body)
            )
    if consumed and _subsections(render(base_text, _ordered(consumed))) == _subsections(text):
        return []
    return [
        f"{CHANGELOG}: [Unreleased] was edited by hand. Add a fragment under "
        f"{FRAGMENT_DIR}/ instead (see docs/changelog/unreleased/README.md); only "
        "'scripts/changelog.py collect' writes its subsections."
    ]


def release_check(root: Path, version: str) -> list[str]:
    errors = []
    pending = [f"{_folder_of(p)}/{p.name}" for p in _fragment_paths(root)]
    if pending:
        errors.append(
            f"{len(pending)} fragment(s) still pending ({', '.join(pending)}); run "
            f"'scripts/changelog.py collect --version {version} --date <YYYY-MM-DD>' in the release PR "
            "and tag its merge commit"
        )
    path = root / CHANGELOG
    text = path.read_text(encoding="utf-8") if path.is_file() else ""
    if version not in _versions(text):
        errors.append(f"{CHANGELOG} has no '## [{version}]' section")
    return errors


# --- command line --------------------------------------------------------------------


def _report(errors: list[str]) -> int:
    for error in errors:
        print(f"error: {error}", file=sys.stderr)
    return 1 if errors else 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="changelog.py", description=__doc__.split("\n\n")[0])
    parser.add_argument(
        "--root", type=Path, default=REPO_ROOT, help="repository root (default: this checkout)"
    )
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("check", help="validate every fragment of both folders")
    guard_cmd = sub.add_parser("guard", help="refuse a hand edit of [Unreleased]")
    guard_cmd.add_argument("--base", help="base ref (default: origin/main, then main)")
    sub.add_parser("preview", help="print [Unreleased] as collect would write it")
    collect_cmd = sub.add_parser(
        "collect", help="fold both folders' fragments into CHANGELOG.md and delete them"
    )
    collect_cmd.add_argument(
        "--version", help="cut '## [VERSION] - DATE' (the tag v<VERSION>, e.g. 13.0.0-rc.1)"
    )
    collect_cmd.add_argument(
        "--date", help="the release date, YYYY-MM-DD (required with a version)"
    )
    collect_cmd.add_argument(
        "--allow-empty", action="store_true", help="cut a release section with no entries"
    )
    release_cmd = sub.add_parser(
        "release-check", help="no pending fragments and a section for the version"
    )
    release_cmd.add_argument(
        "--version", required=True, help="the release version, X.Y.Z[-pre] (the tag without v)"
    )
    args = parser.parse_args(argv)
    root: Path = args.root

    version: str | None = getattr(args, "version", None)
    if version is not None and not _VERSION_RE.match(version):
        parser.error(
            f"--version {version!r} is not X.Y.Z[-pre] (the tag v<version> service-release.yml "
            "accepts, without its leading 'v')"
        )
    if args.command == "collect":
        if version is None and args.date is not None:
            parser.error("--date is only read with --version")
        if version is not None:
            if args.date is None:
                parser.error("a version needs --date")
            try:
                datetime.date.fromisoformat(args.date)
            except ValueError:
                parser.error(f"--date {args.date!r} is not a YYYY-MM-DD date")

    try:
        if args.command == "check":
            return _report(check(root))
        if args.command == "guard":
            return _report(guard(root, args.base or resolve_base_ref(root)))
        if args.command == "release-check":
            assert version is not None  # required
            return _report(release_check(root, version))

        errors = check(root)
        if errors:
            return _report(errors)
        fragments = load_fragments(root)
        path = root / CHANGELOG
        try:
            text = path.read_text(encoding="utf-8")
        except FileNotFoundError:
            return _report([f"{CHANGELOG} is missing"])
        if args.command == "preview":
            print(unreleased_section(render(text, fragments)), end="")
            return 0
        rendered = render(
            text, fragments, version=version, date=args.date, allow_empty=args.allow_empty
        )
    except (ChangelogError, OSError, UnicodeDecodeError) as exc:
        return _report([f"{CHANGELOG}: {exc}" if isinstance(exc, ChangelogError) else str(exc)])
    path.write_text(rendered, encoding="utf-8")
    for fragment in fragments:
        fragment.path.unlink()
    print(f"collected {len(fragments)} fragment(s) into {CHANGELOG}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
