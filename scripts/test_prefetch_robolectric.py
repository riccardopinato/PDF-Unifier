from pathlib import Path
import hashlib
import io
import tempfile
import unittest
from unittest.mock import Mock, patch
from urllib.error import HTTPError

import prefetch_robolectric as subject


class PrefetchRobolectricTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.repo = Path(self.temp.name) / "repository"
        # Fixture tests exercise integrity logic, but synthetic success messages
        # must not be mistaken for real Maven download/verification evidence.
        fixture_output = patch.object(subject, "print", create=True)
        fixture_output.start()
        self.addCleanup(fixture_output.stop)
        self.payloads = {}
        for version in subject.VERSIONS:
            relative = subject.GROUP_PATH / version
            for ext in ("pom", "jar"):
                name = f"{subject.ARTIFACT}-{version}.{ext}"
                url = f"{subject.BASE}/{relative.as_posix()}/{name}"
                data = f"synthetic test fixture {name}".encode()
                self.payloads[url] = data
                self.payloads[url + ".sha512"] = (
                    hashlib.sha512(data).hexdigest() + "\n"
                ).encode()

    def fake_download(self, url, destination, limit):
        data = self.payloads[url]
        self.assertLessEqual(len(data), limit)
        destination.write_bytes(data)

    def test_transport_retries_transient_http_and_truncation(self):
        url = next(iter(self.payloads))
        target = Path(self.temp.name) / "download"
        class Response(io.BytesIO):
            def geturl(self):
                return url
        truncated = Response(b"partial")
        truncated.headers = {"Content-Length": "10"}
        complete = Response(b"verified transfer")
        complete.headers = {"Content-Length": str(len(b"verified transfer"))}
        opener = Mock()
        opener.open.side_effect = [
            HTTPError(url, 503, "temporary", None, None),
            truncated,
            complete,
        ]
        with patch.object(subject, "build_opener", return_value=opener), patch.object(subject.time, "sleep") as sleep:
            subject.download(url, target, 1024)
        self.assertEqual(opener.open.call_count, 3)
        self.assertEqual(sleep.call_count, 2)
        self.assertEqual(target.read_bytes(), b"verified transfer")

    def test_nontransient_http_failure_stops_without_retry(self):
        url = next(iter(self.payloads))
        target = Path(self.temp.name) / "download"
        opener = Mock()
        opener.open.side_effect = HTTPError(url, 404, "missing", None, None)
        with patch.object(subject, "build_opener", return_value=opener), patch.object(subject.time, "sleep") as sleep:
            with self.assertRaises(HTTPError):
                subject.download(url, target, 1024)
        self.assertEqual(opener.open.call_count, 1)
        sleep.assert_not_called()
        self.assertFalse(target.exists())

    def test_redirect_is_rejected(self):
        from urllib.request import Request
        url = next(iter(self.payloads))
        with self.assertRaisesRegex(HTTPError, "unexpected Maven redirect"):
            subject.NoRedirect().redirect_request(
                Request(url), None, 302, "redirect", {}, "https://not-maven.example/file"
            )

    def test_exact_three_versions_and_verified_local_layout(self):
        with patch.object(subject, "download", side_effect=self.fake_download) as fetch:
            subject.prefetch(self.repo)
        # 3 versions × (POM + JAR) × (artifact + digest), no other network URLs.
        self.assertEqual(fetch.call_count, 12)
        self.assertEqual({call.args[0] for call in fetch.call_args_list}, set(self.payloads))
        for url, data in self.payloads.items():
            relative = url.removeprefix(subject.BASE + "/")
            self.assertEqual((self.repo / relative).read_bytes(), data)
        self.assertEqual(len([p for p in self.repo.rglob("*") if p.is_file()]), 12)

    def test_corrupt_last_artifact_does_not_publish_any_new_files(self):
        last_jar = next(url for url in reversed(self.payloads) if url.endswith(".jar"))
        self.payloads[last_jar] = b"corrupt"
        with patch.object(subject, "download", side_effect=self.fake_download):
            with self.assertRaisesRegex(ValueError, "SHA-512 mismatch"):
                subject.prefetch(self.repo)
        self.assertEqual(list(self.repo.iterdir()), [])

    def test_malformed_sidecar_fails_before_download(self):
        bad_sidecar = next(url for url in self.payloads if url.endswith(".sha512"))
        self.payloads[bad_sidecar] = b"not a sha512"
        with patch.object(subject, "download", side_effect=self.fake_download) as fetch:
            with self.assertRaisesRegex(ValueError, "Invalid SHA-512"):
                subject.prefetch(self.repo)
        self.assertEqual(fetch.call_count, 1)
        self.assertEqual(list(self.repo.iterdir()), [])

    def test_network_failure_does_not_publish_staged_artifacts(self):
        def fail_last(url, destination, limit):
            if url == next(reversed(self.payloads)):
                raise TimeoutError("simulated failed transfer")
            self.fake_download(url, destination, limit)

        with patch.object(subject, "download", side_effect=fail_last):
            with self.assertRaises(TimeoutError):
                subject.prefetch(self.repo)
        self.assertEqual(list(self.repo.iterdir()), [])

    def test_empty_artifact_rejected_even_with_matching_hash(self):
        artifact = Path(self.temp.name) / "empty.jar"
        artifact.write_bytes(b"")
        digest = artifact.with_suffix(".jar.sha512")
        digest.write_text(hashlib.sha512(b"").hexdigest(), encoding="ascii")
        with self.assertRaisesRegex(ValueError, "SHA-512 mismatch"):
            subject.verify(artifact, digest)


if __name__ == "__main__":
    unittest.main()
