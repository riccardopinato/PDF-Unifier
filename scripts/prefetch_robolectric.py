#!/usr/bin/env python3
"""Stage and verify the three Android SDK artifacts required by Robolectric 4.16.1.

Use only official Maven Central over HTTPS. This is a test-only runner-local
repository, not a dependency, artifact, or release publication mechanism.
"""
from __future__ import annotations

import argparse
import hashlib
import re
import tempfile
import time
from http.client import IncompleteRead
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener

BASE = "https://repo.maven.apache.org/maven2"
ARTIFACT = "android-all-instrumented"
VERSIONS = (
    "9-robolectric-4913185-2-i7",
    "14-robolectric-10818077-i7",
    "15-robolectric-13954326-i7",
)
GROUP_PATH = Path("org/robolectric") / ARTIFACT
SHA512_HEX = re.compile(r"[0-9a-fA-F]{128}")
CHUNK = 1024 * 1024
LIMITS = {"pom": CHUNK, "jar": 512 * CHUNK, "sha512": 1024}
ATTEMPTS = 3


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise HTTPError(req.full_url, code, "unexpected Maven redirect", headers, fp)


def download(url: str, destination: Path, limit: int) -> None:
    opener = build_opener(NoRedirect())
    for attempt in range(ATTEMPTS):
        try:
            with opener.open(
                Request(url, headers={"User-Agent": "PDF-Unifier-Robolectric-CI"}),
                timeout=60,
            ) as response, destination.open("wb") as target:
                # Reject redirects even if a future HTTP handler changes behavior.
                if response.geturl() != url:
                    raise ValueError(f"Unexpected URL for {url}")
                declared = response.headers.get("Content-Length")
                if declared is not None and not 0 < int(declared) <= limit:
                    raise ValueError(f"Invalid artifact Content-Length: {url}")
                size = 0
                while chunk := response.read(CHUNK):
                    size += len(chunk)
                    if size > limit:
                        raise ValueError(f"Artifact exceeds size limit: {url}")
                    target.write(chunk)
                if declared is not None and size != int(declared):
                    raise IncompleteRead(b"", int(declared) - size)
                if size == 0:
                    raise ValueError(f"Empty Maven artifact: {url}")
            return
        except HTTPError as exc:
            destination.unlink(missing_ok=True)
            if exc.code not in (408, 429) and not 500 <= exc.code < 600:
                raise
            if attempt == ATTEMPTS - 1:
                raise
        except (URLError, TimeoutError, ConnectionError, IncompleteRead):
            destination.unlink(missing_ok=True)
            if attempt == ATTEMPTS - 1:
                raise
        # Bounded retries for transport errors only, never integrity errors.
        time.sleep(2 ** attempt)


def checksum(path: Path) -> str:
    value = path.read_text(encoding="ascii").strip()
    if not SHA512_HEX.fullmatch(value):
        raise ValueError(f"Invalid SHA-512 sidecar: {path.name}")
    return value.lower()


def verify(path: Path, sidecar: Path) -> None:
    expected = checksum(sidecar)
    with path.open("rb") as source:
        actual = hashlib.file_digest(source, "sha512").hexdigest()
    if path.stat().st_size == 0 or actual != expected:
        raise ValueError(f"SHA-512 mismatch: {path.name}")


def prefetch(repository: Path) -> None:
    repository.mkdir(parents=True, exist_ok=True)
    # Verify all artifacts before exposing any newly downloaded JAR to the JVM.
    with tempfile.TemporaryDirectory(prefix=".robolectric-stage-", dir=repository) as work:
        staging = Path(work)
        staged: list[tuple[Path, Path]] = []
        for version in VERSIONS:
            relative = GROUP_PATH / version
            source_dir = f"{BASE}/{relative.as_posix()}"
            stage_dir = staging / relative
            stage_dir.mkdir(parents=True)
            for extension in ("pom", "jar"):
                name = f"{ARTIFACT}-{version}.{extension}"
                artifact = stage_dir / name
                sidecar = stage_dir / f"{name}.sha512"
                download(f"{source_dir}/{name}.sha512", sidecar, LIMITS["sha512"])
                # Validate the expected digest before downloading the potentially large JAR.
                checksum(sidecar)
                download(f"{source_dir}/{name}", artifact, LIMITS[extension])
                verify(artifact, sidecar)
                staged.extend(
                    ((artifact, repository / relative / name),
                     (sidecar, repository / relative / sidecar.name))
                )
                print(f"Verified Maven SHA-512: {relative.as_posix()}/{name}", flush=True)

        # The test JVM starts only after this step succeeds. Atomic renames on
        # the same filesystem prevent exposing partial files on successful runs.
        for source, destination in staged:
            destination.parent.mkdir(parents=True, exist_ok=True)
            source.replace(destination)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", required=True, type=Path)
    args = parser.parse_args()
    prefetch(args.repository)


if __name__ == "__main__":
    main()
