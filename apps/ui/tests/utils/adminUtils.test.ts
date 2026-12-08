import { describe, expect, it } from "vitest";
import type { TablePermission } from "../../../tailwind-components/types/types";
import type {
  BackendCustomRole,
  BackendUser,
} from "../../app/interfaces/interfaces";
import { FetchError } from "ofetch";
import {
  getAdminErrorMessage,
  isSystemRole,
  isValidPassword,
  mapBackendCustomRolesToFrontEnd,
  mapBackendUserToUser,
  paginateRows,
  getPasswordError,
  getRepeatPasswordError,
  sortRows,
} from "../../app/util/adminUtils";

const patientTablePermission: TablePermission = {
  table: "Patient",
  select: true,
  insert: true,
  update: true,
  delete: false,
  isRowLevel: true,
};

const doctorTablePermission: TablePermission = {
  table: "Doctor",
  select: true,
  insert: false,
  update: false,
  delete: false,
  isRowLevel: false,
};

describe("adminUtils", () => {
  describe("sortRows", () => {
    const rows = [
      { name: "Doctor", city: "Groningen" },
      { name: "Hospital", city: "Amsterdam" },
      { name: "Patient", city: "Utrecht" },
    ];

    it("sorts rows ascending on the given column", () => {
      const result = sortRows(rows, "city", "ASC");
      expect(result.map((row) => row.city)).toEqual([
        "Amsterdam",
        "Groningen",
        "Utrecht",
      ]);
    });

    it("sorts rows descending on the given column", () => {
      const result = sortRows(rows, "city", "DESC");
      expect(result.map((row) => row.city)).toEqual([
        "Utrecht",
        "Groningen",
        "Amsterdam",
      ]);
    });

    it("does not mutate the input rows", () => {
      const original = [...rows];
      sortRows(rows, "city", "DESC");
      expect(rows).toEqual(original);
    });

    it("keeps the order when the column does not exist", () => {
      const result = sortRows(rows, "unknown", "ASC");
      expect(result).toEqual(rows);
    });

    it("returns an empty array for no rows", () => {
      expect(sortRows([], "city", "ASC")).toEqual([]);
    });
  });

  describe("paginateRows", () => {
    const rows = ["a", "b", "c", "d", "e"];

    it("returns the first page", () => {
      expect(paginateRows(rows, 1, 2)).toEqual(["a", "b"]);
    });

    it("returns a middle page", () => {
      expect(paginateRows(rows, 2, 2)).toEqual(["c", "d"]);
    });

    it("returns a partial last page", () => {
      expect(paginateRows(rows, 3, 2)).toEqual(["e"]);
    });

    it("returns an empty array for a page beyond the rows", () => {
      expect(paginateRows(rows, 4, 2)).toEqual([]);
    });

    it("returns all rows when the page size exceeds the row count", () => {
      expect(paginateRows(rows, 1, 10)).toEqual(rows);
    });
  });

  describe("mapBackendCustomRolesToFrontEnd", () => {
    it("maps backend roles to frontend roles and permissions", () => {
      const backendRoles: BackendCustomRole[] = [
        {
          schemaId: "hospital",
          role: "nurse",
          users: ["nurse@example.com"],
          permissions: [patientTablePermission, doctorTablePermission],
        },
      ];

      const result = mapBackendCustomRolesToFrontEnd(backendRoles);

      expect(result.customRoles).toEqual([
        {
          schemaId: "hospital",
          role: "nurse",
          users: ["nurse@example.com"],
          tables: ["Patient", "Doctor"],
          _rowId: { schemaId: "hospital", role: "nurse" },
          _rowIdString: "hospital-nurse",
        },
      ]);
      expect(result.permissions).toEqual({
        "hospital-nurse": [patientTablePermission, doctorTablePermission],
      });
    });

    it("keys permissions per schema and role", () => {
      const backendRoles: BackendCustomRole[] = [
        {
          schemaId: "hospital",
          role: "nurse",
          users: [],
          permissions: [patientTablePermission],
        },
        {
          schemaId: "clinic",
          role: "nurse",
          users: [],
          permissions: [doctorTablePermission],
        },
      ];

      const result = mapBackendCustomRolesToFrontEnd(backendRoles);

      expect(result.customRoles).toHaveLength(2);
      expect(result.permissions).toEqual({
        "hospital-nurse": [patientTablePermission],
        "clinic-nurse": [doctorTablePermission],
      });
    });

    it("handles roles without permissions", () => {
      const backendRoles = [
        { schemaId: "hospital", role: "visitor", users: [] },
      ] as unknown as BackendCustomRole[];

      const result = mapBackendCustomRolesToFrontEnd(backendRoles);

      expect(result.customRoles[0]?.tables).toEqual([]);
      expect(result.permissions).toEqual({ "hospital-visitor": [] });
    });
  });

  describe("isValidPassword", () => {
    it("accepts matching passwords of at least 8 characters", () => {
      expect(isValidPassword("password", "password")).toBe(true);
    });

    it("rejects passwords shorter than 8 characters", () => {
      expect(isValidPassword("passwor", "passwor")).toBe(false);
    });

    it("rejects passwords that do not match", () => {
      expect(isValidPassword("password1", "password2")).toBe(false);
    });

    it("rejects empty passwords", () => {
      expect(isValidPassword("", "")).toBe(false);
    });
  });

  describe("getPasswordError", () => {
    it("is empty while no password is entered", () => {
      expect(getPasswordError("")).toBe("");
    });

    it("reports a password shorter than 8 characters", () => {
      expect(getPasswordError("passwor")).toBe(
        "Password must be at least 8 characters"
      );
    });

    it("accepts a password of 8 characters", () => {
      expect(getPasswordError("password")).toBe("");
    });
  });

  describe("getRepeatPasswordError", () => {
    it("is empty while the repeat is not entered", () => {
      expect(getRepeatPasswordError("password", "")).toBe("");
    });

    it("reports a repeat that does not match", () => {
      expect(getRepeatPasswordError("password", "passwor")).toBe(
        "Passwords do not match"
      );
    });

    it("accepts a matching repeat", () => {
      expect(getRepeatPasswordError("password", "password")).toBe("");
    });
  });

  describe("isSystemRole", () => {
    it("recognises system roles", () => {
      expect(isSystemRole("Viewer")).toBe(true);
      expect(isSystemRole("Member")).toBe(true);
    });

    it("treats other roles as custom", () => {
      expect(isSystemRole("Cardiologist")).toBe(false);
    });
  });

  describe("getAdminErrorMessage", () => {
    it("uses the message of a failed mutation", () => {
      expect(
        getAdminErrorMessage(
          new Error("Role 'Surgeon' doesn't exist"),
          "fallback"
        )
      ).toBe("Role 'Surgeon' doesn't exist");
    });

    it("uses the graphql error of a failed request", () => {
      const error = new FetchError("[POST] /api/graphql: 400");
      Object.assign(error, {
        response: { _data: { errors: [{ message: "Schema 'x' unknown" }] } },
      });
      expect(getAdminErrorMessage(error, "fallback")).toBe(
        "Schema 'x' unknown"
      );
    });

    it("falls back for a request without graphql errors", () => {
      expect(
        getAdminErrorMessage(
          new FetchError("[POST] /api/graphql: 500"),
          "fallback"
        )
      ).toBe("fallback");
    });
  });

  describe("mapBackendUserToUser", () => {
    it("maps a backend user to a frontend user", () => {
      const backendUsers: BackendUser[] = [
        {
          email: "doctor@example.com",
          enabled: true,
          settings: [{ key: "access-tokens", value: "token1,token2" }],
          roles: [
            { schemaId: "hospital", role: "Viewer" },
            { schemaId: "clinic", role: "Editor" },
          ],
        },
      ];

      expect(mapBackendUserToUser(backendUsers)).toEqual([
        {
          email: "doctor@example.com",
          enabled: true,
          roles: ["hospital (Viewer)", "clinic (Editor)"],
          tokens: ["token1", "token2"],
          _rowId: { email: "doctor@example.com" },
          _rowIdString: "doctor@example.com",
        },
      ]);
    });

    it("returns no roles when the user has none", () => {
      const backendUsers: BackendUser[] = [
        { email: "patient@example.com", enabled: false, settings: [] },
      ];

      const [user] = mapBackendUserToUser(backendUsers);

      expect(user?.roles).toEqual([]);
      expect(user?.enabled).toBe(false);
    });

    it("returns no tokens when the user has no access-tokens setting", () => {
      const backendUsers: BackendUser[] = [
        {
          email: "patient@example.com",
          enabled: true,
          settings: [{ key: "theme", value: "dark" }],
        },
      ];

      expect(mapBackendUserToUser(backendUsers)[0]?.tokens).toEqual([]);
    });
  });
});
