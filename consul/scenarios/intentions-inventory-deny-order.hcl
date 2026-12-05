Kind = "service-intentions"
Name = "inventory-service"

Sources = [
  {
    Name   = "order-service"
    Action = "deny"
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
