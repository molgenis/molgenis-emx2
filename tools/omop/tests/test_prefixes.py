import csv
import io
import re

from conftest import ROOT
from omop.prefixes import DEFAULTS, OMOP

DEFAULT_NAMESPACE = ROOT / "backend" / "molgenis-emx2" / "src" / "main" / "java" / "org" / "molgenis" / "emx2" / "DefaultNamespace.java"
ENTRY = re.compile(r'^\s+[A-Z0-9_]+\("([\w-]+)", "([^"]+)"\)[,;]', re.MULTILINE)


def test_the_package_copy_of_the_default_namespaces_equals_the_java_one():
    assert tuple(ENTRY.findall(DEFAULT_NAMESPACE.read_text())) == DEFAULTS
    assert len(DEFAULTS) == 36


def test_the_prefix_setting_holds_the_defaults_and_the_four_omop_prefixes_as_a_headerless_csv(derived):
    (setting,) = [r for r in derived.table("molgenis_settings") if r["key"] == "semantic_prefixes"]
    assert setting["table"] == ""
    value = setting["value"]
    assert not value.endswith("\n") and "\n\n" not in value
    lines = list(csv.reader(io.StringIO(value)))
    assert all(len(line) == 2 for line in lines)
    assert [tuple(line) for line in lines] == list(DEFAULTS + OMOP)
    assert dict(OMOP) == {
        "athena": "https://athena.ohdsi.org/search-terms/terms/",
        "omopUnit": "https://athena.ohdsi.org/search-terms/terms/",
        "omopType": "https://athena.ohdsi.org/search-terms/terms/",
        "omopField": "https://ohdsi.github.io/CommonDataModel/cdm54.html#",
    }
