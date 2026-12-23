workspace "cimnemom" "CIM-based Network Model Management." {

    !docs ../arc42
    !adrs ../adr

    model {
        engineer = person "Engineer" "Works with network models."
        reader = person "Reader" "Learns CIM and CGMES."
        tools = softwareSystem "SPARQL and CGMES tools" "Send queries, models and shapes." "External"

        system = softwareSystem "cimnemom" "Manages CIM-based network models and explains them." {
            book = container "Book" "Explains CIM and CGMES with examples that operate in the browser." "VitePress, Comunica, shacl-engine"
            server = container "Server" "Keeps, changes, validates and exchanges versions of network models." "Java, Spring Boot, Apache Jena" {
                web = component "web" "HTTP interfaces, errors and protection from web pages." "Spring MVC"
                query = component "query" "Executes SPARQL queries and updates." "Apache Jena ARQ"
                exchange = component "exchange" "Reads and writes CIMXML." "OpenCGMES"
                version = component "version" "Commits, branches, tags, merges and states." "Apache Jena, RDF Patch"
            }
            data = container "Data directory" "Contains the log and the patches of each dataset." "Files" "Store"
        }

        engineer -> tools "Uses"
        reader -> book "Reads"
        book -> web "Sends queries of the reader, if the reader enters the address" "SPARQL protocol"
        tools -> web "Read and change models" "SPARQL protocols, CIMXML"
        web -> query "Uses"
        web -> exchange "Uses"
        web -> version "Uses"
        query -> version "Reads states, calculates changes"
        exchange -> version "Reads states, calculates changes"
        version -> data "Reads and writes"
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
            element "External" {
                background #686868
            }
            element "Store" {
                shape cylinder
            }
        }
    }
}
