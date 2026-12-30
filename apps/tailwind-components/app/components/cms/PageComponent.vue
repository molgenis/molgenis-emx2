<script setup lang="ts">
import { ref, computed, watch } from "vue";
import { hideAllPoppers } from "floating-vue";
import { useDebounceFn } from "@vueuse/core";

import Paragraph from "./paragraph/Paragraph.vue";

import EditableHeader from "./header/EditableHeader.vue";
import EditableSection from "./section/EditableSection.vue";
import EditableHeading from "./heading/EditableHeading.vue";
import EditableParagraph from "./paragraph/EditableParagraph.vue";
import EditableImage from "./image/EditableImage.vue";
import EditableOrderedList from "./lists/EditableOrderedList.vue";
import EditableUnorderedList from "./lists/EditableUnorderedList.vue";
import EditableFileDownloadItem from "./FileDownloadItem/EditableFileDownloadItem.vue";
import EditableFileDownload from "./FileDownload/EditableFileDownload.vue";
import EditableNavigationCard from "./navigationCard/EditableNavigationCard.vue";
import EditableColumnChart from "./columnChart/EditableColumnChart.vue";
import EditableButton from "./button/EditableButton.vue";
import EditableDataHighlights from "./dataHighlights/EditableDataHighlights.vue";
import EditablePieChart from "./pieChart/EditablePieChart.vue";
import EditableDashboard from "./dashboard/EditableDashboard.vue";

import EditModal from "../form/EditModal.vue";

import { updateCMSfield, randomId } from "../../utils/cms";
import { deleteBlock, deleteComponent } from "../../utils/cms/delete";
import { addComponent, addBlock } from "../../utils/cms/add.ts";
import { fullReorder } from "../../utils/cms/order.ts";
import {
  moveComponentUp,
  moveBlockUp,
  moveComponentDown,
  moveBlockDown,
} from "../../utils/cms/move";

import type { IFile } from "../../../types/cms";
import type { IPageComponent } from "../../../types/CmsComponents";
import type { ITableMetaData } from "../../../../metadata-utils/src";

const props = withDefaults(
  defineProps<{
    component: IPageComponent;
    orderId: string;
    order?: number;
    componentType: string;
    mg_tableclass: string;
    metadata?: ITableMetaData[];
    isEditable?: boolean;
    parent: string;
    page: string;
  }>(),
  {
    isEditable: false,
    order: 0,
  }
);

const emit = defineEmits(["updatePage", "dragging", "savingStatus"]);

const componentDisplayName = computed<string>(() => {
  return asSingularName(componentMetadata.value?.name as string) as string;
});
const showEditModal = ref<boolean>(false);
const showDeleteModal = ref<boolean>(false);
const currentlyDeleting = ref<boolean>(false);
const sourceItems =
  props.component?.orderedItems || props.component?.unorderedItems || [];
const cachedListItems = ref<string[]>([...sourceItems]);

const currentlySaving = ref<boolean>(false);
const editingIsEnabled = computed<boolean>(() => {
  return props.isEditable && componentMetadata.value !== undefined;
});

const schemaTableName = ref<string>(
  props.mg_tableclass.split(".")[1] as string
);

const formComponentData = computed<IPageComponent>(() => props.component);
const componentMetadata = computed<ITableMetaData | undefined>(() => {
  if (props.metadata) {
    return props.metadata.filter(
      (table) => table.name === schemaTableName.value
    )[0] as ITableMetaData;
  }
  return undefined;
});

// An undefined constant hides the field and keeps a state older than the component's out of the save.
const formConstants = computed(() =>
  props.mg_tableclass.endsWith(".Dashboards")
    ? { dashboardState: undefined }
    : undefined
);

// this is required to flatten the File type and preserve the component-image link
const headerComponentImage = ref<IFile>();
function setHeaderComponentImage() {
  if (
    props.mg_tableclass.endsWith(".Headers") &&
    Object.keys(formComponentData.value).includes("backgroundImage")
  ) {
    headerComponentImage.value = formComponentData.value.backgroundImage.image;
    formComponentData.value.backgroundImage = {
      id: formComponentData.value.backgroundImage.id,
    };
  }
}

setHeaderComponentImage();
watch(
  () => formComponentData.value,
  () => setHeaderComponentImage()
);

function onDelete() {
  showDeleteModal.value = true;
}

