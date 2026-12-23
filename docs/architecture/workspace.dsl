workspace "cimnemom" "CIM-based Network Model Management." {

    !docs ../arc42
    !adrs ../adr

    model {
        user = person "User" "Works with CIM-based network models."
        system = softwareSystem "cimnemom" "Manages CIM-based network models."

        user -> system "Uses"
    }

    views {
        systemContext system "L1-Context" {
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
        }
    }
}
