import { onBeforeUnmount, onMounted, ref, type Ref } from "vue";

export function useStickyPage(pageEl: Ref<HTMLElement | undefined>) {
  const stickyTop = ref(0);
  const released: [HTMLElement, string, string][] = [];
  onMounted(() => {
    stickyTop.value =
      document.querySelector<HTMLElement>("nav.fixed")?.offsetHeight ?? 0;
    for (
      let el = pageEl.value?.parentElement;
      el && el !== document.body;
      el = el.parentElement
    ) {
      const { overflowX, overflowY } = getComputedStyle(el);
      if (/auto|scroll|clip/.test(overflowX + overflowY)) {
        released.push([el, el.style.overflow, el.style.minWidth]);
        el.style.overflow = "visible";
        el.style.minWidth = "0";
      }
    }
  });
  onBeforeUnmount(() =>
    released.forEach(([el, overflow, minWidth]) => {
      el.style.overflow = overflow;
      el.style.minWidth = minWidth;
    })
  );
  return { stickyTop };
}
