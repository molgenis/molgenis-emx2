<script lang="ts" setup>
import { toStringValue } from "../../../../../tailwind-components/app/utils/typeUtils";
import { ref, computed } from "vue";
import { useRoute } from "vue-router";
import { useHead } from "#app";
import { useAsyncData } from "nuxt/app";

import Container from "../../../../../tailwind-components/app/components/Container.vue";
import SideModal from "../../../../../tailwind-components/app/components/SideModal.vue";
import BreadCrumbs from "../../../../../tailwind-components/app/components/BreadCrumbs.vue";
import PageHeader from "../../../../../tailwind-components/app/components/PageHeader.vue";
import BaseIcon from "../../../../../tailwind-components/app/components/BaseIcon.vue";
import Button from "../../../../../tailwind-components/app/components/Button.vue";
import EditModal from "../../../../../tailwind-components/app/components/form/EditModal.vue";
import Message from "../../../../../tailwind-components/app/components/Message.vue";
import NoResultsMessage from "../../../../../tailwind-components/app/components/text/NoResultsMessage.vue";
import PageSelector from "../../../../../tailwind-components/app/components/cms/gallery/PageSelector.vue";
import PageGalleryCard from "../../../../../tailwind-components/app/components/cms/gallery/PageGalleryCard.vue";

import fetchTableMetadata from "../../../../../tailwind-components/app/composables/fetchTableMetadata";
import fetchTableData from "../../../../../tailwind-components/app/composables/fetchTableData";
import { randomId } from "../../../../../tailwind-components/app/utils/cms";
import { newDeveloperPage } from "../../../../../tailwind-components/app/utils/cms/renderDeveloperPage.ts";

import {
  addBlock,
  addComponent,
} from "../../../../../tailwind-components/app/utils/cms/add.ts";

import { useSchemaPermissions } from "../../../../../tailwind-components/app/composables/useSchemaPermissions";
import { useSession } from "../../../../../tailwind-components/app/composables/useSession";

import type { Crumb } from "../../../../../tailwind-components/types/types";
import type { IContainers } from "../../../../../tailwind-components/types/cms";
import type {
  ICmsPageTypes,
  IDeleteContainerStatus,
} from "../../../../../tailwind-components/types/CmsComponents.js";

const route = useRoute();
const schema = toStringValue(route.params.schema, "schema route parameter");

useHead({ title: `Pages - ${schema} - Molgenis` });

const crumbs: Crumb[] = [
  { label: schema as string, url: `/${schema}` },
  { label: "Pages", url: "" },
];

const formMetadata = ref();
const formValues = ref();
const pageType = defineModel<ICmsPageTypes | undefined>();
const showFormModal = ref<boolean>(false);
const visible = defineModel<boolean>("visible");
const showStatusModal = ref<boolean>(false);
const statusModalMessage = ref<string>();

const { isAdmin } = await useSession();
const { hasRole } = await useSchemaPermissions(schema);
const enableEditing = computed(() => {
  return hasRole("Manager") || isAdmin.value;
});

const { data, refresh, error } = useAsyncData(
  `containers-${schema}`,
  async () => {
    const configurablePageMetadata = await fetchTableMetadata(
      schema,
      "ConfigurablePages"
    );
    const developerPageMetadata = await fetchTableMetadata(
      schema,
      "DeveloperPages"
    );
    const containers = await fetchTableData(schema, "Containers", {
      orderby: { name: "ASC" },
    });

    return {
      configurablePageMetadata: configurablePageMetadata,
      developerPageMetadata: developerPageMetadata,
      containers: containers.rows as unknown as IContainers[],
    };
  }
);

function onCreatePage() {
  visible.value = false;
  formValues.value = null;
  showFormModal.value = false;
  if (pageType.value === "ConfigurablePage") {
    formMetadata.value = data.value?.configurablePageMetadata;
  } else if (pageType.value === "DeveloperPage") {
    formMetadata.value = data.value?.developerPageMetadata;
    const newPage = newDeveloperPage();
    formValues.value = newPage;
  } else {
    return undefined;
  }
  showFormModal.value = true;
}

async function onClose() {
  showFormModal.value = false;
  formMetadata.value = undefined;
  formValues.value = undefined;
  pageType.value = undefined;
  await refresh();
}

async function onAddFormValues(value: IContainers) {
  if (pageType.value === "ConfigurablePage" && value.name) {
    const bannerId = `Header-${randomId()}`;
    const sectionId = `Section-${randomId()}`;
    const headingId = `Heading-${randomId()}`;
    const paragraphId = `Paragraph-${randomId()}`;

    try {
      await addBlock(schema, bannerId, value.name, 0, "Header");
      await addBlock(schema, sectionId, value.name, 1, "Section");
      await addComponent(schema, headingId, sectionId, 0, "Heading");
      await addComponent(schema, paragraphId, sectionId, 1, "Paragraph");

      await onClose();
    } catch (error) {
      const message: string = `Unable to save page:\n${error}`;
      console.error(message);
      throw new Error(message);
    }
  } else {
    await onClose();
  }
}

