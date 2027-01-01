import { reactive, ref } from "vue";
import type { IFieldNode } from "../utils/dashboard/dimensionNodes";

export function useFieldsTreeState() {
  return {
    term: ref(""),
    scrollTop: ref(0),
    loaded: reactive<Record<string, IFieldNode[]>>({}),
    failed: reactive<Record<string, string>>({}),
    expanded: reactive<Record<string, boolean>>({ "/": true }),
    revealed: reactive<Record<string, boolean>>({}),
  };
}

export type FieldsTreeState = ReturnType<typeof useFieldsTreeState>;
