const IMAGE_EXTENSION = /\.(svg|png|jpg|jpeg|gif|webp|avif)$/i;

import { withCdnURL } from "./withCdnURL";

export function toLogoPath(logoFileName: string, cdnURL?: string): string {
  const fileName = IMAGE_EXTENSION.test(logoFileName)
    ? logoFileName
    : `${logoFileName}.svg`;
  return withCdnURL(`/_nuxt-styles/logos/${fileName}`, cdnURL);
}
