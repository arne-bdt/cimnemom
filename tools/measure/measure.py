#!/usr/bin/env python3
"""Measure the core with large data. This needs Docker and the result of "mvn package". Python standard library only.

  python tools/measure/measure.py [OPTIONS] FOLDER CASE [ARGUMENT..] [+ CASE [ARGUMENT..]]..

FOLDER contains the files of large_data.py. The cases use one database, and each one is a new process of Java:

  import DATA GRIDS       import this number of grids from this folder in FOLDER, and save them with one save
  compare DATA            compare the first grid in the database with the complete files in this folder in FOLDER
  read                    the first answer after the start, one value, and SPARQL queries of one hour
  forget                  take the files of the graphs out of the memory of the operating system, as after a start of the computer
  lose                    delete the files of the graphs. The next case makes them again from the database
  study                   make a new study from the imported one
  small NUMBER            write, save and open this number of very small versions
  daily DATA DAYS growing|independent     versions of one EQ with 1,000 changes each day
"""
import argparse
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCHEMAS = ROOT / "backup/tests/nmm/resources/schemas/cgmes-3.0"


def docker(*arguments, **options):
    return subprocess.run(["docker", *map(str, arguments)], check=True, capture_output=True, text=True, **options).stdout.strip()


def database(name):
    """The size, and the processor time since the start"""
    size = docker("exec", name, "psql", "-U", "test", "-Atc", "select pg_database_size('test')")
    usage = docker("exec", name, "cat", "/sys/fs/cgroup/cpu.stat").split()[1]
    return int(size) / 1e6, int(usage) / 1e6


SHELL = {"forget": "for file in /graphs/files/graphs-*; do dd if=$file iflag=nocache count=0 status=none; done", "lose": "rm /graphs/files/graphs-*"}


def run(options, name, case):
    if case[0] in SHELL:
        docker("run", "--rm", "--user", "0", "-v", f"{name}:/graphs", "--entrypoint", "sh", options.image, "-c", SHELL[case[0]])
        return
    java = [f"-Xmx{options.heap}", *options.java, "-cp", "/measure/classes:/measure/lib/*", "io.github.arnebdt.cimnemom.measure.Measure",
            f"jdbc:postgresql://{name}-db/test", "/graphs/files", options.threads, case[0], *(["/schemas"] if case[0] in ("import", "compare", "daily") else []),
            *(f"/data/{word}" if (Path(options.folder) / word).is_dir() else word for word in case[1:])]
    _, before = database(f"{name}-db")
    start = time.monotonic()
    subprocess.run(["docker", "run", "--rm", "--name", f"{name}-java", "--network", name, "--user", "0", "--cpuset-cpus", options.cpus, "-e", "JAVA_TOOL_OPTIONS=",
                    "-v", f"{name}:/graphs", "-v", f"{ROOT}/tools/measure/target:/measure:ro", "-v", f"{SCHEMAS}:/schemas:ro",
                    "-v", f"{Path(options.folder).resolve()}:/data:ro", "-v", f"{Path(options.folder).resolve()}:/out", "--entrypoint", "java", options.image, *map(str, java)],
                   check=True)
    size, after = database(f"{name}-db")
    files = docker("run", "--rm", "-v", f"{name}:/graphs", "postgres:18-alpine", "du", "-sm", "/graphs").split()[0]
    print(f"{time.monotonic() - start:9.1f} s  complete process\n{after - before:9.1f} s  processor time of the database\n"
          f"{size:9.0f} MB database, {files} MB of files", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--threads", default=12, type=int)
    parser.add_argument("--cpus", default="0-11", help="the processors for Java, for example 0-3")
    parser.add_argument("--heap", default="8g")
    parser.add_argument("--java", action="append", default=[], help="an option for Java, for example --java=-XX:StartFlightRecording:filename=/out/import.jfr")
    parser.add_argument("--image", default="eclipse-temurin:25-jre", help="an image with Java 25")
    parser.add_argument("--name", default="measure", help="the start of the names of the containers")
    parser.add_argument("folder")
    parser.add_argument("cases", nargs=argparse.REMAINDER)
    options = parser.parse_args()
    name = options.name
    cases = [case.split() for case in " ".join(options.cases).split(" + ")]
    try:
        docker("network", "create", name)
        docker("volume", "create", name)
        docker("run", "-d", "--name", f"{name}-db", "--network", name, "--shm-size", "1g", "-e", "POSTGRES_USER=test", "-e", "POSTGRES_PASSWORD=test", "postgres:18-alpine",
               "postgres", "-c", "max_connections=300", "-c", "max_wal_size=4GB")
        while subprocess.run(["docker", "exec", f"{name}-db", "pg_isready", "-h", "127.0.0.1", "-U", "test"], capture_output=True).returncode:
            time.sleep(.3)
        for case in cases:
            print(f"== {' '.join(case)}", flush=True)
            run(options, name, case)
    finally:
        for command in (["rm", "-f", "-v", f"{name}-java"], ["rm", "-f", "-v", f"{name}-db"], ["volume", "rm", name], ["network", "rm", name]):
            subprocess.run(["docker", *command], capture_output=True)


if __name__ == "__main__":
    sys.exit(main())
