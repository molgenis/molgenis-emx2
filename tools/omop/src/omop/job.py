from __future__ import annotations

import argparse
import shlex
import sys

import requests

from omop.api import Api
from omop.convert import convert, tables_to_read


def parameters(argv, prog="omop-to-userfriendly"):
    """The server passes the parameter field as one argument, so split what it joined."""
    parser = argparse.ArgumentParser(prog=prog)
    parser.add_argument("--source", required=True, help="the OMOP schema to read")
    parser.add_argument("--target", required=True, help="the schema to write, created when it does not exist")
    return parser.parse_args(shlex.split(" ".join(argv)))


def run(source, target, *, send=requests.request):
    api = Api(send)
    model, tables = api.read_source(source, tables_to_read)
    archive, report = convert(model, tables)
    api.write_report(report)
    api.ensure_schema(target)
    api.upload(target, archive)


def main(argv=None, *, send=requests.request):
    args = parameters(sys.argv[1:] if argv is None else argv)
    run(args.source, args.target, send=send)
