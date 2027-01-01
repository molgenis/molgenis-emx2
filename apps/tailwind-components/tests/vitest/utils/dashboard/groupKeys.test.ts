import { describe, it, expect } from "vitest";
import type { IGroupByColumn } from "../../../../app/utils/dashboard/leaf";
import { mapGroups } from "../../../../app/utils/dashboard/dimension";
import { groupFilter } from "../../../../app/utils/dashboard/filter";
import { buildGroupByQuery } from "../../../../app/utils/dashboard/query";

const radio = (keyIds?: string[], hasName = true): IGroupByColumn => ({
  id: "site",
  label: "site",
  columnType: "RADIO",
  keyIds,
  hasName,
});

describe("group id from the key of the row, label from its name else its key", () => {
  const table: [
    string,
    IGroupByColumn,
    string,
    Record<string, string>,
    { id: string; label: string },
    unknown
  ][] = [
    [
      "default ontology: name is key and label",
      { id: "site", label: "site", columnType: "RADIO" },
      "{name}",
      { name: "Active" },
      { id: "Active", label: "Active" },
      { site: { name: { equals: "Active" } } },
    ],
    [
      "single key with a name: id is the key, label the name",
      radio(["code"]),
      "{_key_code:code name}",
      { _key_code: "NL", name: "Netherlands" },
      { id: "NL", label: "Netherlands" },
      { site: { code: { equals: "NL" } } },
    ],
    [
      "single key without a name: label is the key",
      radio(["code"], false),
      "{_key_code:code}",
      { _key_code: "NL" },
      { id: "NL", label: "NL" },
      { site: { code: { equals: "NL" } } },
    ],
    [
      "composite key: id holds every key in order",
      radio(["org", "code"], false),
      "{_key_org:org _key_code:code}",
      { _key_org: "UMCG", _key_code: "A1" },
      { id: '["UMCG","A1"]', label: "UMCG A1" },
      { site: { org: { equals: "UMCG" }, code: { equals: "A1" } } },
    ],
    [
      "name inside a composite key is selected once",
      radio(["name", "version"]),
      "{_key_name:name _key_version:version}",
      { _key_name: "Core", _key_version: "2" },
      { id: '["Core","2"]', label: "Core 2" },
      { site: { name: { equals: "Core" }, version: { equals: "2" } } },
    ],
  ];

  it("label order sorts a keyed term by its name before its keys, when it has a name", () => {
    expect(
      buildGroupByQuery("Collections", [radio(["code"])], { order: "label" })
    ).toContain("orderby:[{site:{name:ASC,code:ASC}}]");
    expect(
      buildGroupByQuery("Collections", [radio(["code"], false)], {
        order: "label",
      })
    ).toContain("orderby:[{site:{code:ASC}}]");
  });

  it.each(table)("%s", (_, leaf, tail, row, group, filter) => {
    expect(buildGroupByQuery("Collections", [leaf])).toContain(`site${tail}`);
    const [mapped] = mapGroups([{ _count: 3, site: row }], ["site"]);
    expect(mapped).toMatchObject({ ...group, count: 3 });
    expect(groupFilter([leaf], group.id)).toEqual(filter);
  });

  it("orders the top 10 ties by every key", () => {
    expect(
      buildGroupByQuery("Collections", [radio(["org", "code"])])
    ).toContain("{site:{org:ASC,code:ASC}}");
  });
});
