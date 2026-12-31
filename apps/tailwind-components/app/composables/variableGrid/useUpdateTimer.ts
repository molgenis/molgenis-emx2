import { nextTick, ref } from "vue";

export function useUpdateTimer() {
  const ms = ref<number>();
  let started = performance.now();

  function mark() {
    started = performance.now();
  }
  async function settle() {
    await nextTick();
    await new Promise<void>((resolve) =>
      requestAnimationFrame(() => resolve())
    );
    ms.value = Math.round(performance.now() - started);
  }

  return { ms, mark, settle };
}
