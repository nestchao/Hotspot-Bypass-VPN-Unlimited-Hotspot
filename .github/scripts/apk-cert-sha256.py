"""Print the SHA-256 of the certificate that signed an APK (v2 or v3 scheme).

Used by the release workflow to tell whether a new APK can be installed over
the released app: Android only allows that when the certificate matches.
"""
import hashlib
import struct
import sys

V2_BLOCK = 0x7109871A
V3_BLOCK = 0xF05368C0


def length_prefixed(data, offset):
    size = struct.unpack_from("<I", data, offset)[0]
    start = offset + 4
    return data[start:start + size], start + size


def signing_blocks(apk):
    eocd = apk.rfind(b"PK\x05\x06")
    if eocd < 0:
        raise SystemExit("not a zip file")
    central_directory = struct.unpack_from("<I", apk, eocd + 16)[0]
    if apk[central_directory - 16:central_directory] != b"APK Sig Block 42":
        raise SystemExit("the APK has no v2/v3 signature")
    size = struct.unpack_from("<Q", apk, central_directory - 24)[0]
    # The block is: size, id/value pairs, size again, magic. The first size
    # field sits 8 bytes before the pairs.
    position = central_directory - size
    end = central_directory - 24
    blocks = {}
    while position < end:
        pair_size = struct.unpack_from("<Q", apk, position)[0]
        block_id = struct.unpack_from("<I", apk, position + 8)[0]
        blocks[block_id] = apk[position + 12:position + 8 + pair_size]
        position += 8 + pair_size
    return blocks


def first_certificate(block):
    signers, _ = length_prefixed(block, 0)
    signer, _ = length_prefixed(signers, 0)
    signed_data, _ = length_prefixed(signer, 0)
    _digests, offset = length_prefixed(signed_data, 0)
    certificates, _ = length_prefixed(signed_data, offset)
    certificate, _ = length_prefixed(certificates, 0)
    return certificate


def main():
    with open(sys.argv[1], "rb") as handle:
        blocks = signing_blocks(handle.read())
    for block_id in (V3_BLOCK, V2_BLOCK):
        if block_id in blocks:
            print(hashlib.sha256(first_certificate(blocks[block_id])).hexdigest())
            return
    raise SystemExit("the APK has no v2/v3 signer")


if __name__ == "__main__":
    main()
