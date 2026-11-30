# arena.tls

TinyTLS from [Discofi](https://github.com/gtrxAC/Discofi) (MIT, see `LICENSE.TinyTLS`),
`src/fi/gtrxac/tinytls/` at commit `60780ffd418aa684ff76d6c0ba6db1835000a210`.

Changes made here:
- Offers only `ECDHE_RSA_WITH_AES_128_GCM_SHA256` (0xC02F) with `rsa_pkcs1_sha256`.
- Checks the server through `ServerVerifier` before any key is used.
- Sockets go through `Transport`, randomness through `RandomSource`; upstream's time-seeded `java.util.Random` is removed.
- Reports a server alert received in place of ChangeCipherSpec.
- `GCM` multiplies by H with a 4-bit table instead of bit by bit.
- Sent records are up to 4 KB, built in one reused buffer; the socket is flushed only by `flush()`.
- A key pair can be made ahead of a connection (`newKeyPair`, `useKeyPair`).
- `TLSTest` is not included.

TLS 1.2 and X25519 only.

## Server check
`PinnedVerifier` accepts a server only if its certificate names the host, is in date,
is signed by an issuer in `Pins` (Google Trust Services WR1-WR4, Amazon RSA 2048
M01-M04), and signed this handshake. Revocation is not checked.

With a `CertificateCache`, the issuer's signature on a certificate is verified once and
its fingerprint (certificate and issuer key) remembered. Host name, dates, issuer name
and the handshake signature are still checked on every connection.

If a server moves to another issuer, connections fail with "Certificate issuer is not
trusted". Update the list in `tools/make-pins.sh`, run it and rebuild.
