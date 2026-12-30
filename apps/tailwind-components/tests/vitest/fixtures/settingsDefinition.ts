import type { ITableMetaData } from "../../../../metadata-utils/src/types";
import definition from "./settingsDefinition.json";

export const settingsTables = definition.tables as ITableMetaData[];

export const settingsSampleValues = {
  theme: "umcg",
  logo: "https://example.org/logo.svg",
  menu: [
    { label: "Tables", location: "/type test" },
    {
      label: "Link types",
      submenu: [
        {
          label: "Up/Download",
          location: "type test/updownload",
          linkType: "internalPageLink",
        },
        {
          label: "MOLGENIS docs",
          location: "https://molgenis.github.io/molgenis-emx2/",
          linkType: "externalLink",
        },
      ],
    },
  ],
};
