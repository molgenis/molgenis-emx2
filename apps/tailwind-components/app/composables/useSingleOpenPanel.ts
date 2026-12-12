import { ref } from "vue";

export function useSingleOpenPanel<Panel extends string>() {
  const open = ref<Panel>();

  function show(panel: Panel) {
    open.value = panel;
  }

  // SideModal emits close 150 ms after it hides, by which time another panel may be open.
  function close(panel: Panel) {
    if (open.value === panel) open.value = undefined;
  }

  return { open, show, close };
}
