"""Check the APK handoff before and after the fixed-tools Actions signing step."""
import re
import subprocess
import zipfile

PACKAGE = "jp.xiaqui.artifact.store.preview"


def check_manifest(lines, code, name):
    packages = [row for row in lines if row.startswith("package:")]
    attributes = re.findall(r" (\w+)='([^']*)'", packages[0]) if len(packages) == 1 else []
    fields = dict(attributes)
    minimum = [row for row in lines if row.startswith("sdkVersion:")]
    if (len(fields) != len(attributes) or "split" in fields
            or fields.get("name") != PACKAGE
            or fields.get("versionCode") != str(code) or fields.get("versionName") != name
            or minimum != ["sdkVersion:'23'"]
            or [row for row in lines if row.startswith("targetSdkVersion:")] != ["targetSdkVersion:'35'"]
            or any(row.startswith("application-debuggable") for row in lines)):
        raise ValueError("APK manifest does not match the approved release identity")


def check_unsigned(apk):
    if not 0 < apk.stat().st_size <= 128 * 1024 * 1024:
        raise ValueError("Invalid APK size")
    with zipfile.ZipFile(apk) as archive, apk.open("rb") as data:
        names = archive.namelist()
        data.seek(max(0, archive.start_dir - 16))
        if (len(names) != len(set(names)) or data.read(16) == b"APK Sig Block 42"
                or any(n.upper().startswith("META-INF/") and n.upper().endswith((".SF", ".RSA", ".DSA", ".EC"))
                       for n in names)):
            raise ValueError("Expected an unsigned APK with unambiguous entries")


def check_signer(lines, certificate):
    if not re.fullmatch("[a-fA-F0-9]{64}", certificate):
        raise ValueError("Expected a SHA-256 certificate fingerprint")
    count = [row for row in lines if row.startswith("Number of signers:")]
    digests = [row.lower() for row in lines if re.match(r"Signer #\d+ certificate SHA-256 digest:", row)]
    if (count != ["Number of signers: 1"]
            or digests != ["signer #1 certificate sha-256 digest: " + certificate.lower()]
            or not all(any(re.fullmatch(fr"Verified using v{v} scheme .*: true", row) for row in lines)
                       for v in (1, 2))):
        raise ValueError("Unexpected APK signer or signature scheme")


def verify_identity(build_tools, apk, version):
    report = subprocess.check_output([build_tools / "aapt", "dump", "badging", apk], text=True)
    check_manifest(report.splitlines(), *version)
    return report
