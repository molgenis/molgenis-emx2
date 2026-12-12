from pathlib import Path

import pytest

from intercept.profiles import generate

DATA = Path(__file__).resolve().parents[3] / "data"


def files(root):
    return {p.relative_to(root): p.read_bytes() for p in sorted(root.rglob("*.csv"))}


@pytest.fixture(scope="module")
def generated(tmp_path_factory):
    out = tmp_path_factory.mktemp("data")
    generate(DATA, out)
    return out


def test_the_committed_files_are_the_converter_output_on_the_staging_demo(generated):
    fresh = files(generated)
    assert fresh
    committed = files(DATA)
    assert [str(name) for name, content in fresh.items() if committed.get(name) != content] == []
