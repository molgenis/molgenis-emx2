import shutil
import subprocess
import sys
from pathlib import Path

from conftest import ROOT

SOURCE = ROOT / "data" / "_demodata" / "applications" / "omop_synthea"
SCRIPT = Path(__file__).parents[1] / "scale" / "scale_synthea.py"


def scale(source, target):
    return subprocess.run([sys.executable, str(SCRIPT), str(source), str(target), "30000"], capture_output=True, text=True)


def test_the_generator_refuses_a_source_with_a_link_between_facts_and_scales_synthea_which_has_none(tmp_path):
    linked = tmp_path / "linked"
    shutil.copytree(SOURCE, linked)
    with open(linked / "fact_relationship.csv", "a", encoding="utf-8") as f:
        f.write("21,1,21,2,0\n")
    refused = scale(linked, tmp_path / "refused")
    assert refused.returncode != 0
    assert "fact_relationship" in refused.stderr
    scaled = scale(SOURCE, tmp_path / "scaled")
    assert scaled.returncode == 0, scaled.stderr
    assert scaled.stdout.startswith("facts=")