async function doDelete(): Promise<void> {
  currentlyDeleting.value = true;
  if (props.componentType === "Component") {
    await deleteComponent(
      componentMetadata.value?.schemaId || "",
      props.component.id,
      props.orderId,
      props.parent,
      true,
      props.mg_tableclass
    );
  } else {
    await deleteBlock(
      componentMetadata.value?.schemaId || "",
      props.component.id,
      props.orderId,
      props.parent
    );
  }
  currentlyDeleting.value = false;
  showDeleteModal.value = false;
  hideAllPoppers();
  emit("updatePage");
}

async function handleMoveEvent(action: "up" | "down" | "grab" | "release") {
  if (action === "grab" || action === "release") {
    emit("dragging", {
      dragging: action === "grab",
      componentType: props.componentType,
      componentName: schemaTableName.value,
      action: "move",
      moveOrderId: props.orderId,
      parentId: props.parent,
    });
    return;
  }
  debouncedUpdateText.flush();
  await pendingWrite;
  if (action === "up") {
    if (props.componentType === "Component") {
      await moveComponentUp(
        componentMetadata.value?.schemaId || "",
        props.orderId,
        props.order,
        props.parent,
        props.page
      );
    } else {
      await moveBlockUp(
        componentMetadata.value?.schemaId || "",
        props.orderId,
        props.order,
        props.parent
      );
    }
    emit("updatePage");
  }
  if (action === "down") {
    if (props.componentType === "Component") {
      await moveComponentDown(
        componentMetadata.value?.schemaId || "",
        props.orderId,
        props.order,
        props.parent,
        props.page
      );
    } else {
      await moveBlockDown(
        componentMetadata.value?.schemaId || "",
        props.orderId,
        props.order,
        props.parent
      );
    }
    emit("updatePage");
  }
  hideAllPoppers();
}

function onShowEdit() {
  showEditModal.value = true;
  hideAllPoppers();
}

function onEdited() {
  showEditModal.value = false;
  hideAllPoppers();
  emit("updatePage");
}

async function onAdd(type: "Block" | "Component") {
  const schemaId = componentMetadata.value?.schemaId as string;
  const newComponent = props.component.id.split("-")[0] as string;
  const newId = newComponent + "-" + randomId();
  if (type === "Block") {
    await addBlock(
      schemaId,
      newId,
      props.parent,
      props.order + 1,
      newComponent
    );
  } else {
    await addComponent(
      schemaId,
      newId,
      props.parent,
      props.order + 1,
      newComponent
    );
    await fullReorder(schemaId, props.parent, "Block");
  }
  emit("updatePage");
}

function asSingularName(value: string | undefined): string | undefined {
  if (value && value !== "" && value.toLowerCase().endsWith("s")) {
    return value.slice(0, value.length - 1).toLowerCase();
  }
  return value;
}

const debouncedUpdateText = useDebounceFn(
  async (text: string | string[], field: string) => {
    // regular expression used to capitalize first letter of each word and remove the spaces
    await updateCMSfield(
      componentMetadata.value?.schemaId || "",
      schemaTableName.value?.replace(/\s+(.)/g, (_, char) =>
        char.toUpperCase()
      ),
      props.component.id,
      text,
      field
    );
    emit("updatePage");
    emit("savingStatus", { state: false, component: props.component.id });
  },
  1000
);

let pendingWrite: Promise<void> = Promise.resolve();

function updateText(text: string | string[], field: string = "text") {
  emit("savingStatus", { state: true, component: props.component.id });
  pendingWrite = debouncedUpdateText(text, field).catch((error) =>
    console.error(`Could not save ${field} of ${props.component.id}`, error)
  );
}

function updateListItems(item: { key: number; text: string }, field: string) {
  emit("savingStatus", { state: true, component: props.component.id });
  cachedListItems.value[item.key] = item.text;
  updateText(cachedListItems.value, field);
}

function inlineSave() {
  debouncedUpdateText.flush();
}

function setEditComponentModalTitle(value: string, chartType?: string): string {
  const component =
    value === "statistical chart" && chartType ? chartType : value;
  const title = `Edit ${component}`;
  return title;
}
</script>

