// the backend answers 404 for a schema the caller cannot view, anonymous or not
export async function loginTargetForDenied(
  error: unknown,
  pathname: string,
  search: string
): Promise<string | null> {
  if ((error as { statusCode?: number })?.statusCode !== 404) {
    return null;
  }
  const session = await $fetch<{ data: { _session: { email: string } } }>(
    "/api/graphql",
    { method: "POST", body: { query: "{_session{email}}" } }
  );
  if (session.data._session.email !== "anonymous") {
    return null;
  }
  const redirectTo = encodeURIComponent(pathname + search).replaceAll(
    "%2F",
    "/"
  );
  return `/apps/ui/login?redirectTo=${redirectTo}`;
}
