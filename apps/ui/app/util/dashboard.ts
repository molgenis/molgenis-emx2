import type {
  DashboardSavedState,
  ISavedDashboard,
} from "../../../tailwind-components/types/dashboard";
import { filterMenuForUser } from "../../../tailwind-components/app/composables/useLayoutMenu";
import {
  decodeState,
  encodeState,
} from "../../../tailwind-components/app/utils/dashboard/urlState";

const KEY_PREFIX = "dashboard.";
const MAX_NAME_LENGTH = 100;

export interface ISetting {
  key: string;
  value: string | null;
}

export function parseDashboards(settings: ISetting[]): ISavedDashboard[] {
  return settings
    .filter(({ key }) => key.startsWith(KEY_PREFIX))
    .flatMap(({ key, value }) => {
      const name = key.slice(KEY_PREFIX.length);
      try {
        const { role, state } = JSON.parse(value ?? "");
        const { root, panels } = decodeState({
          root: state.root,
          panels: JSON.stringify(state.panels),
        });
        return [
          {
            name,
            role: typeof role === "string" ? role : null,
            state: { root, panels },
          },
        ];
      } catch (error) {
        console.error(`The saved dashboard ${name} cannot be read`, error);
        return [];
      }
    });
}

export const settingKey = (name: string) => KEY_PREFIX + name;

export function dashboardSetting({
  name,
  role,
  state,
}: ISavedDashboard): ISetting {
  return {
    key: settingKey(name),
    value: JSON.stringify({ role: role ?? undefined, state }),
  };
}

export function visibleDashboards(
  dashboards: ISavedDashboard[],
  admin: boolean,
  roles: string[]
): ISavedDashboard[] {
  const shown = filterMenuForUser(
    dashboards.map(({ name, role }) => ({
      label: name,
      key: name,
      location: "",
      role: role ?? undefined,
    })),
    admin,
    roles
  );
  const names = new Set(shown.map((item) => item.key));
  return dashboards.filter(({ name }) => names.has(name));
}

export function refuseName(
  name: string,
  dashboards: ISavedDashboard[],
  renaming: string | null
): string | null {
  const wanted = name.trim();
  if (wanted === "") return "Enter a name for the dashboard.";
  if (wanted.length > MAX_NAME_LENGTH) {
    return `Use at most ${MAX_NAME_LENGTH} characters in the name.`;
  }
  const taken = dashboards.find(
    (entry) =>
      entry.name.toLowerCase() === wanted.toLowerCase() &&
      entry.name.toLowerCase() !== renaming?.toLowerCase()
  );
  return taken
    ? `A dashboard named ${taken.name} already exists. Pick another name.`
    : null;
}

const encoded = (state: DashboardSavedState) =>
  JSON.stringify(encodeState({}, { ...state, dashboard: null }));

export function sameState(
  a: DashboardSavedState,
  b: DashboardSavedState
): boolean {
  return encoded(a) === encoded(b);
}
