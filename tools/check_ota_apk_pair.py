#!/usr/bin/env python3
"""Read-only preflight for two RAM Sentinel release APKs."""
import argparse
import hashlib
import pathlib
import re
import subprocess
import sys

PACKAGE = "com.aivexus.ramsentinel"
CERT = re.compile(r"^[0-9a-f]{64}$")
CERT_LINE = re.compile(
    r"^Signer #(\d+) certificate SHA-256 digest: ([0-9a-fA-F:]+)\s*$", re.M
)
BADGING = re.compile(r"^package: name='([^']+)' versionCode='([0-9]+)'", re.M)


def run(tool, *args):
    try:
        proc = subprocess.run(
            [str(tool), *map(str, args)], check=True, capture_output=True,
            text=True, timeout=30
        )
    except (OSError, subprocess.SubprocessError) as error:
        raise ValueError(f"{pathlib.Path(tool).name}: verifica non riuscita") from error
    return proc.stdout


def cert_digest(value):
    normalized = value.lower().replace(":", "")
    if not CERT.fullmatch(normalized):
        raise ValueError("Fingerprint SHA-256 non valido")
    return normalized


def inspect_apk(apk, tools):
    if not apk.is_file():
        raise ValueError(f"APK mancante: {apk.name}")
    verified = run(tools / "apksigner", "verify", "--print-certs", apk)
    signers = CERT_LINE.findall(verified)
    if len(signers) != 1 or signers[0][0] != "1":
        raise ValueError(f"{apk.name}: serve esattamente un firmatario verificato")
    badging = run(tools / "aapt", "dump", "badging", apk)
    if re.search(r"^application-debuggable(?:\s|$)", badging, re.M):
        raise ValueError(f"{apk.name}: APK debuggabile")
    header = BADGING.findall(badging)
    if len(header) != 1 or header[0][0] != PACKAGE:
        raise ValueError(f"{apk.name}: package RAM Sentinel di produzione non trovato")
    version = int(header[0][1])
    if not 1 <= version <= 2100000000:
        raise ValueError(f"{apk.name}: versionCode non supportato")
    return version, cert_digest(signers[0][1])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--android-tools", type=pathlib.Path, required=True,
                        help="Directory Android SDK Build Tools su Linux")
    parser.add_argument("--expected-cert", required=True,
                        help="Fingerprint di rilascio verificato dal proprietario, non ricavato dagli APK candidati")
    parser.add_argument("baseline", type=pathlib.Path, help="Primo APK release stabile")
    parser.add_argument("candidate", type=pathlib.Path, help="APK release successivo")
    args = parser.parse_args()
    try:
        expected = cert_digest(args.expected_cert)
        old_version, old_cert = inspect_apk(args.baseline, args.android_tools)
        new_version, new_cert = inspect_apk(args.candidate, args.android_tools)
        if old_cert != expected or new_cert != expected:
            raise ValueError("La firma non coincide con il fingerprint di rilascio approvato")
        if new_version <= old_version:
            raise ValueError("L'aggiornamento deve aumentare il versionCode")
        with args.candidate.open("rb") as source:
            digest = hashlib.file_digest(source, "sha256").hexdigest()
    except (ValueError, OSError) as error:
        print(f"RAM Sentinel: {error}", file=sys.stderr)
        return 2
    print(f"APK compatibili per package/firma/versione: {old_version} -> {new_version}")
    print(f"SHA256 candidato: {digest}")
    print("Questo controllo non valida il canale Aggiorna né l'installazione sul dispositivo.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
