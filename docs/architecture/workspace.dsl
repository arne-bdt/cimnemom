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
                pages = component "Web interface" "Shows and changes models in the browser." "Svelte, Carbon"
                nweb = component "web" "The HTTP interface. It also sends queries to the store." "Spring MVC"
                access = component "access" "Finds the user, the roles and the permissions of each request." "Spring Security, JDBC"
                context = component "context" "Selects the working data for each request." "Java"
                change = component "change" "Changes data, keeps the headers correct, and manages change sets." "Java, JDBC"
                validation = component "validation" "Validates commits with the rule sets, in the background or before an action." "Java, JDBC"
                move = component "move" "Moves objects between authorities, boundaries and common data." "Java"
                exchange = component "exchange" "Imports and exports CIMXML and other formats." "OpenCGMES"
                register = component "register" "Connects the exchanged models with the commits, and records each exchange." "JDBC"
                cache = component "cache" "Keeps the schemas, profiles and working data of commits in memory." "Java"
                nmodel = component "model" "Graphs and their names, headers, schemas, profiles and rule sets." "OpenCGMES"
                calculation = component "calculation" "Starts calculations in the modules and gives them limited access." "Spring RestClient"
                workflow = component "workflow" "Operates workflows with a permanent state: steps, leases, repetition and cancel." "Java, JDBC"
                settings = component "settings" "Keeps the settings of the users and their defaults." "JDBC"
                storeclient = component "store" "Reads graphs and sends commits." "Spring RestClient"
            }
            store = container "Store" "Keeps each version of RDF datasets and answers SPARQL. It knows nothing about CIM." "Java, Spring Boot, Apache Jena" {
                web = component "web" "HTTP interfaces, errors and SHACL." "Spring MVC, Apache Jena SHACL"
                query = component "query" "Executes SPARQL queries and updates." "Apache Jena ARQ"
                versions = component "VersionStore" "Commits, branches, tags, merges and states in memory." "Apache Jena, OpenCGMES"
                log = component "log" "Reads and writes events, changes and snapshots." "JDBC, Jelly, Zstandard"
            }
            powsybl = container "PowSyBl module" "Calculates power flows, outages and the free capacity. Other modules with the same interface can operate at the same time." "Java, Spring Boot, PowSyBl"
            sparlectra = container "Sparlectra module" "Calculates power flows and outages with a second library. It is optional." "Julia, Sparlectra"
            checks = container "Modules for checks" "Two small modules that answer a question of a workflow. One finds the version of CGMES, the other one the results of a power flow." "Python, Node.js"
            mapupdate = container "Map update" "Gets the background of the map. It operates only when the operator starts it." "Shell, pmtiles"
            converter = container "Converter" "Converts files between CGMES 2.4.15 and 3.0. It operates without the services." "Java"
            login = container "Login service" "Identifies users and programs, and gives them roles. It is optional." "Keycloak"
            data = container "Database" "Contains the events, changes and snapshots of each dataset, the register and the exchange log." "PostgreSQL" "Store"
        }

        engineer -> tools "Uses"
        engineer -> pages "Examines and changes models"
        pages -> nweb "Reads data and sends changes" "HTTP, JSON, SPARQL protocol"
        reader -> book "Reads"
        book -> nweb "Sends queries of the reader, if the reader enters the address" "SPARQL protocol"
        tools -> nweb "Read and change models" "SPARQL protocols, CIMXML"
        engineer -> converter "Converts received files, and files for others" "Command, CIMXML"
        engineer -> login "Logs in"
        login -> accounts "Asks for the user" "OpenID Connect, LDAP"
        nweb -> exchange "Uses"
        nweb -> change "Uses"
        nweb -> validation "Uses"
        nweb -> context "Uses"
        nweb -> access "Uses"
        nweb -> settings "Uses"
        nweb -> move "Uses"
        move -> change "Uses"
        move -> context "Uses"
        move -> access "Uses"
        move -> cache "Uses"
        move -> storeclient "Uses"
        nweb -> calculation "Uses"
        nweb -> workflow "Uses"
        workflow -> calculation "Uses"
        workflow -> validation "Uses"
        workflow -> change "Uses"
        workflow -> context "Uses"
        workflow -> access "Uses"
        workflow -> register "Uses"
        workflow -> storeclient "Uses"
        calculation -> access "Makes keys for the modules"
        calculation -> storeclient "Uses"
        calculation -> powsybl "Starts calculations and reads their status" "HTTP, JSON"
        powsybl -> nweb "Reads the grid and sends the result" "SPARQL protocol, Jelly"
        calculation -> checks "Asks a question of a workflow" "HTTP, JSON"
        checks -> nweb "Read the data of the question" "SPARQL protocol"
        calculation -> sparlectra "Starts calculations and reads their status" "HTTP, JSON"
        sparlectra -> nweb "Reads the grid and sends the result" "SPARQL protocol, Jelly"
        nweb -> storeclient "Uses"
        exchange -> change "Uses"
        exchange -> context "Uses"
        exchange -> register "Uses"
        change -> validation "Uses"
        change -> context "Uses"
        change -> access "Uses"
        change -> register "Uses"
        change -> storeclient "Uses"
        validation -> context "Uses"
        validation -> storeclient "Uses"
        context -> access "Uses"
        context -> cache "Uses"
        context -> register "Uses"
        access -> storeclient "Uses"
        cache -> storeclient "Uses"
        cache -> nmodel "Uses"
        register -> nmodel "Uses"
        access -> login "Gets the user and the roles" "OpenID Connect"
        access -> data "Reads and writes permissions" "SQL"
        change -> data "Reads and writes change sets" "SQL"
        validation -> data "Reads and writes reports" "SQL"
        settings -> data "Reads and writes" "SQL"
        workflow -> data "Reads and writes runs and steps" "SQL"
        register -> data "Reads and writes" "SQL"
        storeclient -> web "Reads graphs, sends commits" "HTTP, SPARQL protocols"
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
