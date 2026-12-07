#!/usr/bin/env python3
"""Validate explicit industrial-plan traceability, not semantic/economic correctness.

Python standard library only. Run from any directory with --root <repository>.
Only IDs in the specified Markdown tables and task metadata establish coverage.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys


REQ_ID = r"(?:C|FR|NFR|OPT)-\d{2,}"
DEC_ID = r"D-\d{2,}"
SPEC_ID = r"M\d{2,}"
STATUSES = {"delivered-main", "review", "draft", "planned", "deferred"}
SCHEMAS = {
    "requirements.md": ["ID", "Kind", "Priority", "Requirement", "Source", "Decisions", "Milestones", "Verification"],
    "decisions.md": ["ID", "Category", "Basis", "Decision", "Requirements", "Milestones", "Evidence"],
    "specification.md": ["ID", "Milestone", "Outcome", "Status", "Dependencies", "Requirements", "Decisions", "Task"],
}


def cells(line: str) -> list[str]:
    return [value.strip() for value in re.split(r"(?<!\\)\|", line.strip().strip("|"))]


def table(path: Path, schema: list[str], pattern: str, errors: list[str]) -> dict[str, dict[str, str]]:
    records: dict[str, dict[str, str]] = {}
    if not path.is_file():
        errors.append(f"Missing document: {path.name}")
        return records
    lines = path.read_text(encoding="utf-8-sig").splitlines()
    found = False
    active = False
    for number, line in enumerate(lines, 1):
        if not line.strip().startswith("|"):
            active = False
            continue
        values = cells(line)
        if values == schema:
            found = active = True
            continue
        if not active:
            if values and re.fullmatch(pattern, values[0]):
                errors.append(f"{path.name}:{number}: ID row outside required table: {values[0]}")
            continue
        if all(re.fullmatch(r":?-{3,}:?", value) for value in values):
            continue
        location = f"{path.name}:{number}"
        if len(values) != len(schema):
            errors.append(f"{location}: expected {len(schema)} columns, found {len(values)}")
            continue
        record = dict(zip(schema, values))
        identifier = record["ID"]
        if not re.fullmatch(pattern, identifier):
            errors.append(f"{location}: invalid ID {identifier!r}")
            continue
        if identifier in records:
            errors.append(f"{location}: duplicate ID {identifier}")
            continue
        for column, value in record.items():
            if not value:
                errors.append(f"{identifier}: empty {column}")
        records[identifier] = record
    if not found:
        errors.append(f"{path.name}: required table header missing")
    if not records:
        errors.append(f"{path.name}: no records")
    return records


def refs(value: str, pattern: str, context: str, errors: list[str], *, optional: bool = False) -> set[str]:
    if value.strip().lower() in {"none", "-", ""}:
        if not optional:
            errors.append(f"{context}: requires at least one ID")
        return set()
    tokens = [token.strip() for token in value.split(",")]
    result: set[str] = set()
    for token in tokens:
        if not re.fullmatch(pattern, token):
            errors.append(f"{context}: invalid reference {token!r}")
        elif token in result:
            errors.append(f"{context}: duplicate reference {token}")
        else:
            result.add(token)
    return result


def validate(root: Path) -> tuple[dict[str, int], list[str]]:
    errors: list[str] = []
    base = root.resolve() / "docs" / "plans" / "industrial"
    reqs = table(base / "requirements.md", SCHEMAS["requirements.md"], REQ_ID, errors)
    decs = table(base / "decisions.md", SCHEMAS["decisions.md"], DEC_ID, errors)
    specs = table(base / "specification.md", SCHEMAS["specification.md"], SPEC_ID, errors)
    kinds = {"C": "constraint", "FR": "functional", "NFR": "nonfunctional", "OPT": "optional"}
    for identifier, record in reqs.items():
        if record["Kind"] != kinds[identifier.split("-")[0]]:
            errors.append(f"{identifier}: invalid requirement kind for ID prefix")
        if record["Priority"] not in {"must", "should", "could", "wont"}:
            errors.append(f"{identifier}: invalid requirement priority")

    def relation(records: dict, column: str, pattern: str, allowed: dict, optional: bool = False) -> dict[str, set[str]]:
        result = {}
        for identifier, record in records.items():
            result[identifier] = refs(record[column], pattern, f"{identifier}.{column}", errors, optional=optional)
            unknown = result[identifier] - allowed.keys()
            if unknown:
                errors.append(f"{identifier}.{column}: unknown IDs {', '.join(sorted(unknown))}")
        return result

    req_dec = relation(reqs, "Decisions", DEC_ID, decs)
    req_spec = relation(reqs, "Milestones", SPEC_ID, specs)
    dec_req = relation(decs, "Requirements", REQ_ID, reqs)
    dec_spec = relation(decs, "Milestones", SPEC_ID, specs)
    spec_req = relation(specs, "Requirements", REQ_ID, reqs)
    spec_dec = relation(specs, "Decisions", DEC_ID, decs)
    deps = relation(specs, "Dependencies", SPEC_ID, specs, optional=True)

    def inverse(left: dict[str, set[str]], right: dict[str, set[str]], label: str) -> None:
        expected = {(a, b) for a, values in left.items() for b in values}
        actual = {(a, b) for b, values in right.items() for a in values}
        for a, b in sorted(expected ^ actual):
            errors.append(f"Nonreciprocal {label}: {a} <-> {b}")

    inverse(req_dec, dec_req, "requirement/decision")
    inverse(req_spec, spec_req, "requirement/milestone")
    inverse(dec_spec, spec_dec, "decision/milestone")
    for milestone in specs:
        for requirement in sorted(spec_req[milestone] & reqs.keys()):
            if not req_dec[requirement] & spec_dec[milestone]:
                errors.append(f"{milestone}: {requirement} has no mapped decision in this milestone")
        for decision in sorted(spec_dec[milestone] & decs.keys()):
            if not dec_req[decision] & spec_req[milestone]:
                errors.append(f"{milestone}: {decision} has no mapped requirement in this milestone")
    for requirement, decisions in req_dec.items():
        for decision in sorted(decisions & decs.keys()):
            if not req_spec[requirement] & dec_spec[decision]:
                errors.append(f"No shared milestone for {requirement} and {decision}")

    visited: set[str] = set()
    visiting: set[str] = set()

    def visit(identifier: str) -> None:
        if identifier in visiting:
            errors.append(f"Dependency cycle at {identifier}")
            return
        if identifier in visited:
            return
        visiting.add(identifier)
        for dependency in sorted(deps.get(identifier, set()) & specs.keys()):
            visit(dependency)
        visiting.remove(identifier)
        visited.add(identifier)

    for identifier in sorted(specs):
        visit(identifier)

    task_paths: set[Path] = set()
    tasks_dir = (base / "tasks").resolve()
    for identifier, spec in specs.items():
        if spec["Status"] not in STATUSES:
            errors.append(f"{identifier}: invalid status {spec['Status']!r}")
        raw_path = spec["Task"]
        link = re.fullmatch(r"\[[^\]]+\]\(([^)]+)\)", raw_path)
        relative = link.group(1) if link else raw_path
        # Portable, repository-relative task links; forbid absolute/drive/traversal paths.
        if "\\" in relative or ":" in relative or relative.startswith("/") or ".." in Path(relative).parts:
            errors.append(f"{identifier}: unsafe task path {relative!r}")
            continue
        path = (base / relative).resolve()
        if not path.is_relative_to(tasks_dir) or path.suffix != ".md":
            errors.append(f"{identifier}: task must be a Markdown file under tasks/")
            continue
        if path in task_paths:
            errors.append(f"{identifier}: task file reused by another milestone")
        task_paths.add(path)
        if not path.is_file():
            errors.append(f"{identifier}: missing task {relative}")
            continue
        content = path.read_text(encoding="utf-8-sig")
        metadata = {}
        for key in ("Milestone", "Status", "Requirements", "Decisions", "Dependencies"):
            values = re.findall(rf"^{key}:\s*(.*?)\s*$", content, re.MULTILINE)
            if len(values) != 1:
                errors.append(f"{identifier} task: expected exactly one {key} metadata line")
            metadata[key] = values[0] if values else ""
        if metadata["Milestone"] != identifier:
            errors.append(f"{identifier} task: milestone metadata mismatch")
        if metadata["Status"] != spec["Status"]:
            errors.append(f"{identifier} task: status metadata mismatch")
        for column, pattern, expected in (
            ("Requirements", REQ_ID, spec_req[identifier]),
            ("Decisions", DEC_ID, spec_dec[identifier]),
            ("Dependencies", SPEC_ID, deps[identifier]),
        ):
            actual = refs(metadata[column], pattern, f"{identifier} task.{column}", errors, optional=column == "Dependencies")
            if actual != expected:
                errors.append(f"{identifier} task: {column} metadata mismatch")
        for heading in ("Scope", "Acceptance", "Fresh-session prompt"):
            section = re.search(rf"^## {re.escape(heading)}\s*\n(.*?)(?=^## |\Z)", content, re.MULTILINE | re.DOTALL)
            if not section or not section.group(1).strip():
                errors.append(f"{identifier} task: missing or empty {heading} section")
    actual_paths = {path.resolve() for path in tasks_dir.rglob("*.md")} if tasks_dir.is_dir() else set()
    for orphan in sorted(actual_paths - task_paths):
        errors.append(f"Orphan task: {orphan.relative_to(tasks_dir)}")
    counts = {"requirements": len(reqs), "decisions": len(decs), "milestones": len(specs), "tasks": len(actual_paths)}
    return counts, errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1], help="Repository root (defaults to script's repository)")
    args = parser.parse_args()
    try:
        counts, errors = validate(args.root)
    except (OSError, UnicodeError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        print(f"FAIL: {len(errors)} structural error(s)", file=sys.stderr)
        return 1
    print("PASS: " + ", ".join(f"{value} {key}" for key, value in counts.items()))
    print("Structural coverage only; does not prove implementation or economic correctness.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
