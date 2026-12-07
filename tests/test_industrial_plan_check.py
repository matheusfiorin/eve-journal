"""Mutation checks for plan traceability; fixtures are independent of the live plan."""

import importlib.util
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "check_industrial_plan.py"
spec = importlib.util.spec_from_file_location("industrial_plan_check", SCRIPT)
checker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checker)


class PlanValidationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.base = self.root / "docs" / "plans" / "industrial"
        (self.base / "tasks").mkdir(parents=True)
        self.write("requirements.md", """| ID | Kind | Priority | Requirement | Source | Decisions | Milestones | Verification |
| --- | --- | --- | --- | --- | --- | --- | --- |
| FR-01 | functional | must | Use observed prices | PDF p. 5 | D-01 | M00 | Known fixture |
""")
        self.write("decisions.md", """| ID | Category | Basis | Decision | Requirements | Milestones | Evidence |
| --- | --- | --- | --- | --- | --- | --- | --- |
| D-01 | data | proposed | Cache prices | FR-01 | M00 | PDF p. 16 |
""")
        self.write("specification.md", """| ID | Milestone | Outcome | Status | Dependencies | Requirements | Decisions | Task |
| --- | --- | --- | --- | --- | --- | --- | --- |
| M00 | Source | Reusable quotes | planned | none | FR-01 | D-01 | tasks/M00-source.md |
""")
        self.write("tasks/M00-source.md", """# Source
Milestone: M00
Status: planned
Requirements: FR-01
Decisions: D-01
Dependencies: none

## Scope
Use one quote source.
## Acceptance
Missing prices are explicit.
## Fresh-session prompt
Read requirements.md and implement M00.
""")

    def write(self, path, text):
        (self.base / path).write_text(text, encoding="utf-8")

    def replace(self, path, old, new):
        target = self.base / path
        target.write_text(target.read_text(encoding="utf-8").replace(old, new), encoding="utf-8")

    def fails(self, expected):
        _, errors = checker.validate(self.root)
        self.assertTrue(any(expected in error for error in errors), errors)

    def test_valid_fixture_and_cli(self):
        counts, errors = checker.validate(self.root)
        self.assertEqual(errors, [])
        self.assertEqual(counts, {"requirements": 1, "decisions": 1, "milestones": 1, "tasks": 1})
        result = subprocess.run([sys.executable, str(SCRIPT), "--root", str(self.root)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Structural coverage only", result.stdout)

    def test_duplicate_id(self):
        text = (self.base / "requirements.md").read_text(encoding="utf-8")
        self.write("requirements.md", text + text.splitlines()[-1] + "\n")
        self.fails("duplicate ID FR-01")

    def test_invalid_kind(self):
        self.replace("requirements.md", "| functional |", "| nonsense |")
        self.fails("invalid requirement kind")

    def test_kind_prefix_mismatch(self):
        self.replace("requirements.md", "| functional |", "| constraint |")
        self.fails("invalid requirement kind")

    def test_invalid_priority(self):
        self.replace("requirements.md", "| must |", "| optional_typo |")
        self.fails("invalid requirement priority")

    def test_row_after_blank_is_not_silently_ignored(self):
        path = self.base / "requirements.md"
        text = path.read_text(encoding="utf-8")
        self.write("requirements.md", text + "\n" + text.splitlines()[-1].replace("FR-01", "FR-99") + "\n")
        self.fails("ID row outside required table")

    def test_reciprocal_but_disconnected_milestone_coverage(self):
        # Global R/D and R/M/D/M inverses all hold, but M01 has R1 paired with D2,
        # whose actual requirement is R2. A common milestone elsewhere is insufficient.
        self.replace("requirements.md", "| D-01 | M00 |", "| D-01 | M00, M01 |")
        with (self.base / "requirements.md").open("a", encoding="utf-8") as stream:
            stream.write("| FR-02 | functional | must | Other | PDF p.6 | D-02 | M00 | Verify |\n")
        with (self.base / "decisions.md").open("a", encoding="utf-8") as stream:
            stream.write("| D-02 | data | proposed | Other decision | FR-02 | M00, M01 | PDF p.6 |\n")
        self.replace("specification.md", "| FR-01 | D-01 |", "| FR-01, FR-02 | D-01, D-02 |")
        with (self.base / "specification.md").open("a", encoding="utf-8") as stream:
            stream.write("| M01 | Next | Next result | planned | M00 | FR-01 | D-02 | tasks/M01-next.md |\n")
        self.replace("tasks/M00-source.md", "Requirements: FR-01", "Requirements: FR-01, FR-02")
        self.replace("tasks/M00-source.md", "Decisions: D-01", "Decisions: D-01, D-02")
        self.write("tasks/M01-next.md", """# Next
Milestone: M01
Status: planned
Requirements: FR-01
Decisions: D-02
Dependencies: M00
## Scope
Next task.
## Acceptance
Check it.
## Fresh-session prompt
Read the plan.
""")
        _, errors = checker.validate(self.root)
        self.assertFalse(any("Nonreciprocal" in error for error in errors), errors)
        self.fails("FR-01 has no mapped decision in this milestone")
        self.fails("D-02 has no mapped requirement in this milestone")

    def test_missing_document(self):
        (self.base / "decisions.md").unlink()
        self.fails("Missing document")

    def test_unknown_reference(self):
        self.replace("requirements.md", "| D-01 |", "| D-99 |")
        self.fails("unknown IDs D-99")

    def test_prose_is_not_coverage(self):
        self.replace("requirements.md", "| D-01 |", "| none |")
        with (self.base / "requirements.md").open("a", encoding="utf-8") as stream:
            stream.write("\nFR-01 is handled by D-01.\n")
        self.fails("requires at least one ID")

    def test_nonreciprocal_requirement_decision(self):
        self.replace("decisions.md", "| FR-01 |", "| none |")
        self.fails("Nonreciprocal requirement/decision")

    def test_nonreciprocal_requirement_milestone(self):
        self.replace("specification.md", "| FR-01 |", "| none |")
        self.fails("Nonreciprocal requirement/milestone")

    def test_nonreciprocal_decision_milestone(self):
        self.replace("specification.md", "| D-01 |", "| none |")
        self.fails("Nonreciprocal decision/milestone")

    def test_cycle(self):
        self.replace("specification.md", "| none |", "| M00 |")
        self.fails("Dependency cycle")

    def test_requirement_decision_must_share_milestone(self):
        self.replace("decisions.md", "| FR-01 | M00 |", "| FR-01 | M01 |")
        self.fails("No shared milestone for FR-01 and D-01")

    def test_unknown_dependency(self):
        self.replace("specification.md", "| none |", "| M99 |")
        self.fails("unknown IDs M99")

    def test_task_status_mismatch(self):
        self.replace("tasks/M00-source.md", "Status: planned", "Status: review")
        self.fails("status metadata mismatch")

    def test_empty_task_section(self):
        self.replace("tasks/M00-source.md", "Missing prices are explicit.", "")
        self.fails("missing or empty Acceptance")

    def test_invalid_status(self):
        self.replace("specification.md", "| planned |", "| shipped |")
        self.fails("invalid status")

    def test_task_mapping_mismatch(self):
        self.replace("tasks/M00-source.md", "Requirements: FR-01", "Requirements: FR-99")
        self.fails("Requirements metadata mismatch")

    def test_task_missing_section(self):
        self.replace("tasks/M00-source.md", "## Acceptance", "## Unrecognized")
        self.fails("missing or empty Acceptance")

    def test_missing_task(self):
        (self.base / "tasks/M00-source.md").unlink()
        self.fails("missing task")

    def test_orphan_task(self):
        self.write("tasks/unused.md", "# Orphan\n")
        self.fails("Orphan task")

    def test_unsafe_task_path(self):
        self.replace("specification.md", "tasks/M00-source.md", "../outside.md")
        self.fails("unsafe task path")

    def test_duplicate_task_metadata(self):
        self.replace("tasks/M00-source.md", "Milestone: M00", "Milestone: M00\nMilestone: M00")
        self.fails("exactly one Milestone")

    def test_missing_table_header(self):
        self.replace("requirements.md", "| Verification |", "| Validation |")
        self.fails("required table header missing")

    def test_failure_cli_exit_status(self):
        self.replace("requirements.md", "| D-01 |", "| D-99 |")
        result = subprocess.run([sys.executable, str(SCRIPT), "--root", str(self.root)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 1)
        self.assertIn("FAIL", result.stderr)


if __name__ == "__main__":
    unittest.main()
