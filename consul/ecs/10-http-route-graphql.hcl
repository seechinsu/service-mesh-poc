Kind = "http-route"
Name = "graphql-router-route"

Parents = [
  {
    Kind        = "api-gateway"
    Name        = "api-gateway"
    SectionName = "http-listener"
  }
]

Rules = [
  {
    Matches = [
      {
        Path = {
          Match = "prefix"
          Value = "/api/graphql"
        }
      },
      {
        Path = {
          Match = "exact"
          Value = "/health"
        }
      }
    ]
    Services = [
      {
        Name = "graphql-router"
      }
    ]
  }
]
