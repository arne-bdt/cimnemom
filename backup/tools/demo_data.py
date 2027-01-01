#!/usr/bin/env python3
"""Make the sample data of the demo from the ReliCapGrid of ENTSO-E.

Usage: python tools/demo_data.py [DIRECTORY]

DIRECTORY contains a clone of https://github.com/entsoe/ReliCapGrid. The default is resources/external_repositories.
The files do not change. The same source always gives the same archives.
"""

import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ARCHIVES = {
    "common": ["commonData/Grid/cimxml/Grid_CommonData_CGM-CD.xml"],
    "grids": [
        "Svedala/Grid/cimxml/*.xml",
        "Belgovia/Grid/cimxml/*.xml",
        # All borders of the two grids. Without them, the grids refer to unknown models.
        "boundaryData/Grid/cimxml/Boundary_Border-Svedala-*.xml",
        "boundaryData/Grid/cimxml/Boundary_Border-*-Belgovia.xml",
    ],
}


def main():
    source = Path(sys.argv[1] if len(sys.argv) > 1 else ROOT / "resources/external_repositories") / "ReliCapGrid"
    for name, patterns in ARCHIVES.items():
        with zipfile.ZipFile(ROOT / f"src/demo/{name}.zip", "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
            for file in sorted({file for pattern in patterns for file in (source / "Instance").glob(pattern)}):
                archive.writestr(zipfile.ZipInfo(file.name), file.read_bytes(), zipfile.ZIP_DEFLATED, 9)
                print(name, file.name)


if __name__ == "__main__":
    main()
