<script setup lang="ts">
import { reactive } from "vue";
import type { IRow } from "../../../../metadata-utils/src/types";
import PartsRecord from "../../components/form/PartsRecord.vue";
import Story from "../../components/Story.vue";
import {
  settingsSampleValues,
  settingsTables,
} from "../../../tests/vitest/fixtures/settingsDefinition";

const values = reactive<IRow>(structuredClone(settingsSampleValues));

const spec = `
## Features
- Form drawn from a table definition, with nested lists (columnType PARTS) at any depth
- List items fold, and can be added, moved and removed

## Test Checklist
- [ ] Add, move and remove an item with the keyboard
- [ ] Open an item, then an item of its submenu
`;
</script>

<template>
  <Story title="PartsRecord" :spec="spec">
    <div class="bg-form p-4">
      <PartsRecord
        :table="settingsTables[0]!"
        :tables="settingsTables"
        :values="values"
      />
    </div>
  </Story>
</template>
