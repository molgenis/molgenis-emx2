import type { IContactFormData } from "../../interfaces/types";
import { useCatalogueSchema } from "./useCatalogueSchema";

export const sendContactForm = (formData: IContactFormData) => {
  const schema = useCatalogueSchema();
  return $fetch(`/${schema}/api/message/`, {
    method: "POST",
    body: formData,
  });
};
