#!/usr/bin/env python3
"""Reverse the conditions of a class one at a time, and list those whose reversal the given tests do not notice.

Run after ant compile, with a class relative to org.helioviewer.jhv and the names of tests as run_tests.py prints them:
    run_mutations.py source.RasterSource RasterSourceTest
    run_mutations.py event.SWEKSession "EventCacheTest groups" "EventCacheTest downloads"
Only lines that the tests execute are changed. A listed condition is not always a gap: some reversals change nothing.
"""

import argparse
from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
import os
from pathlib import Path
import random
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import jacoco
from harness import DEFAULT_JOBS, JavaTests, ROOT, run_job, test_environment
from run_tests import DEFAULT_SUITES, suite_jobs


# The job in a home of its own, with a folder ahead of its classpath.
def variant(job, home, folder=None):
    home.mkdir(parents=True)
    old = next(argument.split("=", 1)[1] for argument in job.command if argument.startswith("-Duser.home="))
    command = [argument.replace(old, str(home)) for argument in job.command]
    if folder:
        index = command.index("-cp") + 1
        command[index] = str(folder) + os.pathsep + command[index]
    return replace(job, command=command, timeout=60)


def covered_lines(record, class_name, work):
    jacoco.report(record, "--xml", work / "coverage.xml")
    package, _, name = ("org/helioviewer/jhv/" + class_name.replace(".", "/")).rpartition("/")
    for element in ET.parse(work / "coverage.xml").getroot().iter("package"):
        if element.get("name") == package:
            for source in element.findall("sourcefile"):
                if source.get("name") == name + ".java":
                    return [line.get("nr") for line in source.findall("line") if int(line.get("ci"))]
    return []


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("class_name", metavar="class")
    parser.add_argument("tests", nargs="+")
    parser.add_argument("--limit", type=int, default=100, help="conditions to try, chosen at random (default: %(default)s)")
    parser.add_argument("--jobs", type=int, default=DEFAULT_JOBS)
    args = parser.parse_args()
    env = test_environment()
    with tempfile.TemporaryDirectory(prefix="jhv-mutation-") as temporary:
        work = Path(temporary)
        java = JavaTests(work)
        jobs = {job.name: job for job in suite_jobs(java, [suite for suite in DEFAULT_SUITES if suite != "maintenance"])}
        unknown = [test for test in args.tests if test not in jobs]
        if unknown:
            parser.error("no such test: " + ", ".join(unknown) + "; there are " + ", ".join(jobs))
        jobs = [jobs[test] for test in args.tests]
        record = work / "jacoco.exec"
        for job in jobs:
            output, error, _ = run_job(variant(job, work / "coverage" / job.name), jacoco.environment(env, record))
            if error:
                print(output)
                parser.error(f"{job.name} fails without any change: {error}")
        lines = covered_lines(record, args.class_name, work)
        if not lines:
            parser.error("the tests do not execute " + args.class_name)

        class_file = ROOT / "bin/org/helioviewer/jhv" / (args.class_name.replace(".", "/") + ".class")
        mutants = []
        for file in [class_file, *sorted(class_file.parent.glob(class_file.stem + "$*.class"))]:
            result = subprocess.run(["java", "-cp", java.classpath(), str(Path(__file__).with_name("Mutate.java")), str(file), str(work / "mutants"), ",".join(lines)],
                                    check=True, stdout=subprocess.PIPE, text=True)
            mutants.extend(line.split("\t") for line in result.stdout.splitlines())
        total = len(mutants)
        if total > args.limit:
            mutants = random.Random(1).sample(mutants, args.limit)

        def noticed(mutant):
            folder = Path(mutant[0])
            return any(run_job(variant(job, work / "homes" / folder.name / job.name, folder), env)[1] for job in jobs)

        with ThreadPoolExecutor(args.jobs) as pool:
            missed = [mutant[1] for mutant, found in zip(mutants, pool.map(noticed, mutants)) if not found]
    print(f"{args.class_name}: {len(mutants) - len(missed)} of {len(mutants)} reversed conditions noticed ({total} on executed lines)")
    for place in sorted(missed):
        print("  not noticed: " + place)


if __name__ == "__main__":
    main()
