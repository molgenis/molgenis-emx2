import { afterEach, describe, expect, it, vi } from "vitest";
import { FetchError } from "ofetch";
import fetchTableData from "../../../app/composables/fetchTableData";
import {
  DATA_NOT_FOUND_ERROR,
  MISSING_REFERENCE_PERMISSION_ERROR,
} from "../../../app/utils/constants";

vi.mock("../../../app/composables/fetchMetadata", () => ({
  default: vi.fn().mockResolvedValue({
    tables: [
      {
        id: "Patient",
        columns: [
          { id: "id", columnType: "STRING", key: 1 },
          { id: "name", columnType: "STRING" },
        ],
      },
    ],
  }),
}));

function graphqlError(message: string): FetchError {
  const error = new FetchError("request failed");
  error.statusCode = 400;
  error.response = {
    _data: { errors: [{ message }] },
  } as unknown as FetchError["response"];
  return error;
}

function stubFetchRejecting(error: unknown) {
  vi.stubGlobal("$fetch", { raw: vi.fn().mockRejectedValue(error) });
}

describe("fetchTableData", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.spyOn(console, "error").mockRestore();
  });

  it("explains a missing permission on referenced data", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    stubFetchRejecting(
      graphqlError(
        "Validation error (FieldUndefined@[Patient/hospital]) : Field 'hospital' in type 'Patient' is undefined"
      )
    );

    await expect(fetchTableData("hospital", "Patient")).rejects.toMatchObject({
      statusCode: 400,
      message: MISSING_REFERENCE_PERMISSION_ERROR,
    });
  });

  it("uses the backend message for other errors", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    stubFetchRejecting(graphqlError("Table 'Patient' unknown"));

    await expect(fetchTableData("hospital", "Patient")).rejects.toMatchObject({
      message: "Table 'Patient' unknown",
    });
  });

  it("falls back to a generic message without a backend message", async () => {
    vi.spyOn(console, "error").mockImplementation(() => {});
    stubFetchRejecting(new Error("network down"));

    await expect(fetchTableData("hospital", "Patient")).rejects.toMatchObject({
      message: `Could not fetch data for table: Patient in schema: hospital. ${DATA_NOT_FOUND_ERROR}`,
    });
  });
});
