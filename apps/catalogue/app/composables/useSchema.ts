import { useRuntimeConfig } from "#app";
import { resolveSchema } from "../utils/schema";

export function isSpaBuild(): boolean {
  return __IS_SPA__;
}

export function useSchema(): string {
  return resolveSchema(
    isSpaBuild(),
    useRuntimeConfig().public.schema as string,
    import.meta.client ? window.location.pathname : ""
  );
}
