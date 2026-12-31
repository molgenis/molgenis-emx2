import { useRuntimeConfig, useState } from "#app";
import {
  toCells,
  toOrderLines,
  toOrderRow,
  withoutCells,
  type OrderForm,
  type SavedDraft,
  type SubmittableState,
} from "../utils/order";
import { emptyParticipantFilters } from "../utils/participantFilters";
import { useCatalogueFilters } from "./useCatalogueFilters";
import { useSelection } from "./useSelection";

const INSERT_ORDER = `mutation saveOrder($order: [OrderInput], $added: [OrderLineInput]) {
  insert(Order: $order, OrderLine: $added) { message }
}`;

const UPDATE_ORDER = `mutation saveOrder($order: [OrderInput], $added: [OrderLineInput], $removed: [OrderLineInput]) {
  delete(OrderLine: $removed) { message }
  update(Order: $order) { message }
  insert(OrderLine: $added) { message }
}`;

/** Chosen here instead of by the database, to save the order and its lines in one transaction */
function generateOrderNumber() {
  const digits = crypto.getRandomValues(new Uint8Array(8));
  return Array.from(digits, (digit) => digit % 10).join("");
}

function toMultipart(
  query: string,
  order: ReturnType<typeof toOrderRow>,
  lines: object
) {
  const { applicationForm } = order;
  const fileId = `file-${order.orderNumber}`;
  const row = { ...order, applicationForm: applicationForm ? fileId : null };
  const body = new FormData();
  body.append("query", query);
  body.append("variables", JSON.stringify({ order: [row], ...lines }));
  if (applicationForm) {
    body.append(fileId, applicationForm);
  }
  return body;
}

/** Saves the selection and filters of the catalogue as an order of the user */
export function useOrder() {
  const { ordersSchema } = useRuntimeConfig().public;
  const selection = useSelection();
  const { filters, hiddenAssessmentIds } = useCatalogueFilters();
  const draft = useState<SavedDraft | null>("order-draft", () => null);

  function getDraft(user: string) {
    return draft.value?.user === user ? draft.value : null;
  }

  /** Returns the order number */
  async function save(
    form: OrderForm,
    state: SubmittableState,
    user: string
  ): Promise<string> {
    const saved = getDraft(user);
    const today = new Date().toISOString().substring(0, 10);
    const orderNumber = saved?.orderNumber ?? generateOrderNumber();
    const creationDate = saved?.creationDate ?? today;
    const cells = toCells(selection.value);

    const order = toOrderRow({
      ...form,
      orderNumber,
      state,
      user,
      filters: filters.value,
      hiddenAssessmentIds: hiddenAssessmentIds.value,
      creationDate,
      today,
      isUpdate: !!saved,
    });
    const added = withoutCells(cells, saved?.cells ?? []);
    const removed = withoutCells(saved?.cells ?? [], cells);
    await $fetch(`/${ordersSchema}/graphql`, {
      method: "POST",
      body: toMultipart(saved ? UPDATE_ORDER : INSERT_ORDER, order, {
        added: toOrderLines(orderNumber, added),
        ...(saved && { removed: toOrderLines(orderNumber, removed) }),
      }),
    });

    if (state === "Draft") {
      draft.value = { ...form, orderNumber, creationDate, user, cells };
    } else {
      draft.value = null;
      selection.value = {};
      filters.value = emptyParticipantFilters();
      hiddenAssessmentIds.value = [];
    }
    return orderNumber;
  }

  return { getDraft, save };
}
