Kind = "service-splitter"
Name = "pricing-service"

Splits = [
  {
    Weight        = 80
    Service       = "pricing-service"
    ServiceSubset = "v1"
  },
  {
    Weight        = 20
    Service       = "pricing-service"
    ServiceSubset = "v2"
  }
]
