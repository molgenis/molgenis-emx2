import type { IOrganisationRoles } from "../../interfaces/catalogue";

export const organisationName = (o?: IOrganisationRoles | null) =>
  o?.organisation?.name || o?.organisationNotInROR;
