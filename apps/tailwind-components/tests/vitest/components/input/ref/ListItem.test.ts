import { mount } from "@vue/test-utils";
import { beforeEach, describe, expect, test } from "vitest";
import type {
  ColumnType,
  columnValueObject,
  ColumnMetadata,
  ITableMetaData,
} from "../../../../../../metadata-utils/src/types";
import InputRefListItem from "../../../../../app/components/input/ref/ListItem.vue";

function column(
  id: string,
  columnType: ColumnType,
  label: string
): ColumnMetadata {
  return { id, label, columnType };
}

const enoughSectionsForAMenu: ITableMetaData = {
  id: "Pet",
  schemaId: "pet store",
  name: "Pet",
  label: "Pet",
  tableType: "DATA",
  columns: [
    column("about", "SECTION", "About"),
    column("name", "STRING", "Name"),
    column("size", "HEADING", "Size"),
    column("weight", "DECIMAL", "Weight"),
    column("care", "SECTION", "Care"),
    column("diet", "STRING", "Diet"),
  ],
};

const refData: columnValueObject = {
  name: "spike",
  weight: 15.7,
  diet: "insects",
};

describe("InputRefListItem", () => {
  let wrapper: ReturnType<typeof mount>;

  beforeEach(() => {
    wrapper = mount(InputRefListItem, {
      props: { refData, refMetadata: enoughSectionsForAMenu, refLabel: "name" },
    });
  });

  test("shows the record's fields with their labels and values", () => {
    const text = wrapper.text();
    for (const shown of ["Name", "spike", "Weight", "15.7", "Diet", "insects"])
      expect(text).toContain(shown);
  });

  test("renders no section menu", () => {
    expect(wrapper.find('nav[aria-label="Section navigation"]').exists()).toBe(
      false
    );
  });
});