function openStatusModal(value: IDeleteContainerStatus) {
  if (!value.wasDeleted) {
    showStatusModal.value = true;
    statusModalMessage.value = value.error;
  } else {
    refresh();
  }
}

function closeStatusModal() {
  showStatusModal.value = false;
  statusModalMessage.value = undefined;
}
</script>

<template>
  <Container>
    <PageHeader
      title="Page gallery"
      align="left"
      description="View, manage, and create pages"
    >
      <template #prefix>
        <BreadCrumbs :crumbs="crumbs" align="left" />
      </template>
    </PageHeader>
    <div class="flex pb-7.5 justify-between">
      <div class="w-3/5 xl:w-2/5 2xl:w-1/5" />
      <div class="flex gap-2.5">
        <Button
          v-if="enableEditing"
          id="openAddNewPageDropdown"
          type="outline"
          :aria-expanded="visible"
          aria-haspopup="dialog"
          aria-controls="pageSelectionMenu"
          @click="visible = true"
        >
          Add new page
        </Button>
      </div>
    </div>
    <div
      class="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 flew-wrap justify-start items-center gap-7.5"
      v-if="data?.containers"
    >
      <PageGalleryCard
        v-for="container in data.containers"
        :isEditable="enableEditing"
        :schema="schema"
        :container="container"
        @deleted="openStatusModal($event)"
      />
    </div>
    <div v-else-if="!data?.containers" class="w-full text-center">
      <NoResultsMessage
        label="No pages found. Add a new page to get started."
      />
    </div>
    <div v-else-if="error">
      <Message id="pages-schema-error" :invalid="true">
        {{ error }}
      </Message>
    </div>
  </Container>
  <Modal
    id="pageSelectionMenu"
    v-model:visible="visible"
    max-width="max-w-9/10"
    @closed="onClose"
    title="Create a new page"
  >
    <div class="min-h-0 p-12.5">
      <form @submit.prevent>
        <div class="mb-5 text-title-contrast">
          <legend class="uppercase text-heading-3xl font-display">
            Select a page
          </legend>
          <p>Choose one the following page types</p>
        </div>
        <fieldset class="grid grid-cols-1 md:grid-cols-2 gap-2.5">
          <PageSelector>
            <input
              type="radio"
              id="LandingPageInput"
              value="ConfigurablePage"
              name="pageSelection"
              aria-describedby="LandingPageDefinition"
              class="sr-only"
              v-model="pageType"
            />
            <div class="group">
              <label
                for="LandingPageInput"
                class="block hover:cursor-pointer p-7.5"
              >
                <BaseIcon name="Docs" :width="32" />
                <span class="font-bold">Landing page</span>
                <span class="block" id="LandingPageDefinition">
                  Create a generic page to display general information such as
                  an contact page or a home page.
                </span>
              </label>
            </div>
          </PageSelector>
          <PageSelector>
            <input
              type="radio"
              id="DeveloperPageInput"
              value="DeveloperPage"
              name="pageSelection"
              aria-describedby="DeveloperPageDefinition"
              class="sr-only"
              v-model="pageType"
            />
            <label
              for="DeveloperPageInput"
              class="block p-7.5 hover:cursor-pointer"
            >
              <BaseIcon name="CodeBlocks" :width="32" />
              <span class="font-bold">Developer page</span>
              <span class="block" id="DeveloperPageDefinition">
                Build your own page from scratch using HTML, CSS, and
                JavaScript.
              </span>
            </label>
          </PageSelector>
        </fieldset>
      </form>
    </div>
    <template #footer>
      <div class="flex justify-between items-center flex-none h-modal-footer">
        <ul class="flex items-center justify-end w-full gap-4">
          <li>
            <Button type="primary" @click="onCreatePage"> Create page </Button>
          </li>
        </ul>
      </div>
    </template>
  </Modal>
  <EditModal
    v-if="formMetadata && enableEditing"
    key="edit-modal-configurable-page"
    :showButton="false"
    :schemaId="schema"
    :metadata="formMetadata"
    :formValues="formValues"
    :isInsert="true"
    v-model:visible="showFormModal"
    @update:cancelled="onClose"
    @update:addedFormValues="onAddFormValues"
  >
    <template #header="{ formValues }">
      <EditModalHeader
        v-if="formValues"
        :formValues="formValues"
        :isInsert="true"
        :tableId="formMetadata.id"
        :schemaId="schema"
      />
    </template>
  </EditModal>
  <SideModal
    ref="statusModal"
    type="error"
    :show="showStatusModal"
    :slide-in-right="true"
    :full-screen="false"
    :include-footer="false"
    @close="closeStatusModal"
  >
    <ContentBlockModal
      title="Error"
      class="!bg-invalid text-invalid [&_h2]:text-invalid"
    >
      <p>{{ statusModalMessage }}</p>
    </ContentBlockModal>
  </SideModal>
</template>
