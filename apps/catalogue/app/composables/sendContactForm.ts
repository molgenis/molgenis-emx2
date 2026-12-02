import { useSchema } from "#imports";
import type { IContactFormData } from "../../interfaces/types";

export const sendContactForm = (formData: IContactFormData) => {
  const schema = useSchema();
  return $fetch(`/${schema}/api/message/`, {
    method: "POST",
    body: formData,
  });
};