<template>
  <EditableHeader
    v-if="mg_tableclass.endsWith('.Headers')"
    v-bind="component"
    :image="headerComponentImage"
    :isEditable="editingIsEnabled"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
    @updateTitle="updateText($event, 'title')"
    @updateSubtitle="updateText($event, 'subtitle')"
  />
  <EditableSection
    v-else-if="mg_tableclass.endsWith('.Sections')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd('Block')"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
  >
    <slot></slot>
  </EditableSection>
  <EditableHeading
    v-else-if="mg_tableclass.endsWith('.Headings')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
    @updateText="updateText"
  />
  <EditableParagraph
    v-else-if="mg_tableclass.endsWith('.Paragraphs')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
    @updateText="updateText"
  />
  <EditableImage
    v-else-if="mg_tableclass.endsWith('.Images')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
  />
  <EditableFileDownload
    v-else-if="mg_tableclass.endsWith('.FileLists')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    :schema="componentMetadata?.schemaId || ''"
    @add="onAdd"
    @edit="showEditModal = true"
    @delete="onDelete"
    @move="handleMoveEvent"
    @updatePage="$emit('updatePage')"
  />
  <EditableFileDownloadItem
    v-else-if="mg_tableclass.endsWith('.Files')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="showEditModal = true"
    @delete="onDelete"
    @move="handleMoveEvent"
  />
  <EditableNavigationCard
    v-else-if="mg_tableclass.endsWith('.Navigation cards')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
  />
  <EditableOrderedList
    v-else-if="mg_tableclass.endsWith('.Ordered lists')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
    @updateOrderedItems="updateListItems($event, 'orderedItems')"
    @inlineSave="inlineSave"
  />
  <EditableUnorderedList
    v-else-if="mg_tableclass.endsWith('.Unordered lists')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
    @updateUnorderedItems="updateListItems($event, 'unorderedItems')"
    @inlineSave="inlineSave"
  />
  <EditableColumnChart
    v-else-if="
      mg_tableclass.endsWith('.Statistical charts') &&
      ['Column chart', 'Grouped column chart'].includes(
        component.chartType?.name
      )
    "
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
  />
  <EditablePieChart
    v-else-if="
      mg_tableclass.endsWith('.Statistical charts') &&
      component.chartType.name === 'Pie chart'
    "
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
  />
  <EditableButton
    v-else-if="mg_tableclass.endsWith('.Buttons')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
  />
  <EditableDataHighlights
    v-else-if="mg_tableclass.endsWith('.Data highlights')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
  />
  <EditableDashboard
    v-else-if="mg_tableclass.endsWith('.Dashboards')"
    v-bind="component"
    :isEditable="editingIsEnabled"
    :schema="componentMetadata?.schemaId || ''"
    @add="onAdd"
    @edit="onShowEdit"
    @delete="onDelete"
    @move="handleMoveEvent"
    @updateText="updateText"
  />
  <Paragraph
    v-else
    id="component-does-not-exist-message"
    name="Error"
    :text="`Component ${mg_tableclass} is not yet supported`"
  />
  <EditModal
    v-if="componentMetadata && showEditModal"
    :key="`edit-modal-${componentMetadata.id}`"
    :showButton="false"
    :schemaId="componentMetadata.schemaId"
    :metadata="componentMetadata"
    :formValues="(formComponentData as Record<string,any>)"
    :isInsert="false"
    :constantValues="formConstants"
    :title="
      setEditComponentModalTitle(
        componentDisplayName,
        component.chartType?.name
      )
    "
    @update:updated="onEdited"
    v-model:visible="showEditModal"
  />
  <Modal
    v-model:visible="showDeleteModal"
    :title="`Delete ${componentDisplayName}?`"
    size="medium"
  >
    <div class="p-8 text-title-contrast">
      <p class="mb-1 font-bold">
        Are you sure you want to delete this
        {{ componentDisplayName }}?
      </p>
      <p
        v-if="['Sections'].includes(componentMetadata?.name as string)"
        class="mb-1"
      >
        By deleting this component, all other linked components or files linked
        will be removed.
      </p>
      <p>This action cannot be undone.</p>
    </div>
    <template #footer>
      <menu class="flex items-center justify-end h-[116px]">
        <div class="flex gap-4">
          <Button
            v-if="!currentlyDeleting"
            type="outline"
            @click="showDeleteModal = false"
          >
            Cancel
          </Button>
          <Button
            v-if="!currentlyDeleting"
            icon="trash"
            type="primary"
            @click="doDelete"
          >
            Delete
          </Button>
          <Button v-if="currentlyDeleting" type="primary" disabled>
            Deleting...
          </Button>
        </div>
      </menu>
    </template>
  </Modal>
</template>
