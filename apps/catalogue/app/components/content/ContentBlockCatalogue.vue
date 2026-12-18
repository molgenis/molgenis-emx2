<script setup lang="ts">
import { computed } from "vue";
import type { ICatalogues } from "../../../interfaces/catalogue";
import TableRow from "../../../../tailwind-components/app/components/TableRow.vue";
import TableCell from "../../../../tailwind-components/app/components/TableCell.vue";
import BaseIcon from "../../../../tailwind-components/app/components/BaseIcon.vue";

interface IContentBlockCatalogue {
  catalogue: ICatalogues;
}

const props = defineProps<IContentBlockCatalogue>();

const isExternal = computed(
  () =>
    props.catalogue.catalogueType?.name === "external" &&
    !!props.catalogue.website
);

const catalogueLink = computed(() =>
  isExternal.value ? props.catalogue.website! : `/${props.catalogue.id}`
);
</script>

<template>
  <TableRow class="relative">
    <TableCell class="hidden sm:table-cell">
      <div class="items-center flex justify-center w-32 h-12">
        <img
          v-if="catalogue.logo?.url"
          :src="catalogue.logo.url"
          class="h-full object-contain"
          alt=""
        />
      </div>
    </TableCell>
    <TableCell>
      <NuxtLink
        :to="catalogueLink"
        :target="isExternal ? '_blank' : undefined"
        class="text-body-base font-extrabold text-link hover:underline hover:bg-link-hover after:absolute after:inset-0"
      >
        {{ catalogue.acronym || catalogue.id }}
        <span v-if="isExternal" class="sr-only">(opens in a new tab)</span>
      </NuxtLink>
    </TableCell>
    <TableCell class="hidden sm:table-cell text-title-contrast">
      {{ catalogue.name }}
    </TableCell>
    <TableCell>
      <span
        class="flex items-center justify-center w-11 h-11 text-link"
        aria-hidden="true"
      >
        <BaseIcon :name="isExternal ? 'external-link' : 'arrow-right'" />
      </span>
    </TableCell>
  </TableRow>
</template>
