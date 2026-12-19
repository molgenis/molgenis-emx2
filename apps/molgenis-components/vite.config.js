import { defineConfig } from "vite";
import path from "path";
import docTagPlugin from "./docs-plugin.js";
import vue from "@vitejs/plugin-vue";
import { rewriteOrigin } from "../dev-proxy-origin";

const BACKEND_LOCATION =
  process.env.PROXY_API || "https://emx2.dev.molgenis.org";

// basic build conf fo both library and showCase builds
let conf = {
  plugins: [docTagPlugin(), vue()],
  base: "apps/molgenis-components/",
  server: {
    proxy: {
      "/apps/molgenis-components/assets/img/molgenis_logo_white.png": {
        target: BACKEND_LOCATION,
        changeOrigin: true,
        secure: false,
        configure: rewriteOrigin,
      },
      "^/graphql": {
        target: `${BACKEND_LOCATION}/pet store`,
        changeOrigin: true,
        secure: false,
        configure: rewriteOrigin,
      },
      "^/.*/graphql$": {
        target: `${BACKEND_LOCATION}`,
        changeOrigin: true,
        secure: false,
        configure: rewriteOrigin,
      },
      "/apps/central/theme.css": {
        target: `${BACKEND_LOCATION}`,
        changeOrigin: true,
        secure: false,
        configure: rewriteOrigin,
      },
      "^/apps/resources/webfonts/.*": {
        target: `${BACKEND_LOCATION}`,
        changeOrigin: true,
        secure: false,
        configure: rewriteOrigin,
      },
      "^/resources/webfonts/.*": {
        target: `${BACKEND_LOCATION}`,
        changeOrigin: true,
        secure: false,
        configure: rewriteOrigin,
        rewrite: (path) => "/apps" + path,
      },
    },
  },
  test: {
    globals: true,
    environment: "jsdom",
  },
};
// In case the SHOW_CASE flag is not set to 'on' build in library mode ( i.e. lib mode is the default)
if (process.env.SHOW_CASE !== "on") {
  console.log("prod build in library mode");
  conf.build = {
    lib: {
      entry: path.resolve(__dirname, "lib/main.js"),
      name: "MolgenisComponents",
      fileName: (format) => `molgenis-components.${format}.js`,
    },
    rollupOptions: {
      // make sure to externalize deps that shouldn't be bundled
      // into your library
      external: ["vue", "vue-router"],
      output: {
        // Provide global variables to use in the UMD build
        // for externalized deps
        globals: {
          vue: "Vue",
        },
      },
    },
  };
} else {
  console.log("prod build in show case mode");
  conf.build = {
    outDir: "./showCase",
  };

  conf.base = "apps/molgenis-components/";
}

// https://vitejs.dev/config/
export default defineConfig(({ command }) =>
  command === "serve" ? conf : { ...conf, base: "./" }
);
