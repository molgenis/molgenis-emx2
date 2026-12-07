import { expect, test } from "@nuxt/test-utils/playwright";

const variableKey = {
  name: "abd_circum_sdsWHO_t",
  resource: { id: "ATHLETE" },
  table: { name: "outcome_ath", resource: { id: "ATHLETE" } },
};

function variablePath(parentPath: string, key: object) {
  const keys = encodeURIComponent(JSON.stringify(key));
  return `${parentPath}/variables/abd_circum_sdsWHO_t?keys=${keys}`;
}

for (const parentPath of ["/all", "/all/collections/ATHLETE"]) {
  test(`variable detail page under ${parentPath} shows the format`, async ({
    page,
    goto,
  }) => {
    const response = await goto(variablePath(parentPath, variableKey), {
      waitUntil: "hydration",
    });
    expect(response?.status()).toBe(200);
    await expect(page.getByText("continuous", { exact: true })).toBeVisible();
  });

  test(`unknown variable under ${parentPath} gives a 404`, async ({ goto }) => {
    const unknownKey = { ...variableKey, name: "does_not_exist" };
    const response = await goto(variablePath(parentPath, unknownKey));
    expect(response?.status()).toBe(404);
  });
}
