"""Verify the unsigned QA app bundle, without granting any release authority."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile


def verify(bundle: Path, intermediates: Path, mapping: Path) -> dict:
    with zipfile.ZipFile(bundle) as archive:
        entries = archive.namelist()
        if len(set(entries)) != len(entries) or archive.testzip() is not None:
            raise ValueError("Invalid bundle archive")
        if not {"base/manifest/AndroidManifest.xml", "BundleConfig.pb", "base/dex/classes.dex"} <= set(entries):
            raise ValueError("Not a bundle with a base application")
        if any(re.fullmatch(r"META-INF/(?:SIG-[^/]+|[^/]+\.(?:SF|RSA|DSA|EC))", item, re.I) for item in entries):
            raise ValueError("QA bundle contains JAR signing metadata")
        native = sorted(item for item in entries if re.fullmatch(r"[^/]+/lib/[^/]+/[^/]+\.so", item))

    manifests = sorted(intermediates.glob("merged_manifests/release/**/AndroidManifest.xml"))
    if not manifests:
        manifests = sorted(intermediates.glob("merged_manifest/release/**/AndroidManifest.xml"))
    if len(manifests) != 1:
        raise ValueError(f"Expected one release merged manifest; found {len(manifests)}")
    root = ET.parse(manifests[0]).getroot()
    namespace = "{http://schemas.android.com/apk/res/android}"
    sdk = root.find("uses-sdk")
    if sdk is None or root.get("package") != "com.aistudio.pdfunifier.bkmwzq" or sdk.get(namespace + "targetSdkVersion") != "36":
        raise ValueError("Release identity or target SDK changed")
    if not mapping.is_file() or mapping.stat().st_size == 0:
        raise ValueError("R8 mapping was not produced")
    with bundle.open("rb") as binary:
        digest = hashlib.file_digest(binary, "sha256").hexdigest()
    return {
        "authority": "UNSIGNED_QA_NOT_FOR_PLAY",
        "source_sha": subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip(),
        "workflow_sha": os.environ.get("GITHUB_SHA"),
        "artifact_sha256": digest,
        "package_from_release_merged_manifest": root.get("package"),
        "target_sdk_from_release_merged_manifest": 36,
        "permission_names": sorted(
            item.get(namespace + "name", "") for item in root if item.tag.startswith("uses-permission")
        ),
        "native_libraries": native,
        "native_16kb": "NOT_APPLICABLE_NO_NATIVE_LIBRARIES" if not native else "NOT_VERIFIED",
        "r8_mapping_present": True,
        "commercial_certificate": "NOT_VERIFIED",
        "production_ready": False,
    }


if __name__ == "__main__":
    print(json.dumps(verify(*map(Path, sys.argv[1:])), indent=2, sort_keys=True))
