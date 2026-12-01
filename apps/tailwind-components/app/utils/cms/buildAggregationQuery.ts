interface IBuildAggregationQueryProps {
  table: string;
  column?: string;
  method: string;
}

interface IAggregationQueryResultProps extends IBuildAggregationQueryProps {
  filter?: string;
  url: string;
}

interface IBuildAggregationQueryReturn {
  query: string;
  gqlTableName: string;
  gqlBodyIsNested: boolean;
}

export function buildAggregationQuery({
  table,
  column,
  method = "count",
}: IBuildAggregationQueryProps): IBuildAggregationQueryReturn {
  const gqlTable = `${table}_agg`;
  const output: IBuildAggregationQueryReturn = {
    query: "",
    gqlTableName: gqlTable,
    gqlBodyIsNested: false,
  };

  let body = "";

  if (["_sum", "avg", "min", "max"].includes(method)) {
    output.gqlBodyIsNested = true;
    body = `${method} {
            ${column}
        }`;
  } else {
    body += "count";
  }

  output.query = `query getAggregation($filter: ${table}Filter) {
        ${table}_agg(filter: $filter) {
            ${body}
        }
    }`;

  return output;
}

export async function getAggregationQueryResult({
  url,
  table,
  column,
  filter,
  method = "count",
}: IAggregationQueryResultProps): Promise<string> {
  const queryInfo = buildAggregationQuery({
    table: table,
    column: column,
    method: method,
  });

  let queryResult: string = "N/A";

  try {
    const queryFilter = filter ? JSON.parse(filter) : {};

    const response = (await $fetch(url, {
      method: "POST",
      body: {
        query: queryInfo.query,
        variables: { filter: queryFilter },
      },
    })) as unknown as Record<string, any>;

    if (response?.errors) {
      throw new Error(response.errors[0].message || response.errors);
    }

    if (response.data) {
      const data = response.data;
      const tableData = data[queryInfo.gqlTableName];
      const result = tableData[method];

      if (queryInfo.gqlBodyIsNested) {
        const resultAsFloat = parseFloat(result[column as string]);
        queryResult = new Intl.NumberFormat("en-GB", {
          maximumFractionDigits: 2,
        }).format(resultAsFloat);
      } else {
        queryResult = result;
      }
    }
  } catch (error) {
    queryResult = "error";
    console.error("Unable to run query", error);
  }

  return queryResult;
}
