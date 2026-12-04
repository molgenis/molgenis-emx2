# Changelog
## Version 1.7.0

- Handle external servers using older versions of the DataCategories ontology

## Version 1.6.3

- Fix handling of deleted rows linked to withdrawn Collections, Biobanks or Networks

## Version 1.7.0

- Handle external servers using older versions of the DataCategories ontology

## Version 1.6.2

- Update dependencies

## Version 1.6.1

- Fix bug which caused false deletion warnings to be displayed

## Version 1.6.0

- Ensure deletions of Collections, Biobanks and Networks are not published, but turned into withdrawals

## Version 1.5.2

- Fix incompatibility with latest molgenis-emx2-pyclient version

## Version 1.5.1

- Update dependency versions

## Version 1.5.0

- Fill in FDP-related fields upon publishing
- Update dependency versions

## Version 1.4.0

- Add functionality to retrieve external data via file ingest
- Use NationalNodes.data_refresh instead of NationalNodes.dns for determining file type
- Separate staging and publishing steps, remove duplicate staging step

## Version 1.3.1

- Fix incompatibility with latest EMX2 version by providing table name directly to TableMeta object
- Remove network inheritance

## Version 1.3.0

- Assign collection category 'Covid-19' to collections belonging to the COVID-19 network

## Version 1.2.2

- Increase csv module's field size limit

## Version 1.2.1

- Fix incompatibility issue with latest EMX2-pyclient

## Version 1.2.0

- Include publishing of the Services table

## Version 1.1.0

- Include publishing of the Studies table

## Version 1.0.0

- EMX2 version of the Python tooling for a BBMRI Biobank Directory
