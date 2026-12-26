"""Compile Java test classes once and run each in its own JVM and home, several at a time."""

from concurrent.futures import FIRST_COMPLETED, ThreadPoolExecutor, wait
from dataclasses import dataclass
import os
from pathlib import Path
import subprocess
import time


TESTS = Path(__file__).resolve().parent
ROOT = TESTS.parents[1]
DEFAULT_JOBS = os.cpu_count() or 1


@dataclass(frozen=True)
class Job:
    suite: str
    name: str
    command: list
    timeout: int = 120
    after: str | None = None  # Start once the job of this name has finished, whatever its result.


class JavaTests:
    def __init__(self, work, directories=(ROOT / "bin", ROOT / "lib"), compile_options=()):
        self.work = Path(work)
        self.classes = self.work / "classes"
        self.classes.mkdir()
        self.directories = directories
        self.compile_options = compile_options
        self.jars = sorted((ROOT / "lib").rglob("*.jar"))

    def classpath(self, resources=None, without=None):
        jars = [jar for jar in self.jars if not (without and jar.name.startswith(without))]
        return os.pathsep.join(map(str, [*([resources] if resources else []), self.classes, *self.directories, *jars]))

    def compile(self, sources):
        subprocess.run(["javac", *self.compile_options, "-cp", self.classpath(), "-d", str(self.classes), str(TESTS / "TestMain.java"), *map(str, sources)],
                       cwd=ROOT, check=True, timeout=120)

    # name is relative to org.helioviewer.jhv. Jobs share a home only when they name the same one.
    def job(self, suite, name, *args, label=None, home=None, options=(), headless=True, resources=None, without=None,
            timeout=120, after=None):
        label = label or name.rsplit(".", 1)[-1]
        directory = self.work / "homes" / (home or suite + "-" + label.replace(" ", "-"))
        directory.mkdir(parents=True, exist_ok=True)
        return Job(suite, label, [
            "java", "-XX:TieredStopAtLevel=1",  # The tests end before the optimizing compiler pays off.
            "--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=" + str(headless).lower(),
            "-Duser.timezone=UTC", "-Duser.language=en", "-Duser.country=US",
            "-Duser.home=" + str(directory), "-Djava.io.tmpdir=" + str(directory), *options,
            "-cp", self.classpath(resources, without), "org.helioviewer.jhv.TestMain", "org.helioviewer.jhv." + name, *map(str, args),
        ], timeout, after)


# Tests must not reach the SAMP hub of the user.
def test_environment():
    return {name: value for name, value in os.environ.items() if name != "SAMP_HUB"}


def run_job(job, env):
    start = time.monotonic()
    try:
        with subprocess.Popen(job.command, cwd=ROOT, env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT) as process:
            try:
                output, _ = process.communicate(timeout=job.timeout)
                error = "exit status " + str(process.returncode) if process.returncode else None
            except subprocess.TimeoutExpired:
                error = f"no result after {job.timeout} s"
                process.terminate()  # Lets a test end the processes it has started.
                try:
                    output, _ = process.communicate(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                    output, _ = process.communicate()
    except OSError as failure:
        output, error = b"", str(failure)
    return output.decode("utf-8", "replace"), error, time.monotonic() - start


# Prints one line per job, and the output of those that fail. Returns the failed jobs.
def run_jobs(jobs, env, workers=DEFAULT_JOBS, verbose=False):
    waiting, running, finished, failed = list(jobs), {}, set(), []
    with ThreadPoolExecutor(workers) as pool:
        while waiting or running:
            ready = [job for job in waiting if job.after is None or (job.suite, job.after) in finished]
            if not ready and not running:
                raise ValueError("Jobs wait for a job that is not there: " + ", ".join(job.name for job in waiting))
            for job in ready:
                waiting.remove(job)
                running[pool.submit(run_job, job, env)] = job
            for future in wait(running, return_when=FIRST_COMPLETED).done:
                job = running.pop(future)
                output, error, seconds = future.result()
                finished.add((job.suite, job.name))
                print(f"{'FAIL' if error else 'PASS'}: {job.suite}: {job.name} ({seconds:.1f}s)" + (": " + error if error else ""), flush=True)
                if error or verbose:
                    print("".join("    " + line + "\n" for line in output.splitlines()), end="", flush=True)
                if error:
                    failed.append(job)
    return failed
