import { computed, ref, watch, type Ref } from "vue";
import type { TableRow } from "../../../metadata-utils/src/types";
import type { ITableSettings } from "../../../tailwind-components/types/types";
import { paginateRows, sortRows } from "../util/adminUtils";

/** Searching, sorting, paging and selecting for a TableInteractive of which all rows are loaded. */
export function useClientSideTable<Row extends TableRow>(
  rows: Ref<Row[]>,
  filterRows: (rows: Row[], search?: string) => Row[],
  orderbyColumn: string
) {
  const tableSettings = ref<ITableSettings>({
    page: 1,
    pageSize: 50,
    orderby: { column: orderbyColumn, direction: "ASC" },
  });
  const selectedRows = ref(new Map()) as Ref<Map<string, Row>>;

  const matchingRows = computed<Row[]>(() =>
    sortRows(
      filterRows(rows.value, tableSettings.value.search),
      tableSettings.value.orderby.column,
      tableSettings.value.orderby.direction
    )
  );

  const rowsShown = computed<Row[]>(() =>
    paginateRows(
      matchingRows.value,
      tableSettings.value.page,
      tableSettings.value.pageSize
    )
  );

  watch(rows, () => {
    deselectRemovedRows();
    goToExistingPage();
  });

  function deselectRemovedRows() {
    const rowIds = new Set(rows.value.map((row) => row._rowIdString));
    Array.from(selectedRows.value.keys())
      .filter((rowId) => !rowIds.has(rowId))
      .forEach((rowId) => selectedRows.value.delete(rowId));
  }

  function goToExistingPage() {
    const { page, pageSize } = tableSettings.value;
    const lastPage = Math.max(
      1,
      Math.ceil(matchingRows.value.length / pageSize)
    );
    tableSettings.value.page = Math.min(page, lastPage);
  }

  function toggleRowSelection(row: TableRow) {
    if (!selectedRows.value.delete(row._rowIdString)) {
      selectedRows.value.set(row._rowIdString, row as Row);
    }
  }

  function selectAllOnPage() {
    rowsShown.value.forEach((row) =>
      selectedRows.value.set(row._rowIdString, row)
    );
  }

  function selectNone() {
    selectedRows.value.clear();
  }

  return {
    tableSettings,
    selectedRows,
    matchingRows,
    rowsShown,
    toggleRowSelection,
    selectAllOnPage,
    selectNone,
  };
}
