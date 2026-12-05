Kind = "service-intentions"
Name = "inventory-service"

Sources = [
  {
    Name = "order-service"
    Permissions = [
      {
        Action = "allow"
        HTTP {
          PathExact = "/inventory.InventoryService/GetStock"
          Methods   = ["POST"]
        }
      },
      {
        Action = "deny"
        HTTP {
          PathPrefix = "/"
        }
      }
    ]
  },
  {
    Name = "shipping-service"
    Permissions = [
      {
        Action = "allow"
        HTTP {
          PathExact = "/inventory.InventoryService/GetStock"
          Methods   = ["POST"]
        }
      },
      {
        Action = "deny"
        HTTP {
          PathPrefix = "/"
        }
      }
    ]
  }
]
