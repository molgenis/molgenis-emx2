<template>
  <Molgenis v-model="session">
    <div class="bg-white container" :key="JSON.stringify(session)">
      <h1>Up/Download for {{ schema }}</h1>
      <MessageError v-if="error">{{ error }}</MessageError>
      <MessageWarning v-if="warning">{{ warning }}</MessageWarning>
      <MessageSuccess v-if="success">{{ success }}</MessageSuccess>
      <div v-if="taskId" class="pb-3">
        <h4>Progress of current upload:</h4>
        <ul class="fa-ul">
          <Task :taskId="taskId" @taskUpdated="taskUpdated" />
        </ul>
        <ButtonAction v-if="taskDone" @click="done"> Done </ButtonAction>
      </div>
      <div v-else class="pb-3">
        <h4>Upload</h4>
        <MessageWarning v-if="!canUpload">
          You don't have permission to upload data. Might you need to login?
        </MessageWarning>
        <div v-else>
          <p>
            Import and export data (tables) and metadata (schema, settings) in
            bulk.
          </p>
          <div>
            <p>Import data by uploading files in {{ formats }} format.</p>
            <form class="form-inline">
              <InputFile id="updownload-file" v-model="file" />
              <ButtonAction
                @click="upload"
                v-if="file != undefined"
                :disabled="loading"
              >
                Import
              </ButtonAction>
              <Spinner v-if="loading" />
            </form>
            <div v-if="showVcfControls" class="mt-2">
              <div class="form-check">
                <input
                  id="vcf-grch38"
                  v-model="vcfGrch38"
                  type="checkbox"
                  class="form-check-input"
                  :disabled="loading"
                />
                <label for="vcf-grch38" class="form-check-label">
                  The file uses genome build GRCh38
                </label>
                <small class="form-text text-muted">
                  Tick this when the file header does not say so.
                </small>
              </div>
              <div class="form-group">
                <label for="vcf-experiment">Experiment id (optional)</label>
                <input
                  id="vcf-experiment"
                  v-model="vcfExperiment"
                  type="text"
                  class="form-control"
                  :disabled="loading"
                />
              </div>
            </div>
            <br />
          </div>
        </div>
        <div
          v-if="
            session &&
            session.roles &&
            session.roles?.some((r) => r === 'Viewer' || r === 'Aggregator')
          "
        ></div>
        <h4>Download</h4>
        <MessageWarning
          v-if="!session || !session.roles || session.roles.length == 0"
        >
          You don't have permission to download data. Might you need to login?
        </MessageWarning>
        <div v-else>
          <p>Export data by downloading various file formats:</p>
          <div>
            <p>
              Export schema as <a :href="`/${schema}/api/csv`">csv</a> /
              <a :href="`/${schema}/api/json`">json</a> /
              <a :href="`/${schema}/api/yaml`">yaml</a>
            </p>

            <p>
              Export schema+data in one file as
              <a :href="`/${schema}/api/excel`">excel</a> /
              <a :href="`/${schema}/api/zip`">csv.zip</a> /
              <a :href="`/${schema}/api/ttl`">ttl</a> /
              <a :href="`/${schema}/api/jsonld`">jsonld</a>
            </p>

            <div>
              Export schema information:
              <ul>
                <li>
                  Settings: <a :href="`/${schema}/api/csv/settings`">csv</a>
                </li>
                <li v-if="isManagerOrOwner">
                  Members: <a :href="`/${schema}/api/csv/members`">csv</a>
                </li>
                <li v-if="isManagerOrOwner">
                  Changelog:
                  <a :href="`/${schema}/api/csv/changelog?limit=100&offset=0`">
                    csv
                  </a>
                </li>
              </ul>
            </div>

            <p>
              Export the first 1000 rows of every table as
              <a :href="`/${schema}/api/json/_data`">json</a>.
            </p>

            <div v-if="visibleTables?.length" :key="tablesHash">
              Export specific tables (json gives the first 1000 rows, csv and
              excel give all rows):
              <ul>
                <li v-for="table in visibleTables" :key="table.id">
                  {{ table.label }}:
                  <a :href="`/${schema}/api/csv/` + table.id">csv</a> /
                  <a :href="`/${schema}/api/excel/` + table.id">excel</a> /
                  <a :href="`/${schema}/api/json/` + table.id">json</a>
                </li>
              </ul>
            </div>

            <p>
              Note to programmers: the GET endpoints above also accept http POST
              command for updates, and DELETE commands for deletions.
            </p>
          </div>
        </div>
      </div>
    </div>
  </Molgenis>
</template>

<script>
import {
  ButtonAction,
  InputFile,
  MessageError,
  MessageSuccess,
  MessageWarning,
  Molgenis,
  Spinner,
  Task,
} from "molgenis-components";
import { request } from "graphql-request";

const VCF_TABLE_ID = "ObservedVariants";
const VCF_FILE_NAME = /\.vcf(\.gz)?$/i;
const VCF_NO_ANSWER =
  "The server did not send a readable answer, so the load may still be running. Do not load this file again yet: two loads at the same time make duplicates. First check the table Observed variants. When no more rows are added, you can safely load the file again.";

