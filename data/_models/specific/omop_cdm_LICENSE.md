# OMOP CDM model licence

`omop_cdm.csv` is generated from the OHDSI Common Data Model specification, version 5.4.2
(https://github.com/OHDSI/CommonDataModel, tag `v5.4.2`, files `inst/csv/OMOP_CDMv5.4_Table_Level.csv`
and `inst/csv/OMOP_CDMv5.4_Field_Level.csv`).

Copyright (c) Observational Health Data Sciences and Informatics (OHDSI).

The OHDSI Common Data Model is licensed under the Apache License, Version 2.0. You may obtain a copy
of the licence at http://www.apache.org/licenses/LICENSE-2.0.

Unless required by applicable law or agreed to in writing, software distributed under the licence is
distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
implied. See the licence for the specific language governing permissions and limitations.

Changes: table and field names are lowercase, data types are mapped to EMX2 types, and tables
without a primary key get an auto id column named `id`.
