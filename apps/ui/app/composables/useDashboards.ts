import { computed, ref, watch, type Ref } from "vue";
import fetchGraphql from "../../../tailwind-components/app/composables/fetchGraphql";
import { errorToMessage } from "../../../tailwind-components/app/utils/errorToMessage";
import { canManageSchema } from "../../../tailwind-components/app/utils/schemaPermissions";
import type {
  DashboardState,
  DashboardSavedState,
  IDashboardDraft,
  ISavedDashboard,
} from "../../../tailwind-components/types/dashboard";
import {
  dashboardSetting,
  parseDashboards,
  refuseName,
  sameState,
  settingKey,
  visibleDashboards,
} from "../util/dashboard";

interface IWho {
  admin: Ref<boolean>;
  roles: Ref<string[]>;
  schemaRoles: Ref<string[]>;
}

interface IPlan {
  change?: ISavedDashboard;
  drop?: string;
  after?: () => void;
}

const READ_SETTINGS = "{_settings{key value}}";

export function useDashboards(
  schema: string,
  state: Ref<DashboardState>,
  who: IWho
) {
  const all = ref<ISavedDashboard[]>([]);
  const loaded = ref(false);
  const failure = ref<string | null>(null);
  const retired = ref<string | null>(null);
  let latestRead = 0;

  watch(
    () => state.value.dashboard,
    (name) => {
      if (name !== retired.value) retired.value = null;
    },
    { flush: "sync" }
  );

  const canManage = computed(() =>
    canManageSchema(who.admin.value, who.roles.value)
  );
  const visible = computed(() =>
    canManage.value
      ? all.value
      : visibleDashboards(all.value, who.admin.value, who.roles.value)
  );
  const opened = computed(
    () =>
      visible.value.find(({ name }) => name === state.value.dashboard) ?? null
  );
  const unchanged = computed(
    () => opened.value !== null && sameState(opened.value.state, pageState())
  );

  const pageState = (): DashboardSavedState => ({
    root: state.value.root,
    panels: state.value.panels,
  });

  async function read(): Promise<ISavedDashboard[]> {
    const data = await fetchGraphql(schema, READ_SETTINGS, {});
    return parseDashboards(data._settings);
  }

  async function load() {
    const mine = ++latestRead;
    try {
      const fresh = await read();
      if (mine !== latestRead) return;
      all.value = fresh;
    } catch (reason) {
      console.error(`Could not read the saved dashboards of ${schema}`, reason);
      failure.value = "Could not read the saved dashboards. Reload the page.";
      return;
    }
    if (loaded.value) return;
    loaded.value = true;
    const name = state.value.dashboard;
    if (name && state.value.panels.length === 0) open(name);
  }

  function open(name: string) {
    const found = visible.value.find((entry) => entry.name === name);
    if (!found) return;
    failure.value = null;
    state.value = { ...found.state, dashboard: found.name };
  }

  async function send({ change, drop }: IPlan) {
    const declared = [];
    const calls = [];
    const variables: Record<string, unknown> = {};
    if (change) {
      declared.push("$change:[MolgenisSettingsInput]");
      calls.push("change(settings:$change){message}");
      variables.change = [dashboardSetting(change)];
    }
    if (drop !== undefined) {
      declared.push("$drop:[DropSettingsInput]");
      calls.push("drop(settings:$drop){message}");
      variables.drop = [{ key: settingKey(drop) }];
    }
    await fetchGraphql(
      schema,
      `mutation(${declared.join(",")}){${calls.join(" ")}}`,
      variables
    );
  }

  async function commit(
    plan: (fresh: ISavedDashboard[]) => IPlan | string,
    failed: string
  ): Promise<string | null> {
    failure.value = null;
    latestRead++;
    try {
      const fresh = await read();
      all.value = fresh;
      const next = plan(fresh);
      if (typeof next === "string") return next;
      await send(next);
      const written = next.change;
      all.value = fresh
        .filter(({ name }) => name !== next.drop && name !== written?.name)
        .concat(written ? [written] : []);
      next.after?.();
      return null;
    } catch (reason) {
      console.error(failed, reason);
      const server = errorToMessage(
        reason instanceof Error ? reason.cause : undefined,
        ""
      );
      const text = server ? `${failed} ${server}` : failed;
      failure.value = text;
      await load();
      return text;
    }
  }

  const gone = (name: string) =>
    `The dashboard ${name} no longer exists. Use Save as to save it again.`;

  async function saveAs({ name, role }: IDashboardDraft) {
    const wanted = name.trim();
    return commit(
      (fresh) =>
        refuseName(wanted, fresh, null) ?? {
          change: { name: wanted, role, state: pageState() },
          after: () => {
            state.value = { ...state.value, dashboard: wanted };
          },
        },
      "Could not save the dashboard. Try again."
    );
  }

  async function save() {
    const name = opened.value?.name;
    if (name === undefined) return;
    const refusal = await commit((fresh) => {
      const current = fresh.find((entry) => entry.name === name);
      return current
        ? { change: { ...current, state: pageState() } }
        : gone(name);
    }, "Could not save the dashboard. Try again.");
    if (refusal) failure.value = refusal;
  }

  async function rename({ name, role }: IDashboardDraft) {
    const old = opened.value?.name;
    if (old === undefined) return null;
    const wanted = name.trim();
    return commit((fresh) => {
      const current = fresh.find((entry) => entry.name === old);
      if (!current) return gone(old);
      return (
        refuseName(wanted, fresh, old) ?? {
          change: { ...current, name: wanted, role },
          drop: wanted === old ? undefined : old,
          after: () => {
            if (wanted !== old) retired.value = old;
            state.value = { ...state.value, dashboard: wanted };
          },
        }
      );
    }, "Could not rename the dashboard. Try again.");
  }

  async function remove() {
    const name = opened.value?.name;
    if (name === undefined) return;
    await commit(
      () => ({
        drop: name,
        after: () => {
          retired.value = name;
          state.value = { ...state.value, dashboard: null };
        },
      }),
      "Could not delete the dashboard. Try again."
    );
  }

  const bar = computed(() => {
    const missing = state.value.dashboard;
    return {
      names: visible.value
        .map(({ name }) => name)
        .sort((a, b) => a.localeCompare(b)),
      scopes: canManage.value
        ? Object.fromEntries(
            visible.value.flatMap(({ name, role }) =>
              role ? [[name, role]] : []
            )
          )
        : {},
      opened: opened.value?.name ?? null,
      role: opened.value?.role ?? null,
      changed: canManage.value && opened.value !== null && !unchanged.value,
      canManage: canManage.value,
      roles: who.schemaRoles.value,
      losing:
        state.value.panels.length > 0 && !unchanged.value
          ? state.value.panels.length
          : 0,
      message:
        failure.value ??
        (loaded.value && missing && !opened.value && missing !== retired.value
          ? `No saved dashboard named ${missing}`
          : null),
      open,
      save,
      saveAs,
      rename,
      remove,
    };
  });

  return { bar, load };
}
