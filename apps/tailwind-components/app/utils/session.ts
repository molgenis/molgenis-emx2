import type { ISession } from "../../types/types";

const ANONYMOUS_EMAIL = "anonymous";

export function isSignedInSession(
  session: ISession | null | undefined
): boolean {
  return !!session?.email && session.email !== ANONYMOUS_EMAIL;
}
