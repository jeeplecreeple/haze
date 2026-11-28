"""Makes Haze for Android's signing key from a secret phrase.

Android only installs an update over Haze when it is signed with the same key as before, so the
key must never change, and it must stay private so nobody else can make "updates". Rather than
keeping a key file somewhere, CI rebuilds the same key every time from the repository secret
HAZE_ANDROID_SIGNING_SEED: the phrase feeds a deterministic random generator (HMAC-DRBG), which
picks the RSA primes, and the certificate has fixed contents with a deterministic (PKCS#1 v1.5)
signature. Same phrase, same key and certificate, byte for byte.

Usage: SIGNING_SEED=... python3 signing_key.py OUT.p12
Writes a PKCS#12 keystore (alias "haze") with a random password, and prints the certificate's
SHA-256 fingerprint. In GitHub Actions it also exports HAZE_SIGNING_STORE and
HAZE_SIGNING_PASSWORD for the Gradle build.
"""
import hashlib
import hmac
import os
import secrets
import sys
from datetime import datetime, timezone

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

VERSION = b"haze-android-signing-v1"
BITS = 3072
E = 65537


class Drbg:
    """HMAC-DRBG with SHA-256 (NIST SP 800-90A), without reseeding."""

    def __init__(self, seed: bytes):
        self.k = b"\x00" * 32
        self.v = b"\x01" * 32
        self._update(seed)

    def _update(self, data: bytes = b"") -> None:
        self.k = hmac.new(self.k, self.v + b"\x00" + data, hashlib.sha256).digest()
        self.v = hmac.new(self.k, self.v, hashlib.sha256).digest()
        if data:
            self.k = hmac.new(self.k, self.v + b"\x01" + data, hashlib.sha256).digest()
            self.v = hmac.new(self.k, self.v, hashlib.sha256).digest()

    def take(self, n: int) -> bytes:
        out = b""
        while len(out) < n:
            self.v = hmac.new(self.k, self.v, hashlib.sha256).digest()
            out += self.v
        self._update()
        return out[:n]


SMALL_PRIMES = [p for p in range(3, 3000) if all(p % d for d in range(2, int(p**0.5) + 1))]


def probably_prime(n: int, drbg: Drbg, rounds: int = 48) -> bool:
    for p in SMALL_PRIMES:
        if n % p == 0:
            return n == p
    d, s = n - 1, 0
    while d % 2 == 0:
        d //= 2
        s += 1
    size = (n.bit_length() + 7) // 8
    for _ in range(rounds):
        a = 2 + int.from_bytes(drbg.take(size), "big") % (n - 3)
        x = pow(a, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(s - 1):
            x = pow(x, 2, n)
            if x == n - 1:
                break
        else:
            return False
    return True


def prime(drbg: Drbg, bits: int) -> int:
    while True:
        c = int.from_bytes(drbg.take(bits // 8), "big")
        # Top two bits set so p*q has exactly 2*bits bits; odd.
        c |= (3 << (bits - 2)) | 1
        if (c - 1) % E != 0 and probably_prime(c, drbg):
            return c


def key_from(phrase: str) -> rsa.RSAPrivateKey:
    drbg = Drbg(hashlib.sha256(VERSION + b"\x00" + phrase.encode()).digest())
    p = prime(drbg, BITS // 2)
    q = prime(drbg, BITS // 2)
    while q == p:
        q = prime(drbg, BITS // 2)
    if p < q:
        p, q = q, p
    n = p * q
    d = pow(E, -1, (p - 1) * (q - 1))
    numbers = rsa.RSAPrivateNumbers(
        p=p, q=q, d=d, dmp1=d % (p - 1), dmq1=d % (q - 1), iqmp=pow(q, -1, p),
        public_numbers=rsa.RSAPublicNumbers(E, n),
    )
    return numbers.private_key()


def certificate(key: rsa.RSAPrivateKey) -> x509.Certificate:
    name = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, "Haze"),
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Haze for Android"),
    ])
    public = key.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    serial = int.from_bytes(hashlib.sha256(VERSION + public).digest()[:16], "big") >> 1
    return (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(serial)
        .not_valid_before(datetime(2026, 1, 1, tzinfo=timezone.utc))
        .not_valid_after(datetime(2126, 1, 1, tzinfo=timezone.utc))
        .sign(key, hashes.SHA256())
    )


def main() -> None:
    phrase = os.environ.get("SIGNING_SEED", "").strip()
    if len(phrase) < 16:
        sys.exit("SIGNING_SEED is missing or shorter than 16 characters")
    out = sys.argv[1]
    key = key_from(phrase)
    cert = certificate(key)
    password = secrets.token_hex(16)
    encryption = (
        serialization.PrivateFormat.PKCS12.encryption_builder()
        .kdf_rounds(50_000)
        .key_cert_algorithm(pkcs12.PBES.PBESv2SHA256AndAES256CBC)
        .hmac_hash(hashes.SHA256())
        .build(password.encode())
    )
    with open(out, "wb") as f:
        f.write(pkcs12.serialize_key_and_certificates(b"haze", key, cert, None, encryption))
    fingerprint = cert.fingerprint(hashes.SHA256()).hex(":").upper()
    print(f"Signing certificate SHA-256: {fingerprint}")
    if "GITHUB_ENV" in os.environ:
        print(f"::add-mask::{password}")
        with open(os.environ["GITHUB_ENV"], "a") as env:
            env.write(f"HAZE_SIGNING_STORE={os.path.abspath(out)}\nHAZE_SIGNING_PASSWORD={password}\n")
    else:
        print(f"Keystore password: {password}")


if __name__ == "__main__":
    main()
