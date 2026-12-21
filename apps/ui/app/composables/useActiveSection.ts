import { useEventListener } from "@vueuse/core";
import { onMounted, ref, watch, type Ref } from "vue";

const BOTTOM_TOLERANCE_PX = 2;

export function useActiveSection(ids: Ref<string[]>, offsetPx: number) {
  const activeId = ref<string | undefined>(ids.value[0]);
  let pinnedId: string | undefined;
  let pinReached = false;
  let frameRequested = false;

  function isAtBottom(): boolean {
    return (
      window.innerHeight + window.scrollY >=
      document.documentElement.scrollHeight - BOTTOM_TOLERANCE_PX
    );
  }

  function isInViewport(element: HTMLElement | null): boolean {
    if (!element) {
      return false;
    }
    const top = element.getBoundingClientRect().top;
    return top >= 0 && top < window.innerHeight;
  }

  function sectionAtOffset(anchors: HTMLElement[]): string | undefined {
    if (isAtBottom()) {
      return anchors.at(-1)?.id;
    }
    const passed = anchors.filter(
      (anchor) => anchor.getBoundingClientRect().top <= offsetPx
    );
    return (passed.at(-1) ?? anchors[0])?.id;
  }

  function update() {
    frameRequested = false;
    if (pinnedId) {
      const pinned = document.getElementById(pinnedId);
      const visible = isInViewport(pinned);
      pinReached ||= visible;
      if (pinned && (visible || !pinReached)) {
        activeId.value = pinnedId;
        return;
      }
      pinnedId = undefined;
    }
    const anchors = ids.value
      .map((id) => document.getElementById(id))
      .filter((element): element is HTMLElement => element !== null);
    activeId.value = sectionAtOffset(anchors) ?? ids.value[0];
  }

  function scheduleUpdate() {
    if (!frameRequested) {
      frameRequested = true;
      requestAnimationFrame(update);
    }
  }

  function goToSection(id: string) {
    pinnedId = id;
    pinReached = false;
    activeId.value = id;
    document.getElementById(id)?.scrollIntoView({ behavior: "smooth" });
  }

  useEventListener("scroll", scheduleUpdate, { passive: true });
  useEventListener("resize", scheduleUpdate, { passive: true });
  onMounted(scheduleUpdate);
  watch(ids, scheduleUpdate, { flush: "post" });

  return { activeId, goToSection };
}