/** Data import tool */
export default {
  components: {
    ButtonAction,
    Spinner,
    InputFile,
    MessageError,
    MessageSuccess,
    MessageWarning,
    Molgenis,
    Task,
  },
  data: function () {
    return {
      session: null,
      schema: null,
      tables: [],
      file: null,
      error: null,
      warning: null,
      success: null,
      loading: false,
      vcfGrch38: false,
      vcfExperiment: "",
      taskId: null,
      taskDone: false,
    };
  },
  computed: {
    vcfOffered() {
      return this.tables.some((table) => table.id === VCF_TABLE_ID);
    },
    showVcfControls() {
      return (
        this.vcfOffered && !!this.file && VCF_FILE_NAME.test(this.file.name)
      );
    },
    formats() {
      return this.vcfOffered
        ? "excel, csv, zip, json, yaml or vcf"
        : "excel, csv, zip, json or yaml";
    },
    canUpload() {
      return (
        this.session?.roles?.includes("Editor") ||
        this.session?.tablePermissions?.some(
          (permission) =>
            permission.canInsert || permission.canUpdate || permission.canDelete
        ) ||
        false
      );
    },
    visibleTables() {
      if (this.session?.roles?.includes("Viewer")) {
        return this.tables;
      } else {
        return this.tables.filter(
          (table) =>
            table.tableType === "ONTOLOGIES" ||
            this.session?.tablePermissions?.some(
              (permission) => permission.id === table.id && permission.canView
            )
        );
      }
    },
    isManagerOrOwner() {
      return this.session?.roles?.includes("Manager");
    },
    tablesHash() {
      if (this.tables) {
        return this.tables.map((table) => table.id).join("-");
      } else {
        return null;
      }
    },
  },
  methods: {
    loadSchema() {
      this.loading = true;
      request("graphql", "{_schema{id,label,tables{id,label,tableType}}}")
        .then((data) => {
          this.schema = data._schema.id;
          this.tables = data._schema.tables;
        })
        .catch((error) => {
          this.error = error.response.errors[0].message;
        })
        .finally((this.loading = false));
    },
    uploadVcf() {
      const parameters = [];
      if (this.vcfGrch38) {
        parameters.push("assembly=GRCh38");
      }
      const experiment = this.vcfExperiment.trim();
      if (experiment) {
        parameters.push(`experiment=${encodeURIComponent(experiment)}`);
      }
      const query = parameters.length ? `?${parameters.join("&")}` : "";
      fetch(`/${this.schema}/api/vcf${query}`, {
        method: "POST",
        body: this.file,
      })
        .then(async (response) => {
          const answer = await response.json().catch(() => null);
          if (response.ok && answer?.message) {
            this.success = answer.message;
          } else if (answer?.errors?.[0]?.message) {
            this.error = answer.errors[0].message;
          } else {
            this.error = VCF_NO_ANSWER;
          }
        })
        .catch((error) => {
          console.error(error);
          this.error = VCF_NO_ANSWER;
        })
        .finally(() => {
          this.file = null;
          this.vcfGrch38 = false;
          this.vcfExperiment = "";
          this.loading = false;
          this.loadSchema();
        });
    },
    upload() {
      this.error = null;
      this.success = null;
      this.loading = true;
      this.taskDone = false;
      if (this.showVcfControls) {
        this.uploadVcf();
        return;
      }
      const splitFileName = this.file.name.split(".");
      const fileName = splitFileName[0];
      const type = splitFileName[splitFileName.length - 1];
      if (["csv", "json", "yaml"].includes(type)) {
        const reader = new FileReader();
        reader.readAsText(this.file);
        reader.onload = () => {
          const url = `/${this.schema}/api/${type}?async=true`;
          const options = {
            method: "POST",
            body: reader.result,
            headers: { fileName: fileName },
          };
          fetch(url, options)
            .then((response) => {
              if (response.ok) {
                response.json().then((response) => {
                  if (response.id) {
                    // if identifier is present it's a task
                    this.taskId = response.id;
                  } else {
                    // it's a regular response
                    this.success = response.message;
                    this.warning = response.warning ? response.warning : null;
                  }
                  this.error = null;
                });
              } else {
                response.json().then((error) => {
                  this.success = null;
                  this.error = error.errors[0].message;
                });
              }
            })
            .catch((error) => {
              this.error = error;
            })
            .finally(() => {
              this.file = null;
              this.loading = false;
              this.loadSchema();
            });
        };
      } else if (["xlsx", "zip"].includes(type)) {
        let formData = new FormData();
        formData.append("file", this.file);
        let url =
          "/" +
          this.schema +
          "/api/" +
          (type === "xlsx" ? "excel" : "zip") +
          "?async=true";
        fetch(url, {
          method: "POST",
          body: formData,
        })
          .then((response) => {
            if (response.ok) {
              response.json().then((task) => {
                this.taskId = task.id;
                this.error = null;
              });
            } else {
              response.json().then((error) => {
                this.success = null;
                this.error = error.errors[0].message;
              });
            }
          })
          .catch((error) => {
            this.error = error;
          })
          .finally(() => {
            this.file = null;
            this.loading = false;
            this.loadSchema();
          });
      } else {
        this.error = "File extension " + type + " not supported";
        this.loading = false;
      }
    },
    taskUpdated(task) {
      if (["COMPLETED", "ERROR"].includes(task.status)) {
        this.taskDone = true;
      }
    },
    done() {
      this.taskId = null;
    },
  },
  watch: {
    session() {
      if (this.session && this.session.roles) {
        this.loadSchema();
      }
    },
  },
};
</script>
