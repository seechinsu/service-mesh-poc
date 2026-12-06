import { graphql } from '../gql';

export const QuoteDetailsFragment = graphql(/* GraphQL */ `
  fragment QuoteDetails on QuoteResult {
    sku
    totalCents
    stock {
      stock
      latencyMs
    }
    price {
      version
      latencyMs
    }
    shipping {
      carrier
      inventoryLatencyMs
      latencyMs
    }
    payment {
      status
      latencyMs
    }
  }
`);

export const FederatedTopologyQuery = graphql(/* GraphQL */ `
  query FederatedTopology($userId: ID!, $sku: String!) {
    user(id: $userId) {
      id
      name
      tier
      quote(sku: $sku) {
        ...QuoteDetails
      }
    }
  }
`);

export const PriceOnlyQuery = graphql(/* GraphQL */ `
  query PriceOnly($sku: String!, $scenario: PricingScenario!) {
    priceOnly(sku: $sku, scenario: $scenario) {
      version
      attempt
      latencyMs
    }
  }
`);

export const SecurityQuoteQuery = graphql(/* GraphQL */ `
  query SecurityQuote($sku: String!) {
    quote(sku: $sku) {
      ...QuoteDetails
    }
  }
`);

export const DeleteInventoryMutation = graphql(/* GraphQL */ `
  mutation DeleteInventory($sku: String!) {
    deleteInventory(sku: $sku) {
      deleted
      latencyMs
    }
  }
`);
