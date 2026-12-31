# Development Guidelines

## General

### We minimize the use of in-line code comments

Use of in-line code comments should be used sparingly. For example, when citing a source or to explain why a certain mechanism is implemented. For Java, the preferred solution is to split code into separate methods and use Javadoc instead of needing in-line comments (though exceptions can be made when deemed better).

### Whenever possible, we split large code changes into multiple small PRs

To ensure code reviewing stays clear and not too much work, we keep PRs small and split large code changes (whenever possible) over multiple PRs.
One could for example use [stacked pull requests](https://docs.github.com/en/pull-requests/get-started/about-stacked-prs) to achieve this as well. 

### We label review comments as blocking or non-blocking

To make clear what must be resolved before a PR can be merged, we start each review comment with `blocking` or `non-blocking` label:

```
blocking: this query runs without checking the user's permissions.
non-blocking: this method could be split up to make it easier to read.
```

This is inspired by [Conventional Comments](https://conventionalcomments.org/). Following the other rules is up to the reviewer, for example `suggestion (non-blocking): ...`.

## For frontend development

To ensure consistency in the MOLGENIS interfaces, frontend components must follow the same structure. Please follow these guidelines when developing components or creating new ones.

### 1. Component files start with the script

The structure of vue files should start with the `script` element first, and then the `template`. If styles are used in a component, then place them at the end of the file in the `style` block. This follows the common Vue 3 `<script setup>` convention.

```vue
<!-- MyComponent.vue -->
<script setup lang="ts">
...
</script>

<template>...</template>

<style>
...
</style>
```

Note: older apps and code may have deviating orders as they have not all been updated to this convention

### 2. All scripts use composition API and have typescript enabled

We prefer to use the [composition API](https://vuejs.org/api/composition-api-setup.html) for all EMX2 components, and Typescript must be enabled.

```vue
<script setup lang="ts">
import { ref } from "vue";

const count = ref<number>(0);
</script>
```

Make sure the `tsconfig.json` file is available in your app and typescript is enabled in your IDE.

### 3. All typescript interfaces are defined in the component file

Component interfaces should have a clear and unique name.

```vue
<script setup lang="ts">
interface CounterProps {
  count: number;
}

const props = withDefaults(defineProps<CounterProps>(), {
  count: 0,
});
</script>
```

If your interface is used in more than one component, then add it to the `src/types` folder. Rather than storing all interfaces in one large file, save them into themed files. For example, if you have an interface that is used in more than visualization component, then store it in `types/viz.ts`.

Interfaces that describe tables in a schema should not be written by hand. Generate them from the schema instead:

```bash
./gradlew generateTypes --args='<schemaName> <path/to/output.ts>'
```

See [Generate typescript types for an app](dev_apps.md#generate-typescript-types-for-an-app) for details.

### 4. Components are styled using the configured tailwind classes

We would like all components to work any theme. A number of classes are available in the `tailwind.config.js` file. Please use these when building components. For example, suppose you want to style text as an error. Instead of setting the color of the text to `text-red-500`, use the class `text-invalid`.

```diff
- <span class="text-red-500">Error: unable to perform some action</span>
+ <span class="text-invalid">Error: unable to perform some action</span>
```

If a specific style is not available, define it in the `assets/css/main.css` and configure it in the `tailwind.config.js` file.

### 5. All components follow good semantic HTML practices and are built with accessibility in mind

Good semantic html practices covers a lot of areas. In principle, it is important to-

- Use the appropriate HTML elements (e.g., actions are buttons, links are `<a>` elements, etc.)
- Interactive elements are accessible using a mouse and keyboard and mouse support. Hover and focus styles are clearly visible and they provide good visual indication that an element is interactive.
- Elements have sufficient color contrast and are readable in different themes
- Text elements use clear, concise language. It is recommended to avoid using technical jargon in the UI. When writing text, keep in mind that they are two terms: the internal, technical word and the public-facing term.
- Error messages clearly describe the issue and inform users how to resolve it. Do not use phrases such as "Oops! Something went wrong".

There are additional things to consider. Please refer to the [Accessibility guidelines](./dev_accessibility.md) page for more information and instructions on how to review PRs.

### 6. Naming conventions

**Types, interfaces and enums: PascalCase, without an `I` prefix.** Existing names with an `I` prefix do not need to be renamed.

```ts
export type TableRow = { _rowId: string };
interface TableSettings { ... }
```

**Prop and event bindings: camelCase.** Kebab-case only for HTML-native attributes such as `aria-*` and `data-*`.

```vue
<TableEMX2 :schemaId="schemaId" @rowSelected="onRowSelect" />
```

### 7. Refs with a fixed set of values are explicitly typed

When a ref may only hold a restricted set of values, pass those values as a union of string literals in the type argument, instead of relying on type inference:

```ts
const layout = ref<"list" | "grid">("grid");
```

Without the type argument, `ref("grid")` is inferred as `Ref<string>`, so any string can be assigned without a compile error. With the union type, the compiler rejects everything except the listed values — a lightweight alternative to an enum, and the set of allowed values is documented right where the ref is declared.

If the same set of values is used in more than one component, do not repeat the union inline. Define it as a named type in a shared types file and import it, so other components can use it without casting (`as "list" | "grid"`):

```ts
// types/layout.ts
export type Layout = "list" | "grid";

// in the component
const layout = ref<Layout>("grid");
```

When a plain string (for example from a route query or setting) must be narrowed to such a type at runtime, use a type guard or assertion function instead of a cast. See `apps/tailwind-components/app/utils/typeUtils.ts` for examples.

### 8. Vitest file extensions are `.test.ts` and for Playwright files `.spec.ts`

Unit tests, run by Vitest use the `.test.ts` extension.
End-to-end / Integration tests are run by Playwright and use `.spec.ts`.

### Which e2e suites run in CI

CI runs the Playwright suites in the `test-e2e` job of [`.circleci/config.yml`](https://github.com/molgenis/molgenis-emx2/blob/master/.circleci/config.yml). To see what a suite runs against, check `webServer` and `baseURL` in its `playwright.config.ts`. Only the catalogue suite ([`apps/catalogue/playwright.config.ts`](https://github.com/molgenis/molgenis-emx2/blob/master/apps/catalogue/playwright.config.ts)) starts the real SSR server, so use it for changes on the SSR path.

To run a suite locally against the same demo schemas, see [Demo data for the e2e suites](dev_quickstart.md#demo-data-for-the-e2e-suites).

For a test that simulates how visitors really arrive, see [page-renders-for-visitor-from-other-site.spec.ts](https://github.com/molgenis/molgenis-emx2/blob/master/apps/catalogue/tests/page-renders-for-visitor-from-other-site.spec.ts).

### 9. A component pads only inside a border or background it draws

A component adds padding only inside a border or background that it draws itself. It sets no margin on its root element, and no padding on an edge where it draws nothing. The parent sets the space between its children, with `gap`, `space-y` or a grid.

```diff
  <!-- the card: padding inside its own border, no margin -->
- <div class="mt-5 p-12">...</div>
+ <div class="p-5 border rounded-base">...</div>

  <!-- the parent: the space between the cards -->
+ <ul class="grid gap-5">...</ul>
```

A component that follows this rule lines up with its neighbours wherever it is placed. A table header with top padding, for example, sits lower than the field label beside it.

## For java development

### We don't use var

Within our code base we decided to not use the java 'var' syntax but always use explicity typing.

### Test classes are named and placed after what they test

The name of a test class ends with `Test`. We don't use a `Test` prefix or a `Tests` suffix: with the suffix, the name starts with what the test is about, so you find the test by typing that name.

Choose the name and the module from what the test is about:

| The test is about | Name | Module |
|---|---|---|
| One class | `<Class>Test`, in the same package as the class. For example `CsrfFilterTest`. | The module of the class. |
| Schemas, tables, columns or rows, through the `Schema` API | The concept first, then the aspect, so tests about the same concept sort together. For example `TableRenameTest`, not `TestTableRename` or `RenameTableTest`. | `molgenis-emx2-sql`, because it holds the implementation of the `Schema` API. |
| One API, such as GraphQL, CSV or RDF | `<Api>Test` or `<Api><Aspect>Test`. For example `CsvApiTest` and `CsvApiAuthorizationTest`. | The module of that API. If the test needs the running application, put it in `molgenis-emx2-webapi` and extend `ApiTestBase`. |

Don't add new tests to `WebApiSmokeTests`. Put them in the test class of the API instead.

Older tests don't all follow these rules yet; they're not a precedent.

### Test schemas use the name of the test class they are part of
When creating a schema for running tests, use the test class name as schema name. If a test requires multiple schemas, use it as the base and add a suffix:
```java
public class MyClassTest {
  private static final String SCHEMA_NAME = MyClassTest.class.getSimpleName();
  private static final String SCHEMA_NAME_USECASE = SCHEMA_NAME + "_usecase";
  static Database database;

  @BeforeAll
  public static void beforeAll() {
    database.dropCreateSchema(SCHEMA_NAME);
    database.dropCreateSchema(SCHEMA_NAME_USECASE);
  }
}
```

### We don't tear down testing schemas

Any schemas created in tests through `TestDatabaseFactory` aren't removed after the tests are finished.
This to make debugging more easily.
Instead, during a `@BeforeAll`/`@BeforeEach`, the relevant test schema is dropped and created again.

Example:

```java
class MyClassTest {
  private static final String SCHEMA_NAME = MyClassTest.class.getSimpleName();
  private static final String SCHEMA_NAME_LINKED = SCHEMA_NAME + "_linkedSchemaThatMustBeRemovedFirst";
  static Database database;

  @BeforeAll
  public static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME_LINKED); // Add this if needed.
    database.dropCreateSchema(SCHEMA_NAME);
    database.dropCreateSchema(SCHEMA_NAME_LINKED);
  }

  // No `@AfterAll` that removes the schemas!

  @Test
  void testSomething() {
    // Do stuff.
  }
}
```

### We test at the lowest layer that can hold the behaviour

The floor is the `Schema` API.
Below it, package-internal helpers and executors are implementation: a test there breaks on refactors while proving nothing a user can observe.

Two things that look like exceptions and are not.
Reading raw SQL to verify state is fine, the subject is still the Schema-level behaviour.
And where the behaviour is a stored SQL function with no java surface, the SQL is the unit and gets tested directly.

Above the floor, don't repeat yourself: CSV import and the GraphQL `change` mutation each get one test that the payload arrives, not a copy of the rule they share.

### We don't mock

Needing a mock usually means the test sits below the `Schema` API.
Move it up to where a real schema exists rather than mocking the layer beneath.
A few older tests do mock internals; they're the shape we're moving away from, not a precedent.

### We use `requireNonNull` for contructor parameters.
As parameters given to a constructor are usually vital for the functioning of that class, we validate that the parameters given through a constructor are **not** `null`:

```java
import static java.util.Objects.requireNonNull;

public MyClass(MyDep myDep, MyOtherDep myOtherDep) {
	this.myDep = requireNonNull(myDep);
	this.myOtherDep = requireNonNull(myOtherDep);
}
```

### We use templates for log messages
When using a logger, we use templates (and no string concatenation) for variables:
```java
logger.debug("Value [{}] was inserted between [{}] and [{}].", val, below, above);
```

### We use `Objects` for equals/hash

When creating an equals/hash method for a class, we use `Objects` to do so (the generate functionality in IntelliJ IDEA can generate these by selecting the option `java.utils.Objects.equals() and hash() (Java 7 and higher)`).

Example:
```java
  @Override
  public boolean equals(Object o) {
    if (o == null || getClass() != o.getClass()) return false;
    MyClass that = (MyClass) o;
    return Objects.equals(var1, that.var1) && Objects.equals(var2, that.var2);
  }

  @Override
  public int hashCode() {
    return Objects.hash(var1, var2);
  }
```

### When an object is `Closeable`, we use try-with-resources where possible
To reduce accidentally forgetting to close a closable object, we use try-with-resources where possible.

```java
try (FileOutputStream output = new FileOutputStream("filename.txt")) {
  // do stuff
}
```

### If a method can return `null`, it is encouraged to add `@Nullable` or use `Optional` instead
Whenever a method can return `null`, adding `@Nullable` will make it extra clear this is expected behaviour.

Alternatively, one could consider returning an `Optional` object instead of allowing `null` to be returned.

### Exceptions should lead to a (subclass of a) `MolgenisException` or a Javalin exception

Exceptions (such as an `IOException`) should usually at some point lead to a `MolgenisException` (or a subclass of it).
Some exceptions exist, such as API code that should throw one of the Javalin `HttpResponseException` exceptions to ensure a server returns the correct HTTP code.

### We use loggers that corresponds to the class
For logging, we use the following snippet as part of an actual class (replace `MyClass` with the actual class name):
```java
public class MyClass {
  private static final Logger logger = LoggerFactory.getLogger(MyClass.class);
}
```