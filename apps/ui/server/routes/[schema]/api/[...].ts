import { proxyOriginHeaders } from "../../../../../tailwind-components/server/utils/proxyOriginHeaders";
import { joinURL } from "ufo";
import { createConsola } from "consola";
import { defineEventHandler, readBody, getRouterParam, proxyRequest } from "h3";
import { useRuntimeConfig } from "#imports";
import { pathAfterApi } from "../../../utils/pathAfterApi";

export default defineEventHandler((event) => {
  const config = useRuntimeConfig(event);
  const logger = createConsola({ level: (config.logLevel as number) ?? 3 });
  logger.info("proxy schema api request : ", event.path);
  if (event.method === "GET") {
    readBody(event).then((body) => {
      if (body.query) {
        logger.debug(body.query);
      }
      if (body.variables) {
        logger.debug(body.variables);
      }
    });
  }
  const host: string = config.public.apiBase;
  const schema = getRouterParam(event, "schema") || "";
  const target = joinURL(
    host,
    schema,
    "api",
    pathAfterApi(event._path as string, 1)
  );

  logger.info("to : ", target);

  return proxyRequest(event, target, {
    headers: proxyOriginHeaders(event, target),
  });
});
