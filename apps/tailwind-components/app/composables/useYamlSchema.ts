import type { editor } from "monaco-editor";
import type { JSONSchema, MonacoYaml } from "monaco-yaml";
import { useMonaco } from "#imports";

export interface LineMarker {
  line: number;
  message: string;
}

const schemas = new Map<string, JSONSchema>();
let monacoYaml: Promise<MonacoYaml> | undefined;

function options() {
  return {
    enableSchemaRequest: false,
    schemas: Array.from(schemas, ([modelUri, schema]) => ({
      uri: `${modelUri}.schema.json`,
      fileMatch: [modelUri],
      schema,
    })),
  };
}

async function start(): Promise<MonacoYaml> {
  const [monaco, { configureMonacoYaml }, { default: YamlWorker }] =
    await Promise.all([
      useMonaco(),
      import("monaco-yaml"),
      import("../workers/yaml.worker.js?worker"),
    ]);
  const environment = self.MonacoEnvironment!;
  const getWorker = environment.getWorker!;
  environment.getWorker = (moduleId, label) =>
    label === "yaml" ? new YamlWorker() : getWorker(moduleId, label);
  // monaco-types is typed against monaco-editor 0.50, the app pins 0.53
  return configureMonacoYaml(
    monaco as unknown as Parameters<typeof configureMonacoYaml>[0],
    options()
  );
}

export async function setYamlSchema(modelUri: string, schema: JSONSchema) {
  // postMessage to the worker cannot clone a Vue proxy
  schemas.set(modelUri, JSON.parse(JSON.stringify(schema)));
  if (monacoYaml) {
    await (await monacoYaml).update(options());
  } else {
    monacoYaml = start();
    await monacoYaml;
  }
}

export async function setLineMarkers(
  model: editor.ITextModel,
  markers: LineMarker[]
) {
  const monaco = await useMonaco();
  monaco.editor.setModelMarkers(
    model,
    "server",
    markers.map(({ line, message }) => ({
      severity: monaco.MarkerSeverity.Error,
      message,
      startLineNumber: line,
      endLineNumber: line,
      startColumn: model.getLineFirstNonWhitespaceColumn(line) || 1,
      endColumn: model.getLineMaxColumn(line),
    }))
  );
}
