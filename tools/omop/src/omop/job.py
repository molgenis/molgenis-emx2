from __future__ import annotations

import argparse
import shlex
import sys

import requests

from omop.api import Api, counts, refusing, say
from omop.common import ConversionError
from omop.convert import convert, tables_to_read
from omop.facts import EVENTS


def parameters(argv, prog="omop-to-userfriendly"):
    """The server passes the parameter field as one argument, so split what it joined."""
    parser = argparse.ArgumentParser(prog=prog)
    parser.add_argument("--source", required=True, help="the OMOP schema to read")
    parser.add_argument("--target", required=True, help="the schema to write, created when it does not exist")
    return parser.parse_args(shlex.split(argv[0]) if len(argv) == 1 else argv)


def run(source, target, *, send=requests.request):
    api = Api(send)
    say(f"reading {source}")
    model, tables = api.read_source(source, tables_to_read)
    say(f"read: {counts(tables, ('person', *EVENTS))}")
    if not tables.get("person"):
        raise ConversionError(f"{source} holds no person rows, so there is nothing to convert")
    say("converting")
    archive, report = convert(model, tables)
    kept = {kind: sum(n for k, _, d, n in report if k == "kept" and d == kind) for kind in ("column", "multiselect", "subtable")}
    say(f"converted: facts in columns {kept['column']}, in multiselects {kept['multiselect']}, in subtables {kept['subtable']}")
    api.write_report(report)
    api.ensure_schema(target)
    api.upload(target, archive)
    say("done")


def main(argv=None, *, send=requests.request):
    args = parameters(sys.argv[1:] if argv is None else argv)
    say(f"source: {args.source}")
    say(f"target: {args.target}")
    refusing(run, args.source, args.target, send=send)
