# Hand-built fixture

`source/` is a small synthetic OMOP CDM v5.4 dataset.
It holds four persons, five visits and the facts that make each rule of from-omop fire.
It has no dangling foreign key, so it loads into an OMOP_CDM_V5_4 schema.
The pytest suite and the Java test `OmopFromOmopTest` read the same files.
The rows that break a foreign key are built in the tests.

## Facts and the rule they exercise

| Concept (id)                              | Facts (measurement id)  | What happens                                                                                          |
|-------------------------------------------|-------------------------|-------------------------------------------------------------------------------------------------------|
| Systolic blood pressure (3004249)         | 1, 2, 3, 4, 22          | 1, 2, 3 fit. 4 has another date. 22 is named by the `measurement_event_id` of 23. Column, 2 in subtable |
| Diastolic blood pressure (3012888)        | 5, 6                    | 5 fits, 6 has another date. Exactly half fit, so a column                                              |
| Hematocrit (3009542)                      | 7, 8                    | In two panels with two used concepts each. The lowest panel id, 3000002, wins                          |
| Hemoglobin (3000963)                      | 9, 23                   | 23 carries its own event id and never fits                                                             |
| Heart rate [#/min], (#/min) (3027018, 3027019) | 10, 20, 11         | Both clean to `Heart rate min`, so the second gets its concept id. 20 has another person than its visit |
| Body weight (3033333)                     | 12, 13                  | Unit tie. The lowest fact id wins, so kilogram                                                         |
| Body temperature (3044444)                | 14, 15, 16              | 14 fits, 15 and 16 have another date. Fewer than half fit, so no column                                |
| Oxygen saturation (3016502)               | 17, 18, 19              | 17 and 18 share a visit. 19 fits. No column                                                            |
| Concept 0                                 | 21                      | Never fits                                                                                             |
| Respiratory rate (3024171)                | 24, 25, 26, 27          | 25 is named by `fact_relationship`, 26 by `note`. Column                                               |
| Glucose (3055555)                         | 29                      | No unit, and a datetime that is dropped                                                                |
| Dipstick done (3050000)                   | 28                      | Presence only, so a member of `Measurements`                                                           |

Two observation type concepts (32817 and the 8-digit 44818701) give the multiselects `Observations 32817` and `Observations 44818701`. The longest name, `Observations 44818701`, fits a target name of up to 20 characters, which the tests use as the guaranteed length. The value concept `Alcohol drinking behavior frequency per week` has a long name that the 21-byte limit of a value-concept column cuts to `Alcohol drink`.
The other event tables add a concept-valued column (`Smoking`, observation 4 is named by `episode_event`), a string column (`Occupation`), the multiselects `Conditions`, `Procedures`, `Observations`, `Measurements` and the two `Drugs` multiselects of the two type concepts, a condition named by `cost`, and a device named by `cost`.
The Field concepts are named `measurement.measurement_id` and `observation.observation_id`.

## Persons per filter

The Java test runs each filter on `Person` of the derived schema.

| Filter on the visits of a person                    | Persons |
|-----------------------------------------------------|---------|
| `systolicBloodPressure` between 125 and 200         | 2       |
| `conditions` has `Type 2 diabetes mellitus`         | 1, 2    |
| `smoking` is `Never smoker`                         | 1       |
