/* eslint-disable */
import * as types from './graphql';
import type { TypedDocumentNode as DocumentNode } from '@graphql-typed-document-node/core';

/**
 * Map of all GraphQL operations in the project.
 *
 * This map has several performance disadvantages:
 * 1. It is not tree-shakeable, so it will include all operations in the project.
 * 2. It is not minifiable, so the string of a GraphQL query will be multiple times inside the bundle.
 * 3. It does not support dead code elimination, so it will add unused operations.
 *
 * Therefore it is highly recommended to use the babel or swc plugin for production.
 * Learn more about it here: https://the-guild.dev/graphql/codegen/plugins/presets/preset-client#reducing-bundle-size
 */
type Documents = {
    "\n  fragment QuoteDetails on QuoteResult {\n    sku\n    totalCents\n    stock {\n      stock\n      latencyMs\n    }\n    price {\n      version\n      latencyMs\n    }\n    shipping {\n      carrier\n      inventoryLatencyMs\n      latencyMs\n    }\n    payment {\n      status\n      latencyMs\n    }\n  }\n": typeof types.QuoteDetailsFragmentDoc,
    "\n  query FederatedTopology($userId: ID!, $sku: String!) {\n    user(id: $userId) {\n      id\n      name\n      tier\n      quote(sku: $sku) {\n        ...QuoteDetails\n      }\n    }\n  }\n": typeof types.FederatedTopologyDocument,
    "\n  query PriceOnly($sku: String!, $scenario: PricingScenario!) {\n    priceOnly(sku: $sku, scenario: $scenario) {\n      version\n      attempt\n      latencyMs\n    }\n  }\n": typeof types.PriceOnlyDocument,
    "\n  query SecurityQuote($sku: String!) {\n    quote(sku: $sku) {\n      ...QuoteDetails\n    }\n  }\n": typeof types.SecurityQuoteDocument,
    "\n  mutation DeleteInventory($sku: String!) {\n    deleteInventory(sku: $sku) {\n      deleted\n      latencyMs\n    }\n  }\n": typeof types.DeleteInventoryDocument,
};
const documents: Documents = {
    "\n  fragment QuoteDetails on QuoteResult {\n    sku\n    totalCents\n    stock {\n      stock\n      latencyMs\n    }\n    price {\n      version\n      latencyMs\n    }\n    shipping {\n      carrier\n      inventoryLatencyMs\n      latencyMs\n    }\n    payment {\n      status\n      latencyMs\n    }\n  }\n": types.QuoteDetailsFragmentDoc,
    "\n  query FederatedTopology($userId: ID!, $sku: String!) {\n    user(id: $userId) {\n      id\n      name\n      tier\n      quote(sku: $sku) {\n        ...QuoteDetails\n      }\n    }\n  }\n": types.FederatedTopologyDocument,
    "\n  query PriceOnly($sku: String!, $scenario: PricingScenario!) {\n    priceOnly(sku: $sku, scenario: $scenario) {\n      version\n      attempt\n      latencyMs\n    }\n  }\n": types.PriceOnlyDocument,
    "\n  query SecurityQuote($sku: String!) {\n    quote(sku: $sku) {\n      ...QuoteDetails\n    }\n  }\n": types.SecurityQuoteDocument,
    "\n  mutation DeleteInventory($sku: String!) {\n    deleteInventory(sku: $sku) {\n      deleted\n      latencyMs\n    }\n  }\n": types.DeleteInventoryDocument,
};

/**
 * The graphql function is used to parse GraphQL queries into a document that can be used by GraphQL clients.
 *
 *
 * @example
 * ```ts
 * const query = graphql(`query GetUser($id: ID!) { user(id: $id) { name } }`);
 * ```
 *
 * The query argument is unknown!
 * Please regenerate the types.
 */
export function graphql(source: string): unknown;

/**
 * The graphql function is used to parse GraphQL queries into a document that can be used by GraphQL clients.
 */
export function graphql(source: "\n  fragment QuoteDetails on QuoteResult {\n    sku\n    totalCents\n    stock {\n      stock\n      latencyMs\n    }\n    price {\n      version\n      latencyMs\n    }\n    shipping {\n      carrier\n      inventoryLatencyMs\n      latencyMs\n    }\n    payment {\n      status\n      latencyMs\n    }\n  }\n"): (typeof documents)["\n  fragment QuoteDetails on QuoteResult {\n    sku\n    totalCents\n    stock {\n      stock\n      latencyMs\n    }\n    price {\n      version\n      latencyMs\n    }\n    shipping {\n      carrier\n      inventoryLatencyMs\n      latencyMs\n    }\n    payment {\n      status\n      latencyMs\n    }\n  }\n"];
/**
 * The graphql function is used to parse GraphQL queries into a document that can be used by GraphQL clients.
 */
export function graphql(source: "\n  query FederatedTopology($userId: ID!, $sku: String!) {\n    user(id: $userId) {\n      id\n      name\n      tier\n      quote(sku: $sku) {\n        ...QuoteDetails\n      }\n    }\n  }\n"): (typeof documents)["\n  query FederatedTopology($userId: ID!, $sku: String!) {\n    user(id: $userId) {\n      id\n      name\n      tier\n      quote(sku: $sku) {\n        ...QuoteDetails\n      }\n    }\n  }\n"];
/**
 * The graphql function is used to parse GraphQL queries into a document that can be used by GraphQL clients.
 */
export function graphql(source: "\n  query PriceOnly($sku: String!, $scenario: PricingScenario!) {\n    priceOnly(sku: $sku, scenario: $scenario) {\n      version\n      attempt\n      latencyMs\n    }\n  }\n"): (typeof documents)["\n  query PriceOnly($sku: String!, $scenario: PricingScenario!) {\n    priceOnly(sku: $sku, scenario: $scenario) {\n      version\n      attempt\n      latencyMs\n    }\n  }\n"];
/**
 * The graphql function is used to parse GraphQL queries into a document that can be used by GraphQL clients.
 */
export function graphql(source: "\n  query SecurityQuote($sku: String!) {\n    quote(sku: $sku) {\n      ...QuoteDetails\n    }\n  }\n"): (typeof documents)["\n  query SecurityQuote($sku: String!) {\n    quote(sku: $sku) {\n      ...QuoteDetails\n    }\n  }\n"];
/**
 * The graphql function is used to parse GraphQL queries into a document that can be used by GraphQL clients.
 */
export function graphql(source: "\n  mutation DeleteInventory($sku: String!) {\n    deleteInventory(sku: $sku) {\n      deleted\n      latencyMs\n    }\n  }\n"): (typeof documents)["\n  mutation DeleteInventory($sku: String!) {\n    deleteInventory(sku: $sku) {\n      deleted\n      latencyMs\n    }\n  }\n"];

export function graphql(source: string) {
  return (documents as any)[source] ?? {};
}

export type DocumentType<TDocumentNode extends DocumentNode<any, any>> = TDocumentNode extends DocumentNode<  infer TType,  any>  ? TType  : never;