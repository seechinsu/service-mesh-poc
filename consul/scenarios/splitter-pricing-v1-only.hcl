Kind = "service-splitter"
Name = "pricing-service"

Splits = [
  {
    Weight        = 100
    Service       = "pricing-service"
    ServiceSubset = "v1"
  }
]
