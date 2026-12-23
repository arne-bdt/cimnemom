workspace "Sample System" "Replace this sample with your system." {

    !docs ../arc42
    !adrs ../adr

    model {
        user = person "User" "Works with the system through a client."

        system = softwareSystem "Sample System" "Lets a user continue to work after a short network failure." {
            client = container "Client" "Shows data to the user." "Not decided"
            server = container "Server" "Supplies the service and keeps sessions." "Not decided" {
                api = component "Connection Handler" "Accepts client connections."
                store = component "Session Store" "Keeps session data in memory."
            }
        }

        user -> client "Uses"
        client -> api "Sends requests to" "Not decided"
        api -> store "Reads and writes sessions in"
    }

    views {
        systemContext system "L1-Context" {
            include *
            autolayout lr
        }
        container system "L2-Containers" {
            include *
            autolayout lr
        }
        component server "L3-Server" {
            include *
            autolayout lr
        }
        styles {
            element "Element" {
                color #ffffff
                background #1168bd
            }
            element "Person" {
                shape person
                background #08427b
            }
            element "Component" {
                background #2f6f9f
            }
        }
    }
}
