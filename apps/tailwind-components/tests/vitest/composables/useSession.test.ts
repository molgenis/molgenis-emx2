import { mockNuxtImport } from "@nuxt/test-utils/runtime";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ref } from "vue";

const useStateMock = vi.fn();
const useAsyncDataMock = vi.fn();
const fetchMock = vi.fn();

mockNuxtImport("useState", () => vi.fn((key, init) => useStateMock(key, init)));
mockNuxtImport("useAsyncData", () => vi.fn(() => useAsyncDataMock()));
vi.stubGlobal("$fetch", fetchMock);

import { useSession } from "../../../app/composables/useSession";

function sessionDetails(email: string, admin: boolean) {
  return { data: { _session: { email, admin, token: "abc123" } } };
}

function mockSessionDetails(email: string, admin: boolean) {
  useAsyncDataMock.mockResolvedValueOnce({
    data: ref(sessionDetails(email, admin)),
    error: ref(null),
    pending: ref(false),
  });
}

describe("useSession", () => {
  beforeEach(() => {
    vi.resetAllMocks();
    useStateMock.mockImplementation((key, init) => ref(init()));
  });

  it("should fetch the session details if the session is empty", async () => {
    mockSessionDetails("test@test.com", true);

    const session = await useSession();

    expect(session.isAdmin.value).toBe(true);
    expect(session.session.value).toEqual({
      email: "test@test.com",
      admin: true,
      token: "abc123",
    });
  });

  it("should not fetch the session details again if the session is loaded", async () => {
    const loaded = ref({ email: "user@test.com", admin: false });
    useStateMock.mockReturnValue(loaded);

    const session = await useSession();

    expect(useAsyncDataMock).not.toHaveBeenCalled();
    expect(session.session.value).toBe(loaded.value);
    expect(session.isAdmin.value).toBe(false);
  });

  it("should load the session of the new user on reload", async () => {
    mockSessionDetails("anonymous", false);
    fetchMock.mockResolvedValueOnce(sessionDetails("user@test.com", false));

    const session = await useSession();
    await session.reload();

    expect(session.session.value?.email).toBe("user@test.com");
  });

  it("should detect that the session timed out when the backend has another user", async () => {
    mockSessionDetails("user@test.com", false);
    fetchMock.mockResolvedValueOnce(sessionDetails("anonymous", false));

    const session = await useSession();

    expect(await session.hasSessionTimeout()).toBe(true);
  });

  it("should not detect a session time out when the backend has the same user", async () => {
    mockSessionDetails("user@test.com", false);
    fetchMock.mockResolvedValueOnce(sessionDetails("user@test.com", false));

    const session = await useSession();

    expect(await session.hasSessionTimeout()).toBe(false);
  });
});
