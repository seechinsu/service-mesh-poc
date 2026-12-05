Kind = "service-router"
Name = "pricing-service"

Routes = [
  {
    Match {
      HTTP {
        PathExact = "/pricing.PricingService/GetControlPrice"
      }
    }
    Destination {
      Service       = "pricing-service"
      ServiceSubset = "v1"
    }
  },
  {
    Match {
      HTTP {
        PathExact = "/pricing.PricingService/GetRetryPrice"
      }
    }
    Destination {
      Service        = "pricing-service"
      ServiceSubset  = "v1"
      RequestTimeout = "2s"
      NumRetries     = 1
      RetryOn        = ["unavailable", "connect-failure"]
    }
  },
  {
    Match {
      HTTP {
        PathExact = "/pricing.PricingService/GetSlowPrice"
      }
    }
    Destination {
      Service        = "pricing-service"
      ServiceSubset  = "v1"
      RequestTimeout = "2s"
    }
  },
  {
    Match {
      HTTP {
        PathExact = "/pricing.PricingService/GetPrice"
        Header = [
          {
            Name  = "x-canary"
            Exact = "true"
          }
        ]
      }
    }
    Destination {
      Service       = "pricing-service"
      ServiceSubset = "v2"
    }
  }
]
