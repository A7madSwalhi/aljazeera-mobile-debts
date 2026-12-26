"""Makes the fonts of the PDF reports from the fonts of the frontend.

Java and PDFBox read neither WOFF2 nor a font that is split by language, so the parts of
@fontsource are joined again into one TrueType file for each weight. Not a letter is redrawn.
Needed only when the version of @fontsource changes in frontend/package.json. From the root:

    (cd frontend && npm ci)
    docker run --rm -v "$PWD":/w -w /w python:3-alpine sh -c \\
        "pip install -q fonttools==4.69.1 brotli==1.2.1 && python scripts/make-pdf-fonts.py"

Both fonts have the SIL Open Font License, which allows this and asks for the license beside them.
"""

import pathlib
import shutil
import tempfile

from fontTools.merge import Merger
from fontTools.ttLib import TTFont

SOURCE = pathlib.Path("frontend/node_modules/@fontsource")
TARGET = pathlib.Path("backend/src/main/resources/pdf/fonts")
# The first part has the shaping rules of Arabic
FONTS = {
    "noto-naskh-arabic": ([400, 700], ["arabic", "latin", "latin-ext", "math", "symbols"]),
    "aref-ruqaa": ([700], ["arabic", "latin", "latin-ext"]),
}

for name, (weights, parts) in FONTS.items():
    for weight in weights:
        with tempfile.TemporaryDirectory() as folder:
            files = []
            for part in parts:
                font = TTFont(SOURCE / name / "files" / f"{name}-{part}-{weight}-normal.woff2")
                font.flavor = None
                files.append(f"{folder}/{part}.ttf")
                font.save(files[-1])
            merged = Merger().merge(files)
            # Leaves out three marks of the Quran beyond U+FFFF, which PDFBox warns about each time
            merged["cmap"].tables = [table for table in merged["cmap"].tables if table.format == 4]
            # The same input gives the same file
            merged["head"].created = merged["head"].modified = 0
            merged.recalcTimestamp = False
            merged.save(TARGET / f"{name}-{weight}.ttf")
    shutil.copy(SOURCE / name / "LICENSE", TARGET / f"{name}-LICENSE.txt")
