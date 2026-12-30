"""A module for workflows: which version of CGMES does a study contain?

To make your own module, copy this file. Change DESCRIPTION, QUERY and the function "check".
"""
# [impl->dsn~example-modules~1]
import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import Request, urlopen

NMM = os.environ.get("NMM_URL", "http://localhost:8080")
HOST = os.environ.get("HOST", "127.0.0.1")
PORT = int(os.environ.get("PORT", "8084"))
TIMEOUT = float(os.environ.get("TIMEOUT", "60"))  # seconds for one query
LARGEST_REQUEST = int(os.environ.get("LARGEST_REQUEST", "1000000"))  # bytes

DESCRIPTION = {"title": "Version of CGMES", "version": "1", "functions": ["CHECK"], "parameters": []}

# Each model has a header, and the header names the profiles of the model.
QUERY = """
PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#>
PREFIX dcterms: <http://purl.org/dc/terms/>
SELECT DISTINCT ?profile WHERE {
  GRAPH ?graph { ?model md:Model.profile|dcterms:conformsTo ?profile }
}"""
CGMES_3_0 = "http://iec.ch/TC57/ns/CIM/"
CGMES_2_4_15 = "http://entsoe.eu/CIM/"


def check(task):
    profiles = [row["profile"] for row in query(task, QUERY)]
    new = [profile for profile in profiles if profile.startswith(CGMES_3_0)]
    old = [profile for profile in profiles if profile.startswith(CGMES_2_4_15)]
    if new and old:
        return reply("other", "The study contains models of CGMES 3.0 and of CGMES 2.4.15.", new + old)
    if new:
        return reply("cgmes-3.0", "The study contains CGMES 3.0.", new)
    if old:
        return reply("cgmes-2.4.15", "The study contains CGMES 2.4.15.", old)
    return reply("other", "The study contains no model of CGMES 3.0 or 2.4.15.", [])


def reply(answer, text, profiles):
    return {"answer": answer, "text": text, "values": [{"name": "Profiles of CGMES", "value": str(len(profiles)), "unit": None}]}


# The other lines are the same for each module.

def query(task, text, **parameters):
    """Send a query with the SPARQL 1.1 Protocol. The answer has the format SPARQL 1.1 Query Results JSON."""
    address = f"{NMM}/{quote(task['dataset'], safe='')}/sparql?" + urlencode({"commit": task["commit"], **parameters})
    headers = {"Content-Type": "application/sparql-query", "Accept": "application/sparql-results+json"}
    if task.get("key"):
        headers["Cimnemom-Calculation"] = task["key"]
    with urlopen(Request(address, text.encode(), headers), timeout=TIMEOUT) as response:
        rows = json.load(response)["results"]["bindings"]
    return [{name: term["value"] for name, term in row.items()} for row in rows]


def detail(error):
    try:
        with error:
            return json.load(error)["detail"]
    except (KeyError, TypeError, ValueError):
        return f"The query failed with the status {error.code}."


class Handler(BaseHTTPRequestHandler):
    timeout = TIMEOUT

    def do_GET(self):
        if self.path == "/description":
            self.send(200, DESCRIPTION)
        else:
            self.send(404, {"detail": "This address does not exist."})

    def do_POST(self):
        size = int(self.headers.get("Content-Length") or 0)
        if self.path != "/checks" or size > LARGEST_REQUEST:
            self.close_connection = True
            return self.send(404 if self.path != "/checks" else 413, {"detail": "The module does not accept this request."})
        try:
            self.send(200, check(json.loads(self.rfile.read(size))))
        except HTTPError as error:  # The service refused the query. Its answer tells the reason.
            self.send(error.code, {"detail": detail(error)})
        except (KeyError, TypeError, ValueError) as error:
            self.send(400, {"detail": f"The request is not correct: {error!r}"})
        except OSError as error:
            self.send(503, {"detail": f"The NMM service does not answer: {error}"})

    def log_request(self, code="-", size="-"):
        """The check of the container calls the module each 10 seconds. Thus write only the errors."""
        if not str(code).startswith("2"):
            super().log_request(code, size)

    def send(self, status, content):
        body = json.dumps(content).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    ThreadingHTTPServer((HOST, PORT), Handler).serve_forever()
