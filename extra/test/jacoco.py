"""JaCoCo for run_tests.py --coverage and the mutation check. Downloaded once to tmp/jacoco, never committed."""

import csv
import hashlib
from pathlib import Path
import subprocess
from urllib.request import urlopen

from harness import ROOT


VERSION = "0.8.14"
JARS = {
    "agent": (f"org.jacoco.agent/{VERSION}/org.jacoco.agent-{VERSION}-runtime.jar", "3fb76eea65f81bd9415202bab34b6571728841dff1ab8e6bbe81adc2e299face"),
    "cli": (f"org.jacoco.cli/{VERSION}/org.jacoco.cli-{VERSION}-nodeps.jar", "811c7f8c6b358c5d68a8973cfa867f6892be7a671b697a4b13c4b447e6daf75c"),
}


def jar(name):
    path, digest = JARS[name]
    file = ROOT / "tmp/jacoco" / Path(path).name
    if not file.exists():
        with urlopen("https://repo1.maven.org/maven2/org/jacoco/" + path, timeout=60) as response:
            content = response.read()
        if hashlib.sha256(content).hexdigest() != digest:
            raise ValueError("Unexpected content of " + path)
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_bytes(content)
    return file


# The java launcher reads this variable, so that also the JVMs started by scripts are recorded.
def environment(env, record):
    return {**env, "JDK_JAVA_OPTIONS": f'"-javaagent:{jar("agent")}=destfile={record},append=true,includes=org.helioviewer.jhv.*"'}


def report(record, *options):
    subprocess.run(["java", "-jar", str(jar("cli")), "report", str(record), "--classfiles", str(ROOT / "bin/org/helioviewer"),
                    "--sourcefiles", str(ROOT / "src"), *map(str, options)], check=True, stdout=subprocess.DEVNULL)


def summary(record, folder):
    folder.mkdir(parents=True, exist_ok=True)
    report(record, "--html", folder, "--csv", folder / "coverage.csv")
    with (folder / "coverage.csv").open() as file:
        rows = list(csv.DictReader(file))
    result = []
    for kind in ("LINE", "BRANCH"):
        covered, missed = (sum(int(row[f"{kind}_{state}"]) for row in rows) for state in ("COVERED", "MISSED"))
        result.append(f"{100 * covered / (covered + missed):.1f}% of {covered + missed} {kind.lower()}{'s' if kind == 'LINE' else 'es'}")
    return f"Covered {', '.join(result)}: {folder / 'index.html'}"
