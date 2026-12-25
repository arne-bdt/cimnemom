workspace "cimnemom" "CIM-based Network Model Management." {

    !docs ../arc42
    !adrs ../adr

    model {
        engineer = person "Engineer" "Works with network models."
        reader = person "Reader" "Learns CIM and CGMES."
        tools = softwareSystem "SPARQL and CGMES tools" "Send queries, models and shapes." "External"
        mapsource = softwareSystem "Protomaps" "Supplies map data of OpenStreetMap." "External"

        accounts = softwareSystem "Sources of accounts" "Google, Microsoft, or a directory with LDAP." "External"

        system = softwareSystem "cimnemom" "Manages CIM-based network models and explains them." {
            book = container "Book" "Explains CIM and CGMES with examples that operate in the browser." "VitePress, Comunica, shacl-engine"
            nmm = container "NMM service" "Manages models, headers and files. It is the address for all clients." "Java, Spring Boot, OpenCGMES" {
                pages = component "Web interface" "Shows models, objects, contexts and histories in the browser, and imports and exports files." "Svelte, Carbon"
                controllers = component "Controllers" "HTTP interfaces. They send reads to the store." "Spring MVC"
                changes = component "ModelChanges" "Updates the information about the working data in each change and in each merge." "Java"
                changesets = component "ChangeSets" "Keeps the change sets with their status, and merges them after the approval." "Java, JDBC"
                contexts = component "Contexts" "Selects the working data for each request." "Java"
                scenarios = component "Scenarios" "Makes a dataset with a copy of the data for a period." "Spring MVC"
                register = component "Register" "Connects the exchanged models with the commits." "JDBC"
                cimxml = component "CimXml" "Reads and writes CIMXML with the schemas of the dataset." "OpenCGMES"
                schemas = component "Schemas" "Reads the schemas of a dataset, and gives names and datatypes to its models." "OpenCGMES"
                users = component "Users" "Finds the user, the roles and the permissions of each request." "Spring Security"
                exchangelog = component "ExchangeLog" "Records each import and export." "JDBC"
                storeclient = component "StoreClient" "Reads graphs and sends commits." "Spring RestClient"
            }
            store = container "Store" "Keeps each version of RDF datasets and answers SPARQL. It knows nothing about CIM." "Java, Spring Boot, Apache Jena" {
                web = component "web" "HTTP interfaces, errors and SHACL." "Spring MVC, Apache Jena SHACL"
                query = component "query" "Executes SPARQL queries and updates." "Apache Jena ARQ"
                versions = component "VersionStore" "Commits, branches, tags, merges and states in memory." "Apache Jena, OpenCGMES"
                log = component "log" "Reads and writes events, changes and snapshots." "JDBC, Jelly, Zstandard"
            }
            mapupdate = container "Map update" "Gets the background of the map. It operates only when the operator starts it." "Shell, pmtiles"
            login = container "Login service" "Identifies users and programs, and gives them roles. It is optional." "Keycloak"
            data = container "Database" "Contains the events, changes and snapshots of each dataset, the register and the exchange log." "PostgreSQL" "Store"
        }

        engineer -> tools "Uses"
        engineer -> pages "Examines models and versions"
        pages -> controllers "Reads data and sends files" "HTTP, JSON, SPARQL protocol"
        reader -> book "Reads"
        book -> controllers "Sends queries of the reader, if the reader enters the address" "SPARQL protocol"
        tools -> controllers "Read and change models" "SPARQL protocols, CIMXML"
        controllers -> changes "Uses"
        controllers -> cimxml "Uses"
        controllers -> schemas "Uses"
        cimxml -> schemas "Uses"
        schemas -> storeclient "Uses"
        controllers -> exchangelog "Uses"
        controllers -> storeclient "Uses"
        controllers -> users "Uses"
        users -> login "Gets the user and the roles" "OpenID Connect"
        users -> data "Reads and writes permissions" "SQL"
        engineer -> login "Logs in"
        login -> accounts "Asks for the user" "OpenID Connect, LDAP"
        controllers -> changesets "Uses"
        changesets -> changes "Uses"
        changesets -> users "Uses"
        changesets -> storeclient "Uses"
        changesets -> data "Reads and writes" "SQL"
        changes -> storeclient "Uses"
        controllers -> contexts "Uses"
        controllers -> register "Uses"
        contexts -> storeclient "Uses"
        controllers -> scenarios "Uses"
        scenarios -> contexts "Uses"
        scenarios -> changes "Uses"
        scenarios -> register "Uses"
        scenarios -> storeclient "Uses"
        contexts -> register "Uses"
        register -> data "Reads and writes" "SQL"
        storeclient -> web "Reads graphs, sends commits" "HTTP, SPARQL protocols"
        exchangelog -> data "Reads and writes" "SQL"
        web -> query "Uses"
        web -> versions "Uses"
        query -> versions "Reads states, calculates changes"
        versions -> log "Uses"
        log -> data "Reads and writes" "SQL"
        mapupdate -> nmm "Writes the map file that this service supplies" "Volume"
        mapupdate -> mapsource "Gets the map of one area" "HTTPS"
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
        component store "L3-Store" {
            include *
            autolayout lr
        }
        component nmm "L3-NMM" {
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
