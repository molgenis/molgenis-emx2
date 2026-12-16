import { mockNuxtImport } from "@nuxt/test-utils/runtime";
import { beforeEach, describe, expect, it, test, vi } from "vitest";
import { ref } from "vue";

const useStateMock = vi.fn();
const useAsyncDataMock = vi.fn();
// only the session details go through useAsyncData, the permissions use $fetch directly
const fetchMock = vi.fn();

mockNuxtImport("useState", () => vi.fn((key, init) => useStateMock(key, init)));
mockNuxtImport("useAsyncData", () => vi.fn(() => useAsyncDataMock()));
vi.stubGlobal("$fetch", fetchMock);

import { useSession } from "../../../app/composables/useSession";

function schemaRolesResponse(
  roles: {
    name: string;
    permissions: { table: string; isRowLevel: boolean }[];
  }[]
) {
  return { data: { _schema: { roles } } };
}

describe("useSession", () => {
  beforeEach(() => {
    vi.resetAllMocks();
    useStateMock.mockImplementation((key, init) => ref(init()));
    fetchMock.mockResolvedValue(schemaRolesResponse([]));
  });

  describe("for non schema path", () => {
    test("should fetch session details if session is empty", async () => {
      useAsyncDataMock.mockResolvedValueOnce({
        data: ref({
          data: {
            _session: {
              email: "test@test.com",
              admin: true,
              token: "abc123",
            },
          },
        }),
        error: ref(null),
        pending: ref(false),
      });

      const session = await useSession();

      expect(session.isAdmin.value).toEqual(true);
      expect(session.session.value).toEqual({
        email: "test@test.com",
        admin: true,
        token: "abc123",
      });
    });
  });

  describe("for schema path", () => {
    function mockSessionDetails(admin: boolean) {
      useAsyncDataMock.mockResolvedValueOnce({
        data: ref({
          data: {
            _session: { email: "user@test.com", admin, token: "123" },
          },
        }),
        error: ref(null),
        pending: ref(false),
      });
    }

    function sessionPermissionsResponse(roles: string[]) {
      return { data: { _session: { roles, tablePermissions: [] } } };
    }

    test("should fetch the roles for the schema", async () => {
      mockSessionDetails(true);
      fetchMock.mockResolvedValueOnce(sessionPermissionsResponse(["Editor"]));

      const session = await useSession();
      await session.loadPermissionsForSchema("abc");

      expect(session.session.value?.roles).toEqual({
        abc: ["Editor"],
      });
    });

    test("should load the row level roles after the roles of the schema", async () => {
      mockSessionDetails(false);
      fetchMock
        .mockResolvedValueOnce(sessionPermissionsResponse(["Manager"]))
        .mockResolvedValueOnce(
          schemaRolesResponse([
            {
              name: "DragonKeeper",
              permissions: [{ table: "Pet", isRowLevel: true }],
            },
            {
              name: "Viewer",
              permissions: [{ table: "Pet", isRowLevel: false }],
            },
          ])
        );

      const session = await useSession();
      await session.loadPermissionsForSchema("abc");

      expect(fetchMock).toHaveBeenCalledWith("/abc/graphql", expect.anything());
      expect(session.getRowLevelRoles("abc")).toEqual(["DragonKeeper"]);
      expect(session.getRowLevelRoles("other")).toEqual([]);
      expect(session.showRolesForTable("abc", "Pet")).toBe(true);
    });

    test("should not fetch the row level roles without owner, manager or admin rights", async () => {
      mockSessionDetails(false);
      fetchMock.mockResolvedValueOnce(sessionPermissionsResponse(["Editor"]));

      const session = await useSession();
      await session.loadPermissionsForSchema("abc");

      expect(session.getRowLevelRoles("abc")).toEqual([]);
      expect(fetchMock).toHaveBeenCalledTimes(1);
    });
  });

  describe("permissions for a non schema path", () => {
    it("should provide no permissions", async () => {
      useAsyncDataMock.mockResolvedValueOnce({
        data: ref({
          data: {
            _session: {
              email: "anonymous",
              admin: false,
              schemas: ["pet store", "catalogue"],
              settings: [],
            },
          },
        }),
        error: ref(null),
        pending: ref(false),
      });

      const session = await useSession();

      expect(session.session.value?.roles).toBeUndefined();
      expect(session.session.value?.tablePermissions).toBeUndefined();
      expect(session.isAdmin.value).toBe(false);
    });

    describe("permissions for a schema path", () => {
      it("should provide permissions for the specified schema and its tables", async () => {
        const sessionResult = {
          data: ref({
            data: {
              _session: {
                email: "anonymous",
                admin: false,
                schemas: ["pet store", "catalogue"],
                settings: [],
              },
            },
          }),
          error: ref(null),
          pending: ref(false),
        };

        const roles = ["Editor", "Viewer"];
        const tablePermissions = [
          {
            id: "Pet",
            name: "Pet",
            canView: true,
            canInsert: false,
            canUpdate: false,
            canDelete: false,
            isRowLevel: false,
          },
        ];
        useAsyncDataMock.mockResolvedValueOnce(sessionResult);
        fetchMock.mockResolvedValueOnce({
          data: { _session: { roles, tablePermissions } },
        });

        const session = await useSession();
        await session.loadPermissionsForSchema("pet store");

        expect(session.session.value?.roles).toEqual({ "pet store": roles });
        expect(session.session.value?.tablePermissions).toEqual({
          "pet store": tablePermissions,
        });
        expect(
          session.getTablePermissionForSession("pet store", "Pet")
        ).toEqual(tablePermissions[0]);
        expect(session.isAdmin.value).toBe(false);
      });
    });
  });
});
