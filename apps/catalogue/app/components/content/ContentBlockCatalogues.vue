<script setup lang="ts">
import type { ICatalogues } from "../../../interfaces/catalogue";
import Table from "../../../../tailwind-components/app/components/Table.vue";
import TableHead from "../../../../tailwind-components/app/components/TableHead.vue";
import TableHeadRow from "../../../../tailwind-components/app/components/TableHeadRow.vue";
import ContentBlock from "../../../../tailwind-components/app/components/content/ContentBlock.vue";
import ContentBlockCatalogue from "./ContentBlockCatalogue.vue";
defineProps<{
  catalogues: ICatalogues[];
  title: string;
  description: string;
}>();
</script>

<template>
  <ContentBlock class="mt-1" :title="title" :description="description">
    <Table>
      <template #head>
        <TableHeadRow>
          <TableHead class="hidden sm:table-cell"></TableHead>
          <TableHead></TableHead>
          <TableHead class="hidden sm:table-cell"></TableHead>
          <TableHead></TableHead>
        </TableHeadRow>
      </template>
      <template #body>
        <ContentBlockCatalogue
          v-for="catalogue in catalogues"
          :key="catalogue.id"
          :catalogue="catalogue"
        />

        <div v-if="catalogues.length == 0" class="flex justify-center pt-3">
          <span class="py-15 text-link">
            No catalogue found with current filters
          </span>
        </div>
      </template>
    </Table>
  </ContentBlock>
</template>
