import { onBeforeUnmount, onMounted, watch, type Ref } from "vue";

type StyleKey =
  | "display"
  | "gridTemplateColumns"
  | "paddingLeft"
  | "paddingRight";

export function useFullWidth(
  pageEl: Ref<HTMLElement | undefined>,
  enabled: Ref<boolean>
) {
  let restore: (() => void) | undefined;
  function apply() {
    restore?.();
    restore = undefined;
    if (!enabled.value || !pageEl.value) return;
    const undo: (() => void)[] = [];
    const set = (
      el: HTMLElement | null | undefined,
      key: StyleKey,
      value: string
    ) => {
      if (!el) return;
      const before = el.style[key];
      el.style[key] = value;
      undo.push(() => (el.style[key] = before));
    };
    const stories: HTMLElement[] = [];
    for (
      let el = pageEl.value.closest<HTMLElement>(".px-12");
      el;
      el = el.parentElement?.closest<HTMLElement>(".px-12") ?? null
    ) {
      stories.push(el);
    }
    for (const story of stories) {
      set(story, "paddingLeft", "0.5rem");
      set(story, "paddingRight", "0.5rem");
      set(story.querySelector<HTMLElement>(":scope > h1"), "display", "none");
    }
    const shell = stories.at(-1)?.parentElement;
    set(shell, "gridTemplateColumns", "minmax(0, 1fr)");
    set(shell?.querySelector<HTMLElement>(":scope > aside"), "display", "none");
    restore = () => undo.forEach((fn) => fn());
  }
  onMounted(apply);
  watch(enabled, apply);
  onBeforeUnmount(() => restore?.());
}
