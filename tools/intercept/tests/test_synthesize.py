import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from intercept.synthesize import PARTICIPANT_TABLES, synthesize  # noqa: E402

DEMO = Path(__file__).resolve().parents[3] / "data" / "_demodata" / "applications" / "intercept_staging"
DEMO_PARAMETERS = dict(
    seed=1,
    families=3,
    lone_probands=2,
    staff=1,
    questionnaire_of_role={"PROBAND": "Q_DEMO_PROBAND", "PATIENT": "Q_DEMO_RELATIVE"},
)


def regenerate(tmp_path, **changes):
    shutil.copytree(DEMO, tmp_path / "demo")
    for table in PARTICIPANT_TABLES:
        (tmp_path / "demo" / f"{table}.csv").unlink()
    synthesize(tmp_path / "demo", **{**DEMO_PARAMETERS, **changes})
    return tmp_path / "demo"


def test_the_committed_answers_are_what_the_fixed_seed_regenerates(tmp_path):
    regenerated = regenerate(tmp_path)
    for table in PARTICIPANT_TABLES:
        assert (regenerated / f"{table}.csv").read_bytes() == (DEMO / f"{table}.csv").read_bytes(), table


def test_counts_and_seed_are_parameters(tmp_path):
    regenerated = regenerate(tmp_path, seed=2, families=1, lone_probands=0, staff=1)
    users = (regenerated / "users.csv").read_text(encoding="utf-8").splitlines()
    assert len(users) - 1 == 4
    assert (regenerated / "users.csv").read_bytes() != (DEMO / "users.csv").read_bytes()
