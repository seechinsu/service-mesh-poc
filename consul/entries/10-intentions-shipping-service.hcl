Kind = "service-intentions"
Name = "shipping-service"

Sources = [
  {
    Name   = "order-service"
    Action = "allow"
  }
]
